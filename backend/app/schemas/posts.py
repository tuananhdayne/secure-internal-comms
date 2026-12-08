from datetime import datetime
from typing import Optional, List
from pydantic import BaseModel, ConfigDict, Field

from app.schemas.attachments import AttachmentResponse


class CommentCreate(BaseModel):
    content: str


class CommentResponse(BaseModel):
    id: int
    post_id: int
    author_id: int
    content: str
    created_at: datetime
    author_name: Optional[str] = None

    model_config = ConfigDict(from_attributes=True)


class PostCreate(BaseModel):
    title: str = Field(min_length=1, max_length=255)
    content: str = Field(min_length=1, max_length=5000)
    category: str = "GENERAL"
    attachment_url: Optional[str] = None
    is_pinned: bool = False
    is_anonymous: bool = False
    audience_departments: List[str] = Field(default_factory=list, max_length=50)
    requires_ack: bool = False


class PostResponse(BaseModel):
    id: int
    author_id: Optional[int]
    title: str
    content: str
    category: str
    attachment_url: Optional[str]
    is_pinned: bool
    created_at: datetime
    author_name: Optional[str] = None
    can_delete: bool = False
    is_anonymous: bool = False
    audience_departments: List[str] = []
    requires_ack: bool = False
    acknowledged: bool = False
    is_mine: bool = False
    attachments: List[AttachmentResponse] = []

    model_config = ConfigDict(from_attributes=True)


class PostDetailResponse(PostResponse):
    comments: List[CommentResponse] = []


class PostReasonRequest(BaseModel):
    reason: str = Field(min_length=5, max_length=500)


class RevealedAuthor(BaseModel):
    employee_code: str
    full_name: str


class ReportedPostResponse(BaseModel):
    post_id: int
    title: str
    content: str
    report_reasons: List[str]
    approved_roles: List[str]
    revealed_author: Optional[RevealedAuthor] = None


class AckStatusResponse(BaseModel):
    acknowledged: List[str]
    pending: List[str]
