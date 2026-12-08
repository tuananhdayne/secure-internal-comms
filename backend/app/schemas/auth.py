from datetime import datetime
from pydantic import BaseModel, ConfigDict, Field


class LoginRequest(BaseModel):
    employee_code: str
    password: str


class TokenResponse(BaseModel):
    access_token: str
    token_type: str = "bearer"
    role: str = "EMPLOYEE"
    must_change_password: bool = False


class UserResponse(BaseModel):
    id: int
    employee_code: str
    full_name: str
    department: str
    role: str
    is_active: bool
    must_change_password: bool = False
    created_at: datetime

    model_config = ConfigDict(from_attributes=True)


class ChangePasswordRequest(BaseModel):
    current_password: str = Field(min_length=1, max_length=128)
    new_password: str = Field(min_length=1, max_length=128)
