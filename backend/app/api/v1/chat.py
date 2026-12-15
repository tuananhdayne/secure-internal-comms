"""API trò chuyện và kiểm duyệt. Logic nằm ở `app/services/chat.py`."""

from typing import List

from fastapi import APIRouter, Depends, File, Query, UploadFile, status
from sqlalchemy.orm import Session

from app.api.deps import require_permission
from app.core.permissions import Perm
from app.db.session import get_db
from app.models.identified import User
from app.schemas.chat import (
    ChatMessageCreate, ChatMessageResponse, ConversationCreate, ConversationResponse,
    DirectoryUser, MembersAdd, ReasonRequest, ReportedMessageResponse, UnreadCount
)
from app.services import attachments as attachment_service
from app.services import chat as chat_service

router = APIRouter(tags=["Chat & Anonymous Posting"])


@router.get("/users", response_model=List[DirectoryUser])
def list_directory(
    current_user: User = Depends(require_permission(Perm.CHAT)),
    db: Session = Depends(get_db),
) -> List[DirectoryUser]:
    return chat_service.list_directory(db, current_user)


@router.get("/conversations", response_model=List[ConversationResponse])
def list_conversations(
    current_user: User = Depends(require_permission(Perm.CHAT)),
    db: Session = Depends(get_db),
) -> List[ConversationResponse]:
    return chat_service.list_conversations(db, current_user)


@router.get("/unread-count", response_model=UnreadCount)
def unread_count(
    current_user: User = Depends(require_permission(Perm.CHAT)),
    db: Session = Depends(get_db),
) -> UnreadCount:
    return UnreadCount(count=chat_service.unread_total(db, current_user))


@router.post("/conversations", response_model=ConversationResponse, status_code=status.HTTP_201_CREATED)
def create_conversation(
    request: ConversationCreate,
    current_user: User = Depends(require_permission(Perm.CHAT)),
    db: Session = Depends(get_db),
) -> ConversationResponse:
    return chat_service.create_conversation(db, current_user, request)


@router.post("/conversations/{conversation_id}/members", response_model=ConversationResponse)
def add_members(
    conversation_id: int,
    request: MembersAdd,
    current_user: User = Depends(require_permission(Perm.CHAT)),
    db: Session = Depends(get_db),
) -> ConversationResponse:
    return chat_service.add_members(db, current_user, conversation_id, request.member_ids)


@router.get("/conversations/{conversation_id}/messages", response_model=List[ChatMessageResponse])
def list_messages(
    conversation_id: int,
    after_id: int = Query(0, ge=0),
    current_user: User = Depends(require_permission(Perm.CHAT)),
    db: Session = Depends(get_db),
) -> List[ChatMessageResponse]:
    return chat_service.list_messages(db, current_user, conversation_id, after_id)


@router.post("/conversations/{conversation_id}/messages", response_model=ChatMessageResponse, status_code=status.HTTP_201_CREATED)
def send_message(
    conversation_id: int,
    request: ChatMessageCreate,
    current_user: User = Depends(require_permission(Perm.CHAT)),
    db: Session = Depends(get_db),
) -> ChatMessageResponse:
    return chat_service.send_message(db, current_user, conversation_id, request)


@router.post("/messages/{message_id}/report", status_code=status.HTTP_204_NO_CONTENT)
def report_message(
    message_id: int,
    request: ReasonRequest,
    current_user: User = Depends(require_permission(Perm.CHAT)),
    db: Session = Depends(get_db),
) -> None:
    chat_service.report_message(db, current_user, message_id, request.reason)


@router.post("/messages/{message_id}/hide", status_code=status.HTTP_204_NO_CONTENT)
def hide_message(
    message_id: int,
    current_user: User = Depends(require_permission(Perm.CHAT)),
    db: Session = Depends(get_db),
) -> None:
    chat_service.hide_message(db, current_user, message_id)


@router.get("/moderation/reports", response_model=List[ReportedMessageResponse])
def list_reported_anonymous_messages(
    current_user: User = Depends(require_permission(Perm.IDENTITY_APPROVE)),
    db: Session = Depends(get_db),
) -> List[ReportedMessageResponse]:
    return chat_service.list_reported_anonymous_messages(db)


@router.post("/moderation/messages/{message_id}/approve-unmask", response_model=ReportedMessageResponse)
def approve_unmask(
    message_id: int,
    request: ReasonRequest,
    current_user: User = Depends(require_permission(Perm.IDENTITY_APPROVE)),
    db: Session = Depends(get_db),
) -> ReportedMessageResponse:
    return chat_service.approve_unmask(db, current_user, message_id, request.reason)


# `members/me` phải khai báo trước `members/{user_id}`.
@router.delete("/conversations/{conversation_id}/members/me", status_code=status.HTTP_204_NO_CONTENT)
def leave_group(
    conversation_id: int,
    current_user: User = Depends(require_permission(Perm.CHAT)),
    db: Session = Depends(get_db),
) -> None:
    chat_service.leave_group(db, current_user, conversation_id)


@router.delete("/conversations/{conversation_id}/members/{user_id}", response_model=ConversationResponse)
def remove_member(
    conversation_id: int,
    user_id: int,
    current_user: User = Depends(require_permission(Perm.CHAT)),
    db: Session = Depends(get_db),
) -> ConversationResponse:
    return chat_service.remove_member(db, current_user, conversation_id, user_id)


@router.post("/conversations/{conversation_id}/files", response_model=ChatMessageResponse, status_code=status.HTTP_201_CREATED)
def send_file(
    conversation_id: int,
    file: UploadFile = File(...),
    current_user: User = Depends(require_permission(Perm.CHAT)),
    db: Session = Depends(get_db),
) -> ChatMessageResponse:
    content = file.file.read(attachment_service.MAX_FILE_BYTES + 1)
    return chat_service.send_file(db, current_user, conversation_id, file.filename, content)
