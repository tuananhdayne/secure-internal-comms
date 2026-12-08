"""Đổi mật khẩu và chính sách mật khẩu."""

import logging
from datetime import datetime, timedelta, timezone
from typing import Optional

from fastapi import HTTPException, status
from sqlalchemy.orm import Session

from app.core.security import get_password_hash, verify_password
from app.models.identified import User
from app.services.login_throttle import lockout_message, login_throttle

logger = logging.getLogger(__name__)

MIN_LENGTH = 8
TEMP_PASSWORD_TTL = timedelta(hours=72)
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
    user.temp_password_expires_at = None
    user.token_version = (user.token_version or 0) + 1  # đăng xuất mọi phiên cũ
    db.commit()
    logger.info("Password changed")


def set_temporary_password(user: User, raw_password: str, revoke_sessions: bool = True) -> None:
    """Đặt mật khẩu TẠM do người khác (Quản trị viên / người vận hành máy chủ) nhập.

    Người đặt biết mật khẩu này, nên: chủ tài khoản bắt buộc đổi ở lần đăng nhập đầu (mọi chức năng
    bị chặn tới khi đổi), mật khẩu tạm hết hạn sau 72 giờ nếu chưa dùng, và mọi phiên cũ bị thu hồi.
    Người gọi tự commit.
    """
    user.password_hash = get_password_hash(raw_password)
    user.must_change_password = True
    user.temp_password_expires_at = datetime.now(timezone.utc) + TEMP_PASSWORD_TTL
    if revoke_sessions:  # đặt lại mật khẩu: đăng xuất mọi phiên cũ (tài khoản mới thì chưa có phiên)
        user.token_version = (user.token_version or 0) + 1


TEMP_EXPIRED_MESSAGE = ("Mật khẩu tạm đã hết hạn (quá 72 giờ chưa đổi). "
                        "Vui lòng liên hệ Quản trị viên để được cấp lại.")


def temporary_password_expired(user: User) -> bool:
    """True nếu tài khoản còn dùng mật khẩu tạm và mật khẩu đó đã quá hạn."""
    expires = user.temp_password_expires_at
    if not user.must_change_password or expires is None:
        return False
    if expires.tzinfo is None:  # SQLite trả về datetime không múi giờ (đã lưu theo UTC)
        expires = expires.replace(tzinfo=timezone.utc)
    return datetime.now(timezone.utc) >= expires
