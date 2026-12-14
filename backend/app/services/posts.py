"""Nghiệp vụ bài viết, bình luận, báo cáo và mở danh tính bài ẩn danh."""

import logging
from typing import List, Optional

from fastapi import HTTPException, status
from sqlalchemy.exc import IntegrityError
from sqlalchemy.orm import Session, joinedload

from app.core.permissions import Perm, has_permission
from app.models.identified import PostAckRequirement, PostAudience, Comment, Post, PostReport, PostUnmaskApproval, User, can_delete_post
from app.schemas.posts import (
    CommentResponse, PostCreate, PostDetailResponse, PostResponse, ReportedPostResponse, RevealedAuthor
)
from app.services import quota
from app.services import attachments as attachment_service
from app.services import audience, read_receipts
from app.services.audit import Action, record as audit
from app.services.anonymity import ANONYMOUS_NAME, MODERATOR_ROLES, make_post_anonymous, reveal_post_author_id

logger = logging.getLogger(__name__)


# ----- Chuyển model thành dữ liệu trả về -----

def _author_name(post: Post) -> str:
    if post.is_anonymous:
        return ANONYMOUS_NAME
    return post.author.full_name if post.author else "Hệ thống"


def _fill_viewer_fields(db: Session, response: PostResponse, post: Post, viewer: User) -> None:
    response.is_mine = post.author_id == viewer.id
    response.acknowledged = any(a.user_id == viewer.id for a in post.acknowledgements)
    response.attachments = attachment_service.for_post(db, post.id)


def _detail_response(db: Session, post: Post, viewer: User) -> PostDetailResponse:
    response = PostDetailResponse.model_validate(post)
    _fill_viewer_fields(db, response, post, viewer)
    response.author_name = _author_name(post)
    response.can_delete = can_delete_post(post, viewer)
    for comment_response, comment in zip(response.comments, post.comments):
        comment_response.author_name = comment.author.full_name if comment.author else "Vô danh"
    return response


def _reported_response(db: Session, post: Post) -> ReportedPostResponse:
    approved_roles = sorted(
        a.approver_role for a in db.query(PostUnmaskApproval).filter_by(post_uid=post.anonymity.post_uid)
    )
    revealed_author = None
    if set(approved_roles) == set(MODERATOR_ROLES):
        author = db.query(User).filter(User.id == reveal_post_author_id(post)).one()
        revealed_author = RevealedAuthor(employee_code=author.employee_code, full_name=author.full_name)
    return ReportedPostResponse(
        post_id=post.id,
        title=post.title,
        content=post.content,
        report_reasons=[r.reason for r in post.reports],
        approved_roles=approved_roles,
        revealed_author=revealed_author,
    )


# ----- Đọc -----

def find_post(db: Session, post_id: int) -> Optional[Post]:
    return db.query(Post).filter(Post.id == post_id).first()


def _require_post(db: Session, post_id: int, viewer: Optional[User] = None) -> Post:
    """Truyền `viewer` để người ngoài phạm vi nhận 404 như thể bài không tồn tại."""
    post = find_post(db, post_id)
    if not post or (viewer and not audience.can_view(post, viewer)):
        raise HTTPException(status_code=status.HTTP_404_NOT_FOUND, detail="Bài viết không tồn tại.")
    return post


def _posts_with_relations(db: Session):
    return db.query(Post).options(
        joinedload(Post.author),
        joinedload(Post.comments).joinedload(Comment.author)
    )


def list_posts(db: Session, viewer: User, skip: int, limit: int, category: Optional[str]) -> List[PostDetailResponse]:
    query = audience.visible_only(_posts_with_relations(db), viewer)
    if category:
        query = query.filter(Post.category == category)
    posts = query.order_by(Post.is_pinned.desc(), Post.created_at.desc()).offset(skip).limit(limit).all()
    return [_detail_response(db, p, viewer) for p in posts]


def get_post(db: Session, viewer: User, post_id: int) -> PostDetailResponse:
    post = _posts_with_relations(db).filter(Post.id == post_id).first()
    if not post or not audience.can_view(post, viewer):
        raise HTTPException(status_code=status.HTTP_404_NOT_FOUND, detail="Bài viết không tồn tại.")
    return _detail_response(db, post, viewer)


# ----- Ghi -----

def save_post(db: Session, post: Post, author: User, anonymous: bool) -> Post:
    """Lưu bài mới (dùng chung cho API và web)."""
    if anonymous:
        make_post_anonymous(db, post, author)
    db.add(post)
    db.commit()
    db.refresh(post)
    # Không ghi người đăng: hoạt động của nhân viên không được vào log.
    logger.info("Post created post_id=%s", post.id)
    return post


def apply_audience_and_ack(post: Post, departments: List[str], requires_ack: bool) -> None:
    post.audience = [PostAudience(department=d) for d in departments]
    if requires_ack:
        post.ack_requirement = PostAckRequirement()


