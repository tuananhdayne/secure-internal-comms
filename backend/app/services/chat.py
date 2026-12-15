"""Nghiệp vụ trò chuyện riêng, nhóm chung, tin ẩn danh và kiểm duyệt."""

import logging
import uuid
from datetime import datetime
from typing import Dict, List, Optional, Tuple

from fastapi import HTTPException, status
from sqlalchemy import and_, case, func
from sqlalchemy.exc import IntegrityError
from sqlalchemy.orm import Session, joinedload, object_session

from app.core.permissions import Perm, roles_with
from app.crypto import chat_vault
from app.models.chat import ChatMessage, Conversation, ConversationMember, MessageReport, UnmaskApproval
from app.models.identified import User
from app.schemas.chat import (
    ChatMessageCreate, ChatMessageResponse, ConversationCreate, ConversationResponse,
    DirectoryUser, ReportedMessageResponse
)
from app.services import quota
from app.services import attachments as attachment_service
from app.services.audit import Action, record as audit
from app.services.anonymity import ANONYMOUS_NAME, MODERATOR_ROLES, consume_daily_quota

logger = logging.getLogger(__name__)

HIDDEN_CONTENT = "[Tin nhắn đã bị ẩn]"
MESSAGE_PAGE_SIZE = 200


# ----- Chuyển model thành dữ liệu trả về -----

def _directory_user(user: User) -> DirectoryUser:
    return DirectoryUser(
        id=user.id,
        employee_code=user.employee_code,
        full_name=user.full_name,
        department=user.department,
    )


def _conversation_response(
    conversation: Conversation, viewer: User, unread_count: int = 0,
    last_message_at: Optional[datetime] = None, last_message_preview: Optional[str] = None,
) -> ConversationResponse:
    name = conversation.name or ""
    if conversation.type == "DIRECT":
        name = next(m.user.full_name for m in conversation.members if m.user_id != viewer.id)
    return ConversationResponse(
        id=conversation.id,
        type=conversation.type,
        name=name,
        is_owner=conversation.created_by == viewer.id,
        members=[_directory_user(m.user) for m in conversation.members],
        unread_count=unread_count,
        last_message_at=last_message_at,
        last_message_preview=last_message_preview,
    )


def _plain_content(message: ChatMessage) -> str:
    sealed = chat_vault.SealedMessage(
        message.crypto_version, message.wrapped_dek, message.nonce, message.ciphertext
    )
    return chat_vault.open_message(message.conversation_id, message.message_uid, sealed)


def _message_response(message: ChatMessage, viewer: User) -> ChatMessageResponse:
    return ChatMessageResponse(
        id=message.id,
        sender_name=ANONYMOUS_NAME if message.is_anonymous else message.sender.full_name,
        content=HIDDEN_CONTENT if message.is_hidden else _plain_content(message),
        is_anonymous=message.is_anonymous,
        is_hidden=message.is_hidden,
        is_mine=message.sender_id == viewer.id,
        created_at=message.created_at,
        attachment=None if message.is_hidden else attachment_service.for_message(object_session(message), message.id),
    )


def _reported_response(db: Session, message: ChatMessage) -> ReportedMessageResponse:
    reports = db.query(MessageReport).filter_by(message_id=message.id).all()
    approved_roles = sorted(a.approver_role for a in db.query(UnmaskApproval).filter_by(message_id=message.id))
    revealed_sender = None
    if message.is_anonymous and set(approved_roles) == set(MODERATOR_ROLES):
        identity = chat_vault.SealedIdentity(
            message.identity_board_share,
            message.identity_compliance_share,
            message.identity_nonce,
            message.identity_ciphertext,
        )
        sender_id = chat_vault.open_identity(message.conversation_id, message.message_uid, identity)
        revealed_sender = _directory_user(db.query(User).filter(User.id == sender_id).one())
    conversation = db.query(Conversation).filter(Conversation.id == message.conversation_id).one()
    return ReportedMessageResponse(
        message_id=message.id,
        conversation_name=conversation.name or "Trò chuyện riêng",
        content=_plain_content(message),
        is_hidden=message.is_hidden,
        report_reasons=[r.reason for r in reports],
        approved_roles=approved_roles,
        revealed_sender=revealed_sender,
    )


