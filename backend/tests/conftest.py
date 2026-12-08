"""Cô lập môi trường kiểm thử.

Trước đây bộ test ghi thẳng vào `backend/app.db` và `backend/uploads/` thật: các test web
đặt lại mật khẩu của AD001/TT001 nên tài khoản demo (admin123/officer123) bị hỏng sau mỗi
lần chạy pytest, và thư mục uploads đầy tệp rác. File này trỏ CSDL + uploads sang thư mục
tạm TRƯỚC khi `app` được import (Settings và engine được khởi tạo lúc import).
"""
import os

import pytest
import tempfile
from pathlib import Path

_TMP = Path(tempfile.mkdtemp(prefix="atbm_test_"))
os.environ.setdefault("DATABASE_URL", f"sqlite:///{_TMP / 'test.db'}")
os.environ.setdefault("UPLOAD_DIR", str(_TMP / "uploads"))
os.environ.setdefault("LOG_FILE", "")  # test không ghi file log
os.environ.setdefault("ENABLE_API_DOCS", "true")  # test_main kiểm tra lược đồ OpenAPI

from app.db.session import Base, SessionLocal, engine  # noqa: E402
from app.db import seed  # noqa: E402

# Tài khoản mẫu dùng mật khẩu ngẫu nhiên của lần chạy này (tests/credentials.py) thay cho mật khẩu demo
# viết cứng trong seed. Sửa ngay danh sách trong bộ nhớ nên MỌI lần seed (kể cả test tự dựng lại CSDL) đều áp dụng.
from tests.credentials import ADMIN_PW, DIRECTOR_PW, EMPLOYEE_PW, OFFICER_PW  # noqa: E402

_SEED_PASSWORDS = {"NV001": EMPLOYEE_PW, "NV002": EMPLOYEE_PW, "TT001": OFFICER_PW,
                   "GD001": DIRECTOR_PW, "AD001": ADMIN_PW}
for _user in seed.DEFAULT_USERS:
    _user["raw_password"] = _SEED_PASSWORDS[_user["employee_code"]]

Base.metadata.create_all(bind=engine)
with SessionLocal() as _db:
    seed.seed_database(_db)


@pytest.fixture(autouse=True)
def _reset_login_throttle():
    """Bộ đếm đăng nhập sai sống trong bộ nhớ tiến trình: reset để các test không ảnh hưởng nhau."""
    from app.services.login_throttle import login_throttle
    login_throttle.reset()
    yield
    login_throttle.reset()
