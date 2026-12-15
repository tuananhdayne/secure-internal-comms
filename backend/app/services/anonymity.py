"""Quy tắc chung cho nội dung ẩn danh (bài viết và tin nhắn nhóm)."""

import uuid
from datetime import datetime, timezone

from fastapi import HTTPException, status
from sqlalchemy.orm import Session

from app.crypto import chat_vault
from app.models.chat import AnonymousPostQuota
from app.models.identified import AnonymousPost, Post, User
from app.services.quota import consume_quota

DAILY_ANONYMOUS_POST_LIMIT = 5
ANONYMOUS_NAME = "Ẩn danh"
# Hai vai trò phải cùng đồng ý mới mở được danh tính.
MODERATOR_ROLES = ["BOARD_DIRECTOR", "COMPLIANCE_OFFICER"]
# Bài viết không thuộc cuộc trò chuyện nào; giá trị này chỉ dùng trong AAD.
POST_SCOPE_ID = 0


def consume_daily_quota(db: Session, user_id: int) -> None:
    """Giới hạn chung cho cả bài viết và tin nhắn ẩn danh trong một ngày (trừ lượt nguyên tử,
    an toàn khi gửi đồng thời). Không commit: lượt chỉ bị trừ khi bài / tin được lưu."""
    today = datetime.now(timezone.utc).date().isoformat()
    if not consume_quota(db, AnonymousPostQuota, {"user_id": user_id, "day": today}, "post_count",
                         DAILY_ANONYMOUS_POST_LIMIT):
        raise HTTPException(
            status.HTTP_429_TOO_MANY_REQUESTS,
            f"Bạn đã dùng hết {DAILY_ANONYMOUS_POST_LIMIT} lượt ẩn danh hôm nay.",
        )


def make_post_anonymous(db: Session, post: Post, user: User) -> None:
    """Bỏ `author_id` và chỉ giữ danh tính ở dạng mã hóa chia hai khóa."""
    consume_daily_quota(db, user.id)
    post_uid = uuid.uuid4().hex
    identity = chat_vault.seal_identity(POST_SCOPE_ID, post_uid, user.id)
    post.author_id = None
    post.anonymity = AnonymousPost(
        post_uid=post_uid,
        board_share=identity.board_share,
        compliance_share=identity.compliance_share,
        nonce=identity.nonce,
        ciphertext=identity.ciphertext,
    )


def reveal_post_author_id(post: Post) -> int:
    """Chỉ gọi sau khi đã kiểm tra đủ hai phê duyệt."""
    record = post.anonymity
    identity = chat_vault.SealedIdentity(
        record.board_share, record.compliance_share, record.nonce, record.ciphertext
    )
    return chat_vault.open_identity(POST_SCOPE_ID, record.post_uid, identity)