# ----- Kiểm tra quyền -----

def _require_membership(db: Session, conversation_id: int, user: User) -> Conversation:
    """Trả 404 cho người ngoài để không lộ cuộc trò chuyện có tồn tại hay không."""
    conversation = db.query(Conversation).filter(Conversation.id == conversation_id).first()
    if conversation and any(m.user_id == user.id for m in conversation.members):
        return conversation
    logger.warning("Chat access denied user_id=%s conversation_id=%s", user.id, conversation_id)
    raise HTTPException(status.HTTP_404_NOT_FOUND, "Không tìm thấy cuộc trò chuyện.")


def _require_message(db: Session, message_id: int) -> ChatMessage:
    message = db.query(ChatMessage).filter(ChatMessage.id == message_id).first()
    if not message:
        raise HTTPException(status.HTTP_404_NOT_FOUND, "Không tìm thấy tin nhắn.")
    return message


def _require_active_users(db: Session, user_ids: set) -> None:
    found = db.query(User).filter(
        User.id.in_(user_ids), User.is_active.is_(True), User.role.in_(roles_with(Perm.CHAT))
    ).count()
    if found != len(user_ids):
        raise HTTPException(status.HTTP_400_BAD_REQUEST, "Danh sách thành viên không hợp lệ.")


# ----- Cuộc trò chuyện -----

def list_directory(db: Session, viewer: User) -> List[DirectoryUser]:
    users = db.query(User).filter(User.is_active.is_(True), User.id != viewer.id, User.role.in_(roles_with(Perm.CHAT))).order_by(User.full_name).all()
    return [_directory_user(u) for u in users]


def _activity(db: Session, viewer: User) -> Dict[int, Tuple[int, Optional[datetime]]]:
    """Mỗi cuộc trò chuyện của `viewer`: (số tin chưa đọc do người khác gửi, thời điểm tin mới nhất).

    Tin ẩn danh không có `sender_id` nên luôn được đếm; tin ẩn danh của chính mình đã được
    đánh dấu đã đọc lúc gửi (xem `_mark_read`), nên không đếm và cũng không lộ người gửi.
    """
    is_unread = and_(
        ChatMessage.id > ConversationMember.last_read_message_id,
        func.coalesce(ChatMessage.sender_id, 0) != viewer.id,
    )
    unread = func.sum(case((is_unread, 1), else_=0))
    rows = (
        db.query(ChatMessage.conversation_id, unread, func.max(ChatMessage.created_at))
        .join(ConversationMember, and_(
            ConversationMember.conversation_id == ChatMessage.conversation_id,
            ConversationMember.user_id == viewer.id,
        ))
        .group_by(ChatMessage.conversation_id)
        .all()
    )
    return {cid: (int(count or 0), last) for cid, count, last in rows}


def _mark_read(db: Session, conversation_id: int, user_id: int, message_id: int) -> None:
    """Dời mốc đã đọc lên `message_id` (không bao giờ lùi lại)."""
    db.query(ConversationMember).filter(
        ConversationMember.conversation_id == conversation_id,
        ConversationMember.user_id == user_id,
        ConversationMember.last_read_message_id < message_id,
    ).update({ConversationMember.last_read_message_id: message_id}, synchronize_session=False)


PREVIEW_LENGTH = 80


def _preview(message: ChatMessage, viewer: User) -> str:
    """Một dòng xem trước tin cuối: "Bạn: …", "Ẩn danh: …" hoặc "<tên>: …"."""
    if message.is_anonymous:
        who = ANONYMOUS_NAME
    elif message.sender_id == viewer.id:
        who = "Bạn"
    else:
        who = message.sender.full_name.split()[-1]
    text = HIDDEN_CONTENT if message.is_hidden else " ".join(_plain_content(message).split())
    if len(text) > PREVIEW_LENGTH:
        text = text[:PREVIEW_LENGTH - 1].rstrip() + "…"
    return f"{who}: {text}"


