from datetime import datetime, timedelta, timezone
from typing import Any, Optional
import bcrypt
from jose import jwt

from app.core.config import settings


def verify_password(plain_password: str, hashed_password: str) -> bool:
    """Xác thực mật khẩu người dùng qua bcrypt."""
    password_bytes = plain_password.encode("utf-8")
    hashed_bytes = hashed_password.encode("utf-8")
    return bcrypt.checkpw(password_bytes, hashed_bytes)


def get_password_hash(password: str) -> str:
    """Băm mật khẩu người dùng an toàn bằng bcrypt."""
    password_bytes = password.encode("utf-8")
    salt = bcrypt.gensalt()
    return bcrypt.hashpw(password_bytes, salt).decode("utf-8")


# Bản băm giả (cùng chi phí bcrypt) để so khi mã nhân viên không tồn tại.
_DUMMY_HASH: Optional[str] = None


def check_login_password(user: Any, plain_password: str) -> bool:
    """So mật khẩu đăng nhập với thời gian như nhau dù mã nhân viên có tồn tại hay không.

    Lỗi cũ (red team): mã có thật trả lời ~200 ms (chạy bcrypt), mã không có ~3 ms -> đo thời gian là
    biết mã nào tồn tại (vd. dò ra tài khoản Thanh tra để đoán mật khẩu / cố tình làm khóa).
    """
    global _DUMMY_HASH
    if user is None:
        if _DUMMY_HASH is None:
            _DUMMY_HASH = get_password_hash("khong-ton-tai")
        verify_password(plain_password, _DUMMY_HASH)
        return False
    return verify_password(plain_password, user.password_hash)


def create_access_token(
    subject: str,
    role: str,
    expires_delta: Optional[timedelta] = None,
    version: int = 0,
) -> str:
    """Tạo JWT Access Token chứa subject (user_id), role và phiên bản token của tài khoản."""
    now = datetime.now(timezone.utc)
    if expires_delta:
        expire = now + expires_delta
    else:
        expire = now + timedelta(minutes=settings.ACCESS_TOKEN_EXPIRE_MINUTES)

    to_encode: dict[str, Any] = {
        "sub": str(subject),
        "role": role,
        "exp": expire,
        "iat": now,
        "ver": version,
    }
    encoded_jwt = jwt.encode(
        to_encode,
        settings.JWT_SECRET_KEY,
        algorithm=settings.JWT_ALGORITHM
    )
    return encoded_jwt


def token_is_current(payload: dict[str, Any], token_version: int) -> bool:
    """Token còn hiệu lực với tài khoản: chưa đổi mật khẩu kể từ lúc cấp."""
    return payload.get("ver", 0) == token_version


def decode_access_token(token: str) -> Optional[dict[str, Any]]:
    """Giải mã và xác thực JWT token."""
    try:
        payload = jwt.decode(
            token,
            settings.JWT_SECRET_KEY,
            algorithms=[settings.JWT_ALGORITHM]
        )
        return payload
    except Exception:
        return None
