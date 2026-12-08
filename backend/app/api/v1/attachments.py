"""Tải tệp đính kèm. Logic và kiểm quyền nằm ở `app/services/attachments.py`."""

from fastapi import APIRouter, Depends
from fastapi.responses import Response
from sqlalchemy.orm import Session

from app.api.deps import require_permission
from app.core.permissions import Perm
from app.db.session import get_db
from app.models.identified import User
from app.services import attachments as attachment_service

router = APIRouter(tags=["Attachments"])


@router.get("/{attachment_id}")
def download_attachment(
    attachment_id: int,
    current_user: User = Depends(require_permission(Perm.APP_ACCESS)),
    db: Session = Depends(get_db),
) -> Response:
    return attachment_service.download(db, current_user, attachment_id)
