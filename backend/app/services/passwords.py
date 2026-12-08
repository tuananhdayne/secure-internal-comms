"""Đổi mật khẩu và chính sách mật khẩu."""

import logging
from typing import Optional

from fastapi import HTTPException, status
from sqlalchemy.orm import Session

from app.core.security import get_password_hash, verify_password
from app.models.identified import User
from app.services.login_throttle import lockout_message, login_throttle

logger = logging.getLogger(__name__)

MIN_LENGTH = 8
MAX_BYTES = 72  # bcrypt chỉ dùng 72 byte đầu


def policy_error(new_password: str, current_password: str, employee_code: str) -> Optional[str]:
    if len(new_password) < MIN_LENGTH:
        return f"Mật khẩu mới phải có ít nhất {MIN_LENGTH} ký tự."
    if len(new_password.encode("utf-8")) > MAX_BYTES:
        return "Mật khẩu mới quá dài."
    if not any(c.isalpha() for c in new_password) or not any(c.isdigit() for c in new_password):
        return "Mật khẩu mới phải có cả chữ và số."
    if new_password == current_password:
        return "Mật khẩu mới phải khác mật khẩu hiện tại."
    if employee_code.lower() in new_password.lower():
        return "Mật khẩu mới không được chứa mã nhân viên."
    return None


def change_password(db: Session, user: User, current_password: str, new_password: str) -> None:
    """Đổi mật khẩu; kiểm tra mật khẩu hiện tại có giới hạn số lần thử."""
    retry_after = login_throttle.retry_after(user.employee_code)
    if retry_after:
        raise HTTPException(status.HTTP_429_TOO_MANY_REQUESTS, lockout_message(retry_after))
    if not verify_password(current_password, user.password_hash):
        login_throttle.record_failure(user.employee_code)
        raise HTTPException(status.HTTP_400_BAD_REQUEST, "Mật khẩu hiện tại không đúng.")
    login_throttle.record_success(user.employee_code)

    error = policy_error(new_password, current_password, user.employee_code)
    if error:
        raise HTTPException(status.HTTP_400_BAD_REQUEST, error)
    user.password_hash = get_password_hash(new_password)
    user.must_change_password = False
    user.token_version = (user.token_version or 0) + 1  # đăng xuất mọi phiên cũ
    db.commit()
    logger.info("Password changed")