def _last_messages(db: Session, conversation_ids: List[int]) -> Dict[int, ChatMessage]:
    if not conversation_ids:
        return {}
    latest_ids = (
        db.query(func.max(ChatMessage.id))
        .filter(ChatMessage.conversation_id.in_(conversation_ids))
        .group_by(ChatMessage.conversation_id)
    )
    messages = db.query(ChatMessage).filter(ChatMessage.id.in_(latest_ids)).all()
    return {m.conversation_id: m for m in messages}


def list_conversations(db: Session, viewer: User) -> List[ConversationResponse]:
    conversations = (
        db.query(Conversation)
        .join(ConversationMember)
        .filter(ConversationMember.user_id == viewer.id)
        .options(joinedload(Conversation.members).joinedload(ConversationMember.user))
        .all()
    )
    activity = _activity(db, viewer)
    # Cuộc trò chuyện có tin mới nhất lên đầu; chưa có tin thì xếp theo thời điểm tạo.
    conversations.sort(key=lambda c: activity.get(c.id, (0, None))[1] or c.created_at, reverse=True)
    last = _last_messages(db, [c.id for c in conversations])
    return [
        _conversation_response(
            c, viewer, *activity.get(c.id, (0, None)),
            last_message_preview=_preview(last[c.id], viewer) if c.id in last else None,
        )
        for c in conversations
    ]


def unread_total(db: Session, viewer: User) -> int:
    return sum(count for count, _ in _activity(db, viewer).values())


def create_conversation(db: Session, creator: User, request: ConversationCreate) -> ConversationResponse:
    other_ids = set(request.member_ids) - {creator.id}
    name = (request.name or "").strip()
    if request.type == "DIRECT" and len(other_ids) != 1:
        raise HTTPException(status.HTTP_400_BAD_REQUEST, "Trò chuyện riêng cần đúng một người nhận.")
    if request.type == "GROUP" and not name:
        raise HTTPException(status.HTTP_400_BAD_REQUEST, "Nhóm cần có tên.")
    _require_active_users(db, other_ids)
    member_ids = other_ids | {creator.id}

    if request.type == "DIRECT":
        for existing in db.query(Conversation).filter(Conversation.type == "DIRECT").all():
            if {m.user_id for m in existing.members} == member_ids:
                return _conversation_response(existing, creator)

    conversation = Conversation(
        type=request.type,
        name=name if request.type == "GROUP" else None,
        created_by=creator.id,
        members=[ConversationMember(user_id=uid) for uid in member_ids],
    )
    db.add(conversation)
    db.commit()
    db.refresh(conversation)
    logger.info("Conversation created conversation_id=%s type=%s", conversation.id, conversation.type)
    return _conversation_response(conversation, creator)


def add_members(db: Session, actor: User, conversation_id: int, member_ids: List[int]) -> ConversationResponse:
    """Mọi thành viên của nhóm đều được thêm người."""
    conversation = _require_membership(db, conversation_id, actor)
    if conversation.type != "GROUP":
        raise HTTPException(status.HTTP_400_BAD_REQUEST, "Chỉ thêm được thành viên vào nhóm.")
    new_ids = set(member_ids) - {m.user_id for m in conversation.members}
    _require_active_users(db, new_ids)
    # Người mới vào không bị báo cả lịch sử nhóm là "tin mới".
    latest = db.query(func.max(ChatMessage.id)).filter(ChatMessage.conversation_id == conversation.id).scalar() or 0
    conversation.members.extend(ConversationMember(user_id=uid, last_read_message_id=latest) for uid in new_ids)
    db.commit()
    db.refresh(conversation)
    logger.info("Members added conversation_id=%s count=%s", conversation.id, len(new_ids))
    return _conversation_response(conversation, actor)


