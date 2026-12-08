"""Tệp đính kèm của bài viết và tin nhắn, mã hóa AES-256-GCM trước khi ghi đĩa."""

import io
import logging
import os
import uuid
from pathlib import Path
from typing import Iterable, List, Optional
from urllib.parse import quote

from fastapi import HTTPException, status
from fastapi.responses import Response
from sqlalchemy.orm import Session

from app.core.config import settings
from app.crypto import chat_vault
from app.crypto.sanitizer import strip_image_metadata
from app.models.chat import Attachment, ChatMessage, Conversation
from app.models.identified import Post, User
from app.schemas.attachments import AttachmentResponse
from app.services import audience

logger = logging.getLogger(__name__)

MAX_FILE_BYTES = 10 * 1024 * 1024
MAX_FILES_PER_POST = 5

# phần mở rộng -> (kiểu nội dung, chữ ký đầu tệp)
OFFICE = "application/vnd.openxmlformats-officedocument."
ALLOWED_TYPES = {
    ".pdf": ("application/pdf", b"%PDF"),
    ".png": ("image/png", b"\x89PNG"),
    ".jpg": ("image/jpeg", b"\xff\xd8\xff"),
    ".jpeg": ("image/jpeg", b"\xff\xd8\xff"),
    ".docx": (OFFICE + "wordprocessingml.document", b"PK\x03\x04"),
    ".xlsx": (OFFICE + "spreadsheetml.sheet", b"PK\x03\x04"),
    ".pptx": (OFFICE + "presentationml.presentation", b"PK\x03\x04"),
    ".txt": ("text/plain", b""),
}


def _clean_name(filename: str) -> str:
    name = os.path.basename((filename or "").replace("\\", "/"))
    name = "".join(c for c in name if c.isprintable() and c not in '"<>:|?*').strip()
    return name[-120:] or "tep"


def _validate(filename: str, content: bytes) -> str:
    """Trả kiểu nội dung nếu tệp hợp lệ."""
    extension = Path(filename).suffix.lower()
    if extension not in ALLOWED_TYPES:
        raise HTTPException(status.HTTP_400_BAD_REQUEST, "Chỉ nhận PDF, ảnh PNG/JPG, Word, Excel, PowerPoint, TXT.")
    if not content:
        raise HTTPException(status.HTTP_400_BAD_REQUEST, "Tệp rỗng.")
    if len(content) > MAX_FILE_BYTES:
        raise HTTPException(status.HTTP_413_REQUEST_ENTITY_TOO_LARGE, "Tệp vượt quá 10 MB.")
    mime, signature = ALLOWED_TYPES[extension]
    if not content.startswith(signature) or (extension == ".txt" and b"\x00" in content):
        raise HTTPException(status.HTTP_400_BAD_REQUEST, "Nội dung tệp không khớp phần mở rộng.")
    return mime


def _strip_metadata(content: bytes, mime: str) -> bytes:
    if mime not in ("image/png", "image/jpeg"):
        return content
    try:
        return strip_image_metadata(content, image_format="PNG" if mime == "image/png" else "JPEG")
    except Exception:
        raise HTTPException(status.HTTP_400_BAD_REQUEST, "Không đọc được ảnh.")


def _path(uid: str) -> Path:
    return settings.uploads_path / "docs" / f"{uid}.bin"


def _store(filename: str, content: bytes, post_id: Optional[int] = None, message_id: Optional[int] = None) -> Attachment:
    name = _clean_name(filename)
    mime = _validate(name, content)
    content = _strip_metadata(content, mime)
    uid = uuid.uuid4().hex
    scope = f"post/{post_id}" if post_id else f"message/{message_id}"
    sealed = chat_vault.seal_file(scope, uid, content)
    _path(uid).write_bytes(sealed.ciphertext)
    return Attachment(
        uid=uid, post_id=post_id, message_id=message_id, filename=name, mime_type=mime, size=len(content),
        crypto_version=sealed.crypto_version, wrapped_dek=sealed.wrapped_dek, nonce=sealed.nonce,
    )


def to_response(attachment: Attachment) -> AttachmentResponse:
    return AttachmentResponse(id=attachment.id, filename=attachment.filename, size=attachment.size)


def for_post(db: Session, post_id: int) -> List[AttachmentResponse]:
    return [to_response(a) for a in db.query(Attachment).filter_by(post_id=post_id).order_by(Attachment.id)]


def for_message(db: Session, message_id: int) -> Optional[AttachmentResponse]:
    attachment = db.query(Attachment).filter_by(message_id=message_id).first()
    return to_response(attachment) if attachment else None


def add_to_post(db: Session, user: User, post: Post, filename: str, content: bytes) -> AttachmentResponse:
    if post.author_id != user.id:
        raise HTTPException(status.HTTP_403_FORBIDDEN, "Chỉ người đăng được đính kèm tệp. Bài ẩn danh không đính kèm.")
    if db.query(Attachment).filter_by(post_id=post.id).count() >= MAX_FILES_PER_POST:
        raise HTTPException(status.HTTP_400_BAD_REQUEST, f"Mỗi bài tối đa {MAX_FILES_PER_POST} tệp.")
    attachment = _store(filename, content, post_id=post.id)
    db.add(attachment)
    db.commit()
    db.refresh(attachment)
    return to_response(attachment)


def add_to_message(db: Session, message: ChatMessage, filename: str, content: bytes) -> None:
    db.add(_store(filename, content, message_id=message.id))


def validate_upload(filename: str, content: bytes) -> str:
    """Kiểm tra trước khi tạo tin nhắn; trả tên tệp đã làm sạch."""
    name = _clean_name(filename)
    _validate(name, content)
    return name


def delete_files(uids: Iterable[str]) -> None:
    for uid in uids:
        _path(uid).unlink(missing_ok=True)


def uids_of_post(db: Session, post_id: int) -> List[str]:
    return [a.uid for a in db.query(Attachment).filter_by(post_id=post_id)]


def _not_found() -> HTTPException:
    return HTTPException(status.HTTP_404_NOT_FOUND, "Không tìm thấy tệp.")


def download(db: Session, viewer: User, attachment_id: int) -> Response:
    """Chỉ người xem được bài, hoặc thành viên cuộc trò chuyện, mới tải được tệp."""
    attachment = db.query(Attachment).filter_by(id=attachment_id).first()
    if not attachment:
        raise _not_found()
    if attachment.post_id:
        post = db.query(Post).filter(Post.id == attachment.post_id).first()
        allowed = post is not None and audience.can_view(post, viewer)
        scope = f"post/{attachment.post_id}"
    else:
        message = db.query(ChatMessage).filter_by(id=attachment.message_id).first()
        conversation = db.query(Conversation).filter_by(id=message.conversation_id).first() if message else None
        allowed = (
            conversation is not None and not message.is_hidden
            and any(m.user_id == viewer.id for m in conversation.members)
        )
        scope = f"message/{attachment.message_id}"
    if not allowed:
        logger.warning("Attachment access denied attachment_id=%s", attachment_id)
        raise _not_found()

    path = _path(attachment.uid)
    if not path.exists():
        raise _not_found()
    sealed = chat_vault.SealedMessage(
        attachment.crypto_version, attachment.wrapped_dek, attachment.nonce, path.read_bytes()
    )
    return Response(
        content=chat_vault.open_file(scope, attachment.uid, sealed),
        media_type=attachment.mime_type,
        headers={
            "Content-Disposition": f"attachment; filename*=UTF-8''{quote(attachment.filename)}",
            "X-Content-Type-Options": "nosniff",
            "Cache-Control": "no-store",
        },
    )
