"""Xác nhận đã đọc thông báo quan trọng. Chỉ lưu ngày, không lưu giờ."""

from datetime import datetime, timezone

from fastapi import HTTPException, status
from sqlalchemy.exc import IntegrityError
from sqlalchemy.orm import Session

from app.core.permissions import Perm, has_permission, roles_with
from app.models.identified import Post, PostAcknowledgement, User
from app.schemas.posts import AckStatusResponse


def acknowledge(db: Session, user: User, post: Post) -> None:
    if not post.requires_ack:
        raise HTTPException(status.HTTP_400_BAD_REQUEST, "Bài này không yêu cầu xác nhận đã đọc.")
    db.add(PostAcknowledgement(post_id=post.id, user_id=user.id, day=datetime.now(timezone.utc).date().isoformat()))
    try:
        db.commit()
    except IntegrityError:
        db.rollback()  # đã xác nhận trước đó


def ack_status(db: Session, viewer: User, post: Post) -> AckStatusResponse:
    """Người đăng, Ban Giám đốc và Quản trị viên xem được ai đã đọc."""
    if not (post.author_id == viewer.id or has_permission(viewer.role, Perm.FEED_PIN)):
        raise HTTPException(status.HTTP_403_FORBIDDEN, "Bạn không có quyền xem danh sách đã đọc.")
    readers = db.query(User).filter(
        User.is_active.is_(True), User.role.in_(roles_with(Perm.APP_ACCESS)), User.id != post.author_id
    )
    if post.audience_departments:
        readers = readers.filter(User.department.in_(post.audience_departments))
    confirmed_ids = {a.user_id for a in post.acknowledgements}
    acknowledged, pending = [], []
    for user in readers.order_by(User.full_name):
        (acknowledged if user.id in confirmed_ids else pending).append(f"{user.full_name} ({user.employee_code})")
    return AckStatusResponse(acknowledged=acknowledged, pending=pending)