def _remove_membership(db: Session, conversation: Conversation, user_id: int) -> None:
    member = next((m for m in conversation.members if m.user_id == user_id), None)
    if not member:
        raise HTTPException(status.HTTP_404_NOT_FOUND, "Người này không ở trong nhóm.")
    conversation.members.remove(member)
    # Người lập nhóm rời đi thì chuyển quyền cho một thành viên còn lại.
    if conversation.created_by == user_id and conversation.members:
        conversation.created_by = min(m.user_id for m in conversation.members)
    db.commit()


def leave_group(db: Session, user: User, conversation_id: int) -> None:
    conversation = _require_membership(db, conversation_id, user)
    if conversation.type != "GROUP":
        raise HTTPException(status.HTTP_400_BAD_REQUEST, "Chỉ rời được nhóm.")
    _remove_membership(db, conversation, user.id)
    logger.info("Member left conversation_id=%s", conversation_id)


def remove_member(db: Session, actor: User, conversation_id: int, user_id: int) -> ConversationResponse:
    """Người lập nhóm xóa thành viên; người bị xóa mất quyền đọc ngay."""
    conversation = _require_membership(db, conversation_id, actor)
    if conversation.type != "GROUP" or conversation.created_by != actor.id:
        raise HTTPException(status.HTTP_403_FORBIDDEN, "Chỉ người lập nhóm được xóa thành viên.")
    if user_id == actor.id:
        raise HTTPException(status.HTTP_400_BAD_REQUEST, "Dùng chức năng rời nhóm.")
    _remove_membership(db, conversation, user_id)
    db.refresh(conversation)
    logger.info("Member removed conversation_id=%s", conversation_id)
    return _conversation_response(conversation, actor)


# ----- Tin nhắn -----

def list_messages(db: Session, viewer: User, conversation_id: int, after_id: int) -> List[ChatMessageResponse]:
    _require_membership(db, conversation_id, viewer)
    query = db.query(ChatMessage).filter(ChatMessage.conversation_id == conversation_id, ChatMessage.id > after_id)
    newest_first = query.order_by(ChatMessage.id.desc()).limit(MESSAGE_PAGE_SIZE).all()
    if newest_first:
        _mark_read(db, conversation_id, viewer.id, newest_first[0].id)
        db.commit()
    logger.debug("Messages read conversation_id=%s after_id=%s count=%s", conversation_id, after_id, len(newest_first))
    return [_message_response(m, viewer) for m in reversed(newest_first)]


def send_message(db: Session, sender: User, conversation_id: int, request: ChatMessageCreate) -> ChatMessageResponse:
    conversation = _require_membership(db, conversation_id, sender)
    content = request.content.strip()
    if not content:
        raise HTTPException(status.HTTP_400_BAD_REQUEST, "Tin nhắn trống.")
    if request.is_anonymous and conversation.type != "GROUP":
        raise HTTPException(status.HTTP_400_BAD_REQUEST, "Chỉ đăng ẩn danh được trong nhóm.")
    if not request.is_anonymous:  # tin ẩn danh không lưu người gửi, đã có hạn mức 5/ngày
        quota.ensure_rate_limit(db, ChatMessage, "sender_id", sender.id, quota.CHAT_MESSAGES_PER_WINDOW, "gửi tin nhắn")

    message_uid = uuid.uuid4().hex
    sealed = chat_vault.seal_message(conversation.id, message_uid, content)
    message = ChatMessage(
        conversation_id=conversation.id,
        message_uid=message_uid,
        is_anonymous=request.is_anonymous,
        crypto_version=sealed.crypto_version,
        wrapped_dek=sealed.wrapped_dek,
        nonce=sealed.nonce,
        ciphertext=sealed.ciphertext,
    )
    if request.is_anonymous:
        consume_daily_quota(db, sender.id)
        identity = chat_vault.seal_identity(conversation.id, message_uid, sender.id)
        message.identity_board_share = identity.board_share
        message.identity_compliance_share = identity.compliance_share
        message.identity_nonce = identity.nonce
        message.identity_ciphertext = identity.ciphertext
    else:
        message.sender_id = sender.id
    db.add(message)
    db.flush()
    _mark_read(db, conversation.id, sender.id, message.id)
    db.commit()
    db.refresh(message)
    # Không ghi người gửi vào log đối với tin ẩn danh.
    logger.info("Message stored message_id=%s conversation_id=%s anonymous=%s", message.id, conversation.id, message.is_anonymous)
    return _message_response(message, sender)


