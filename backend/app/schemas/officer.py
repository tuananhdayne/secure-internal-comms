from datetime import datetime
from typing import List, Optional
from pydantic import BaseModel, ConfigDict, Field

from app.schemas.anonymous import CaseEvidenceResponse, CaseMessageResponse


class CaseStatusUpdate(BaseModel):
    status: str  # PENDING, INVESTIGATING, RESOLVED, REJECTED


class OfficerReplyRequest(BaseModel):
    """Nội dung phản hồi (qua TLS). Server mã hóa tới khóa hồ sơ và ký bằng khóa Ban Thanh tra."""
    message: str = Field(..., min_length=1, max_length=5000)


class OfficerCaseSummary(BaseModel):
    id: int
    case_token: str
    category: str
    status: str
    created_bucket: datetime
    evidences_count: int

    model_config = ConfigDict(from_attributes=True)


class DecryptedCaseResponse(BaseModel):
    id: int
    case_token: str
    category: str
    status: str
    decrypted_title: str
    decrypted_description: str
    created_bucket: datetime
    evidences: List[CaseEvidenceResponse] = []
    messages: List[CaseMessageResponse] = []