def create_post(db: Session, author: User, post_in: PostCreate) -> PostResponse:
    """Mọi nhân viên đã đăng nhập được đăng bài; chỉ Ban Giám đốc và Quản trị viên được ghim."""
    if post_in.is_pinned and not has_permission(author.role, Perm.FEED_PIN):
        logger.warning("Pin denied actor_id=%s role=%s", author.id, author.role)
        raise HTTPException(
            status_code=status.HTTP_403_FORBIDDEN,
            detail="Chỉ Ban Giám đốc và Quản trị viên được ghim bài."
        )
    if post_in.is_pinned and post_in.is_anonymous:
        raise HTTPException(status_code=status.HTTP_400_BAD_REQUEST, detail="Bài ẩn danh không được ghim.")
    if not post_in.is_anonymous:  # bài ẩn danh đã có hạn mức 5/ngày
        quota.ensure_rate_limit(db, Post, "author_id", author.id, quota.POSTS_PER_WINDOW, "đăng bài")

    if post_in.is_anonymous and (post_in.audience_departments or post_in.requires_ack):
        raise HTTPException(
            status_code=status.HTTP_400_BAD_REQUEST,
            detail="Bài ẩn danh không chọn phòng ban và không yêu cầu xác nhận."
        )
    if post_in.requires_ack and not has_permission(author.role, Perm.FEED_PIN):
        raise HTTPException(
            status_code=status.HTTP_403_FORBIDDEN,
            detail="Chỉ Ban Giám đốc và Quản trị viên được yêu cầu xác nhận đã đọc."
        )
    departments = audience.validate_audience(db, author, post_in.audience_departments)

    post = Post(
        author_id=author.id,
        title=post_in.title.strip(),
        content=post_in.content.strip(),
        category=post_in.category,
        attachment_url=post_in.attachment_url,
        is_pinned=post_in.is_pinned
    )
    apply_audience_and_ack(post, departments, post_in.requires_ack)
    save_post(db, post, author, post_in.is_anonymous)

    response = PostResponse.model_validate(post)
    response.author_name = _author_name(post)
    response.can_delete = can_delete_post(post, author)
    _fill_viewer_fields(db, response, post, author)
    return response


def remove_post(db: Session, post: Post, actor: User) -> None:
    """Xóa bài kèm bình luận. Chỉ Quản trị viên hoặc người đăng."""
    if not can_delete_post(post, actor):
        logger.warning("Post delete denied post_id=%s actor_id=%s", post.id, actor.id)
        raise HTTPException(status_code=status.HTTP_403_FORBIDDEN, detail="Bạn chỉ được xóa bài do mình đăng.")
    post_id = post.id
    file_uids = attachment_service.uids_of_post(db, post_id)
    db.delete(post)
    db.commit()
    attachment_service.delete_files(file_uids)
    logger.info("Post deleted post_id=%s actor_id=%s", post_id, actor.id)


def delete_post(db: Session, actor: User, post_id: int) -> None:
    # Kiểm phạm vi trước quyền sở hữu: bài phòng ban khác trả 404 (như xem / báo cáo), không phải 403
    # — tránh dùng lệnh xóa để dò bài nào tồn tại ở phòng khác (red team 12/2026).
    remove_post(db, _require_post(db, post_id, actor), actor)


def save_comment(db: Session, post_id: int, author: User, content: str) -> Comment:
    comment = Comment(post_id=post_id, author_id=author.id, content=content)
    db.add(comment)
    db.commit()
    db.refresh(comment)
    logger.info("Comment created post_id=%s", post_id)
    return comment


def add_comment(db: Session, author: User, post_id: int, content: str) -> CommentResponse:
    _require_post(db, post_id, author)
    quota.ensure_rate_limit(db, Comment, "author_id", author.id, quota.COMMENTS_PER_WINDOW, "bình luận")
    response = CommentResponse.model_validate(save_comment(db, post_id, author, content.strip()))
    response.author_name = author.full_name
    return response


# ----- Báo cáo và mở danh tính -----

def report_post(db: Session, reporter: User, post_id: int, reason: str) -> None:
    _require_post(db, post_id, reporter)
    db.add(PostReport(post_id=post_id, reporter_id=reporter.id, reason=reason.strip()))
    try:
        db.commit()
    except IntegrityError:
        db.rollback()
        return
    logger.info("Post reported post_id=%s", post_id)


def list_reported_anonymous_posts(db: Session) -> List[ReportedPostResponse]:
    posts = db.query(Post).filter(Post.anonymity.has(), Post.reports.any()).order_by(Post.id.desc()).all()
    return [_reported_response(db, p) for p in posts]


def approve_unmask(db: Session, approver: User, post_id: int, reason: str) -> ReportedPostResponse:
    post = find_post(db, post_id)
    if not (post and post.is_anonymous and post.reports):
        raise HTTPException(status_code=status.HTTP_400_BAD_REQUEST, detail="Chỉ mở được bài ẩn danh đã bị báo cáo.")
    db.add(PostUnmaskApproval(
        post_uid=post.anonymity.post_uid,
        approver_id=approver.id,
        approver_role=approver.role,
        reason=reason.strip()
    ))
    try:
        db.commit()
    except IntegrityError:
        db.rollback()
        raise HTTPException(status_code=status.HTTP_409_CONFLICT, detail="Vai trò của bạn đã phê duyệt bài này.")
    audit(db, approver, Action.IDENTITY_APPROVE, f"post:{post_id}")
    return _reported_response(db, post)


# ----- Tệp đính kèm và xác nhận đã đọc -----

def add_attachment(db: Session, user: User, post_id: int, filename: str, content: bytes):
    return attachment_service.add_to_post(db, user, _require_post(db, post_id, user), filename, content)


def acknowledge(db: Session, user: User, post_id: int) -> None:
    read_receipts.acknowledge(db, user, _require_post(db, post_id, user))


def ack_status(db: Session, viewer: User, post_id: int):
    return read_receipts.ack_status(db, viewer, _require_post(db, post_id, viewer))
