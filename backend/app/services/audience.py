"""Phạm vi xem bài theo phòng ban (kiểm soát truy cập theo thuộc tính)."""

from typing import List

from fastapi import HTTPException, status
from sqlalchemy import or_
from sqlalchemy.orm import Query, Session

from app.core.permissions import Perm, has_permission
from app.models.identified import Post, PostAudience, User

# Ban Giám đốc và Quản trị viên xem được mọi bài để điều hành và gỡ bài vi phạm.
SEE_ALL_ROLES = {"BOARD_DIRECTOR", "SYSTEM_ADMIN"}


def list_departments(db: Session) -> List[str]:
    rows = db.query(User.department).filter(User.is_active.is_(True)).distinct().all()
    return sorted(department for (department,) in rows if department)


def can_view(post: Post, viewer: User) -> bool:
    departments = post.audience_departments
    return (
        not departments
        or viewer.role in SEE_ALL_ROLES
        or viewer.department in departments
        or post.author_id == viewer.id
    )


def visible_only(query: Query, viewer: User) -> Query:
    if viewer.role in SEE_ALL_ROLES:
        return query
    return query.filter(or_(
        ~Post.audience.any(),
        Post.audience.any(PostAudience.department == viewer.department),
        Post.author_id == viewer.id,
    ))


def validate_audience(db: Session, author: User, departments: List[str]) -> List[str]:
    """Ai cũng đăng được cho toàn công ty hoặc phòng mình; Ban Giám đốc và Quản trị viên chọn mọi phòng."""
    chosen = sorted({d.strip() for d in departments if d.strip()})
    if not chosen:
        return []
    if set(chosen) - set(list_departments(db)):
        raise HTTPException(status.HTTP_400_BAD_REQUEST, "Phòng ban không tồn tại.")
    if not has_permission(author.role, Perm.FEED_PIN) and chosen != [author.department]:
        raise HTTPException(status.HTTP_403_FORBIDDEN, "Bạn chỉ được đăng cho toàn công ty hoặc phòng của mình.")
    return chosen
