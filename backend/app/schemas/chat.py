from datetime import datetime
from typing import List, Literal, Optional

from pydantic import BaseModel, Field

from app.schemas.attachments import AttachmentResponse

MAX_MESSAGE_LENGTH = 4000


class DirectoryUser(BaseModel):
    id: int
    employee_code: str
    full_name: str
    department: str


class ConversationCreate(BaseModel):
    type: Literal["DIRECT", "GROUP"]
    name: Optional[str] = Field(default=None, max_length=100)
    member_ids: List[int] = Field(default_factory=list, max_length=200)


class MembersAdd(BaseModel):
    member_ids: List[int] = Field(min_length=1, max_length=200)


class ConversationResponse(BaseModel):
    id: int
    type: str
    name: str
    is_owner: bool
    members: List[DirectoryUser]
    unread_count: int = 0
    last_message_at: Optional[datetime] = None
    last_message_preview: Optional[str] = None


class ChatMessageCreate(BaseModel):
    content: str = Field(min_length=1, max_length=MAX_MESSAGE_LENGTH)
    is_anonymous: bool = False


class ChatMessageResponse(BaseModel):
    id: int
    sender_name: str
    content: str
    is_anonymous: bool
    is_hidden: bool
    is_mine: bool
    created_at: datetime
    attachment: Optional[AttachmentResponse] = None


class ReasonRequest(BaseModel):
    reason: str = Field(min_length=5, max_length=500)


class ReportedMessageResponse(BaseModel):
    message_id: int
    conversation_name: str
    content: str
    is_hidden: bool
    report_reasons: List[str]
    approved_roles: List[str]
    revealed_sender: Optional[DirectoryUser] = None


class UnreadCount(BaseModel):
    count: int
