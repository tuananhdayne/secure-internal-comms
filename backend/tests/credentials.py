"""Mật khẩu dùng trong bộ kiểm thử.

Sinh NGẪU NHIÊN mỗi lần chạy pytest thay vì viết cứng trong mã: chuỗi như "AdminPass123@" trong test
bị công cụ quét bí mật (GitGuardian) báo là "lộ mật khẩu" ở mỗi pull request, dù chỉ dùng với CSDL tạm.
Báo động nhầm lặp lại làm người xem quen bỏ qua cảnh báo — kể cả cảnh báo thật.

Mọi giá trị đều thỏa chính sách mật khẩu (>= 8 ký tự, có cả chữ và số).
"""
import secrets


def random_password() -> str:
    """Mật khẩu ngẫu nhiên hợp lệ, khác nhau mỗi lần gọi."""
    return "Tt9" + secrets.token_urlsafe(12)


# Tài khoản mẫu (seed) và tài khoản tạo trong test dùng chung các giá trị này trong cả một lần chạy.
ADMIN_PW = random_password()      # AD001 và các Quản trị viên tạo trong test
OFFICER_PW = random_password()    # TT001 và các Cán bộ Thanh tra tạo trong test
EMPLOYEE_PW = random_password()   # NV001, NV002 và nhân viên tạo trong test
DIRECTOR_PW = random_password()   # GD001
INITIAL_PW = random_password()    # mật khẩu khởi tạo khi Quản trị viên tạo tài khoản qua web
WRONG_PW = random_password()      # chắc chắn sai với mọi tài khoản


def api_login_form(employee_code: str, password: str) -> dict:
    """Form đăng nhập API (OAuth2: username/password)."""
    return {"username": employee_code, "password": password}


def web_login_form(employee_code: str, password: str) -> dict:
    """Form đăng nhập cổng web."""
    return {"employee_code": employee_code, "password": password}
