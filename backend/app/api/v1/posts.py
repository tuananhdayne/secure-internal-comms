"""API bảng tin. Logic nằm ở `app/services/posts.py`."""

from typing import List, Optional

from fastapi import APIRouter, Depends, File, Query, UploadFile, status
from sqlalchemy.orm import Session

from app.api.deps import get_current_user, require_permission
from app.core.permissions import Perm
from app.db.session import get_db
from app.models.identified import User
from app.schemas.attachments import AttachmentResponse
from app.schemas.posts import (
    AckStatusResponse,
    CommentCreate, CommentResponse, PostCreate, PostDetailResponse, PostReasonRequest,
    PostResponse, ReportedPostResponse
)
from app.services import attachments as attachment_service
from app.services import audience
from app.services import posts as post_service

router = APIRouter(tags=["Posts & Newsfeed"])


@router.get("", response_model=List[PostDetailResponse])
def list_posts(
    skip: int = Query(0, ge=0),
    limit: int = Query(20, ge=1, le=100),
    category: Optional[str] = None,
    current_user: User = Depends(require_permission(Perm.APP_ACCESS)),
    db: Session = Depends(get_db)
) -> List[PostDetailResponse]:
    """Xem danh sách bản tin nội bộ (phân loại, bài ghim đứng đầu)."""
    return post_service.list_posts(db, current_user, skip, limit, category)


@router.post("", response_model=PostResponse, status_code=status.HTTP_201_CREATED)
def create_post(
    post_in: PostCreate,
    current_user: User = Depends(require_permission(Perm.FEED_POST)),
    db: Session = Depends(get_db)
) -> PostResponse:
    """Đăng bài (có thể ẩn danh)."""
    return post_service.create_post(db, current_user, post_in)


@router.get("/departments", response_model=List[str])
def list_departments(
    current_user: User = Depends(require_permission(Perm.APP_ACCESS)),
    db: Session = Depends(get_db)
) -> List[str]:
    return audience.list_departments(db)


# Các route kiểm duyệt đặt trước `/{post_id}`.
@router.get("/moderation/reports", response_model=List[ReportedPostResponse])
def list_reported_anonymous_posts(
    current_user: User = Depends(require_permission(Perm.IDENTITY_APPROVE)),
    db: Session = Depends(get_db)
) -> List[ReportedPostResponse]:
    return post_service.list_reported_anonymous_posts(db)


@router.post("/moderation/{post_id}/approve-unmask", response_model=ReportedPostResponse)
def approve_post_unmask(
    post_id: int,
    request: PostReasonRequest,
    current_user: User = Depends(require_permission(Perm.IDENTITY_APPROVE)),
    db: Session = Depends(get_db)
) -> ReportedPostResponse:
    return post_service.approve_unmask(db, current_user, post_id, request.reason)


@router.post("/{post_id}/report", status_code=status.HTTP_204_NO_CONTENT)
def report_post(
    post_id: int,
    request: PostReasonRequest,
    current_user: User = Depends(require_permission(Perm.APP_ACCESS)),
    db: Session = Depends(get_db)
) -> None:
    post_service.report_post(db, current_user, post_id, request.reason)


@router.get("/{post_id}", response_model=PostDetailResponse)
def get_post(
    post_id: int,
    current_user: User = Depends(require_permission(Perm.APP_ACCESS)),
    db: Session = Depends(get_db)
) -> PostDetailResponse:
    """Xem chi tiết bài viết kèm bình luận."""
    return post_service.get_post(db, current_user, post_id)


@router.delete("/{post_id}", status_code=status.HTTP_204_NO_CONTENT)
def delete_post(
    post_id: int,
    current_user: User = Depends(get_current_user),
    db: Session = Depends(get_db)
) -> None:
    """Xóa bài viết (Quản trị viên hoặc người đăng)."""
    post_service.delete_post(db, current_user, post_id)


@router.post("/{post_id}/comments", response_model=CommentResponse, status_code=status.HTTP_201_CREATED)
def create_comment(
    post_id: int,
    comment_in: CommentCreate,
    current_user: User = Depends(require_permission(Perm.FEED_COMMENT)),
    db: Session = Depends(get_db)
) -> CommentResponse:
    """Thêm bình luận."""
    return post_service.add_comment(db, current_user, post_id, comment_in.content)


@router.post("/{post_id}/attachments", response_model=AttachmentResponse, status_code=status.HTTP_201_CREATED)
def upload_attachment(
    post_id: int,
    file: UploadFile = File(...),
    current_user: User = Depends(require_permission(Perm.FEED_POST)),
    db: Session = Depends(get_db)
) -> AttachmentResponse:
    content = file.file.read(attachment_service.MAX_FILE_BYTES + 1)
    return post_service.add_attachment(db, current_user, post_id, file.filename, content)


@router.post("/{post_id}/ack", status_code=status.HTTP_204_NO_CONTENT)
def acknowledge_post(
    post_id: int,
    current_user: User = Depends(require_permission(Perm.APP_ACCESS)),
    db: Session = Depends(get_db)
) -> None:
    post_service.acknowledge(db, current_user, post_id)


@router.get("/{post_id}/ack-status", response_model=AckStatusResponse)
def post_ack_status(
    post_id: int,
    current_user: User = Depends(require_permission(Perm.APP_ACCESS)),
    db: Session = Depends(get_db)
) -> AckStatusResponse:
    return post_service.ack_status(db, current_user, post_id)