def report_message(db: Session, reporter: User, message_id: int, reason: str) -> None:
    message = _require_message(db, message_id)
    _require_membership(db, message.conversation_id, reporter)
    db.add(MessageReport(message_id=message.id, reporter_id=reporter.id, reason=reason.strip()))
    try:
        db.commit()
    except IntegrityError:
        db.rollback()
        return
    logger.info("Message reported message_id=%s", message.id)


def hide_message(db: Session, actor: User, message_id: int) -> None:
    """Người lập nhóm ẩn tin vi phạm; không cần biết ai gửi."""
    message = _require_message(db, message_id)
    conversation = _require_membership(db, message.conversation_id, actor)
    if conversation.type != "GROUP" or conversation.created_by != actor.id:
        raise HTTPException(status.HTTP_403_FORBIDDEN, "Chỉ người lập nhóm được ẩn tin.")
    message.is_hidden = True
    db.commit()
    logger.info("Message hidden message_id=%s", message.id)


# ----- Kiểm duyệt -----

def list_reported_anonymous_messages(db: Session) -> List[ReportedMessageResponse]:
    """Người kiểm duyệt chỉ thấy tin ẩn danh đã bị báo cáo, không đọc được nhóm."""
    messages = (
        db.query(ChatMessage)
        .join(MessageReport, MessageReport.message_id == ChatMessage.id)
        .filter(ChatMessage.is_anonymous.is_(True))
        .distinct()
        .order_by(ChatMessage.id.desc())
        .all()
    )
    return [_reported_response(db, m) for m in messages]


def approve_unmask(db: Session, approver: User, message_id: int, reason: str) -> ReportedMessageResponse:
    message = _require_message(db, message_id)
    is_reported = db.query(MessageReport).filter_by(message_id=message.id).first() is not None
    if not (message.is_anonymous and is_reported):
        raise HTTPException(status.HTTP_400_BAD_REQUEST, "Chỉ mở được tin ẩn danh đã bị báo cáo.")
    db.add(UnmaskApproval(
        message_id=message.id,
        approver_id=approver.id,
        approver_role=approver.role,
        reason=reason.strip(),
    ))
    try:
        db.commit()
    except IntegrityError:
        db.rollback()
        raise HTTPException(status.HTTP_409_CONFLICT, "Vai trò của bạn đã phê duyệt tin này.")
    audit(db, approver, Action.IDENTITY_APPROVE, f"message:{message.id}")
    return _reported_response(db, message)


def send_file(db: Session, sender: User, conversation_id: int, filename: str, content: bytes) -> ChatMessageResponse:
    """Gửi tệp (luôn kèm tên người gửi; không gửi tệp ẩn danh)."""
    conversation = _require_membership(db, conversation_id, sender)
    name = attachment_service.validate_upload(filename, content)
    message_uid = uuid.uuid4().hex
    sealed = chat_vault.seal_message(conversation.id, message_uid, f"📎 {name}")
    message = ChatMessage(
        conversation_id=conversation.id, message_uid=message_uid, sender_id=sender.id, is_anonymous=False,
        crypto_version=sealed.crypto_version, wrapped_dek=sealed.wrapped_dek,
        nonce=sealed.nonce, ciphertext=sealed.ciphertext,
    )
    db.add(message)
    db.flush()
    attachment_service.add_to_message(db, message, name, content)
    _mark_read(db, conversation.id, sender.id, message.id)
    db.commit()
    db.refresh(message)
    return _message_response(message, sender)
