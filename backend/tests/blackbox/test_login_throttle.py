"""Chống dò mật khẩu + tắt /docs trên bản bàn giao."""
import pytest
from fastapi.testclient import TestClient

from app.core.config import Settings, settings
from app.main import app
from app.services.login_throttle import LoginThrottle
from tests.credentials import EMPLOYEE_PW, OFFICER_PW, web_login_form

client = TestClient(app)


class _Clock:
    def __init__(self) -> None:
        self.now = 1000.0

    def __call__(self) -> float:
        return self.now


@pytest.fixture(autouse=True)
def _clean_table():
    from app.services.login_throttle import login_throttle as lt
    lt.reset()
    yield
    lt.reset()


def test_state_survives_new_instance() -> None:
    """Bộ đếm lưu trong CSDL: instance mới (giả lập khởi động lại / worker khác) vẫn thấy khóa."""
    clock = _Clock()
    LoginThrottle(max_failures=2, window_seconds=60, lockout_seconds=120, clock=clock).record_failure("PERSIST")
    LoginThrottle(max_failures=2, window_seconds=60, lockout_seconds=120, clock=clock).record_failure("PERSIST")
    assert LoginThrottle(max_failures=2, window_seconds=60, lockout_seconds=120, clock=clock).retry_after("persist") > 0


def test_throttle_locks_after_max_failures_and_expires() -> None:
    clock = _Clock()
    t = LoginThrottle(max_failures=3, window_seconds=60, lockout_seconds=120, clock=clock)
    for _ in range(2):
        t.record_failure("nv001")
    assert t.retry_after("NV001") == 0
    t.record_failure(" NV001 ")  # chuẩn hóa hoa/thường + khoảng trắng
    assert t.retry_after("nv001") > 0
    clock.now += 121
    assert t.retry_after("NV001") == 0


def test_throttle_failures_outside_window_do_not_count() -> None:
    clock = _Clock()
    t = LoginThrottle(max_failures=3, window_seconds=60, lockout_seconds=120, clock=clock)
    t.record_failure("NV001"); t.record_failure("NV001")
    clock.now += 61
    t.record_failure("NV001")
    assert t.retry_after("NV001") == 0


def test_success_resets_counter() -> None:
    clock = _Clock()
    t = LoginThrottle(max_failures=2, window_seconds=60, lockout_seconds=120, clock=clock)
    t.record_failure("NV001")
    t.record_success("NV001")
    t.record_failure("NV001")
    assert t.retry_after("NV001") == 0


def _api_login(code: str, password: str):
    return client.post("/api/v1/auth/login", data={"username": code, "password": password})


def test_api_login_locked_even_with_correct_password() -> None:
    for _ in range(settings.LOGIN_MAX_FAILURES):
        assert _api_login("NV002", "sai-mat-khau").status_code == 400
    locked = _api_login("NV002", EMPLOYEE_PW)
    assert locked.status_code == 429
    assert int(locked.headers["Retry-After"]) > 0
    # Tài khoản khác không bị ảnh hưởng
    assert _api_login("NV001", EMPLOYEE_PW).status_code == 200


def test_web_login_lockout() -> None:
    for _ in range(settings.LOGIN_MAX_FAILURES):
        client.post("/admin/login", data={"employee_code": "TT001", "password": "sai"}, follow_redirects=False)
    resp = client.post("/admin/login", data=web_login_form("TT001", OFFICER_PW), follow_redirects=False)
    assert resp.status_code == 429
    assert "sai quá nhiều lần" in resp.text
    assert "admin_token" not in resp.cookies


def test_api_docs_disabled_by_default(monkeypatch) -> None:
    monkeypatch.delenv("ENABLE_API_DOCS", raising=False)
    assert Settings(_env_file=None).ENABLE_API_DOCS is False
