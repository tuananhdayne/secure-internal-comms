"""Mật khẩu tạm do Quản trị viên / người vận hành đặt: bắt đổi lần đầu, hết hạn sau 72 giờ."""
from datetime import datetime, timedelta, timezone

from fastapi.testclient import TestClient

from app.core.security import get_password_hash
from app.db.session import SessionLocal
from app.main import app
from app.models.identified import User
from app.services.passwords import TEMP_PASSWORD_TTL, set_temporary_password, temporary_password_expired
from tests.credentials import ADMIN_PW, INITIAL_PW, api_login_form, random_password, web_login_form

client = TestClient(app)
TEMP = INITIAL_PW


def _make_user(code: str, role: str = "EMPLOYEE", expires_delta: timedelta | None = None) -> None:
    with SessionLocal() as db:
        db.query(User).filter(User.employee_code == code).delete()
        user = User(employee_code=code, full_name="Thu Mat Khau", department="Phòng thử", role=role,
                    password_hash="", is_active=True)
        set_temporary_password(user, TEMP, revoke_sessions=False)
        if expires_delta is not None:
            user.temp_password_expires_at = datetime.now(timezone.utc) + expires_delta
        db.add(user)
        db.commit()


def test_set_temporary_password_forces_change_and_expires_in_72h():
    user = User(employee_code="X", full_name="X", department="X", password_hash=get_password_hash(random_password()),
                token_version=3)
    set_temporary_password(user, TEMP)
    assert user.must_change_password is True
    assert user.token_version == 4  # phiên cũ bị thu hồi
    remaining = user.temp_password_expires_at - datetime.now(timezone.utc)
    assert TEMP_PASSWORD_TTL - timedelta(minutes=1) < remaining <= TEMP_PASSWORD_TTL
    assert not temporary_password_expired(user)


def test_naive_expiry_from_sqlite_is_treated_as_utc():
    user = User(must_change_password=True,
                temp_password_expires_at=(datetime.now(timezone.utc) - timedelta(seconds=1)).replace(tzinfo=None))
    assert temporary_password_expired(user)


def test_expiry_ignored_once_password_was_changed():
    user = User(must_change_password=False, temp_password_expires_at=datetime.now(timezone.utc) - timedelta(days=9))
    assert not temporary_password_expired(user)


def test_app_login_with_valid_temp_password_must_change_first():
    _make_user("TMP_OK")
    resp = client.post("/api/v1/auth/login", data=api_login_form("TMP_OK", TEMP))
    assert resp.status_code == 200
    assert resp.json()["must_change_password"] is True


def test_app_login_with_expired_temp_password_is_refused():
    _make_user("TMP_OLD", expires_delta=timedelta(hours=-1))
    resp = client.post("/api/v1/auth/login", data=api_login_form("TMP_OLD", TEMP))
    assert resp.status_code == 403
    assert "hết hạn" in resp.json()["detail"]


def test_web_login_with_expired_temp_password_is_refused():
    _make_user("TMP_WEB_OLD", role="BOARD_DIRECTOR", expires_delta=timedelta(hours=-1))
    resp = client.post("/admin/login", data=web_login_form("TMP_WEB_OLD", TEMP), follow_redirects=False)
    assert resp.status_code == 200
    assert "hết hạn" in resp.text
    assert "admin_token" not in resp.cookies


def test_admin_created_account_gets_temporary_password():
    with SessionLocal() as db:
        admin = db.query(User).filter(User.employee_code == "AD_TMP").first()
        if not admin:
            db.add(User(employee_code="AD_TMP", full_name="QT", department="CNTT", role="SYSTEM_ADMIN",
                        password_hash=get_password_hash(ADMIN_PW), is_active=True))
            db.commit()
    login = client.post("/admin/login", data=web_login_form("AD_TMP", ADMIN_PW), follow_redirects=False)
    cookie = {"admin_token": login.cookies.get("admin_token")}
    resp = client.post("/admin/users/create", data={
        "employee_code": "NV_TMP_NEW", "full_name": "Moi", "department": "Phòng thử",
        "role": "EMPLOYEE", "password": TEMP}, cookies=cookie, follow_redirects=False)
    assert resp.headers["location"] == "/admin/users?ok=user_created"
    with SessionLocal() as db:
        created = db.query(User).filter(User.employee_code == "NV_TMP_NEW").first()
        assert created.must_change_password is True
        assert created.temp_password_expires_at is not None


# ----- Quản trị viên đặt lại mật khẩu trên cổng web -----

def _admin_cookie() -> dict:
    with SessionLocal() as db:
        if not db.query(User).filter(User.employee_code == "AD_TMP").first():
            db.add(User(employee_code="AD_TMP", full_name="QT", department="CNTT", role="SYSTEM_ADMIN",
                        password_hash=get_password_hash(ADMIN_PW), is_active=True))
            db.commit()
    login = client.post("/admin/login", data=web_login_form("AD_TMP", ADMIN_PW), follow_redirects=False)
    return {"admin_token": login.cookies.get("admin_token")}


def test_admin_resets_employee_password_as_temporary():
    _make_user("NV_RESET")
    with SessionLocal() as db:
        user = db.query(User).filter(User.employee_code == "NV_RESET").first()
        user.must_change_password = False
        user.temp_password_expires_at = None
        db.commit()
        uid, old_version = user.id, user.token_version
    new_pw = random_password()
    resp = client.post(f"/admin/users/{uid}/reset-password", data={"password": new_pw},
                       cookies=_admin_cookie(), follow_redirects=False)
    assert resp.headers["location"] == "/admin/users?ok=user_password_reset"
    with SessionLocal() as db:
        user = db.get(User, uid)
        assert user.must_change_password is True
        assert user.temp_password_expires_at is not None
        assert user.token_version == old_version + 1  # phiên cũ bị thu hồi
    login = client.post("/api/v1/auth/login", data=api_login_form("NV_RESET", new_pw))
    assert login.status_code == 200 and login.json()["must_change_password"] is True


def test_admin_cannot_reset_privileged_account_on_web():
    _make_user("TT_RESET", role="COMPLIANCE_OFFICER")
    with SessionLocal() as db:
        uid = db.query(User).filter(User.employee_code == "TT_RESET").first().id
    resp = client.post(f"/admin/users/{uid}/reset-password", data={"password": random_password()},
                       cookies=_admin_cookie(), follow_redirects=False)
    assert resp.status_code == 403


def test_reset_password_requires_user_manage_permission():
    _make_user("NV_RESET2")
    with SessionLocal() as db:
        uid = db.query(User).filter(User.employee_code == "NV_RESET2").first().id
    client.cookies.clear()  # không mang cookie đăng nhập của test trước
    resp = client.post(f"/admin/users/{uid}/reset-password", data={"password": random_password()},
                       follow_redirects=False)
    assert resp.status_code in (302, 303) and resp.headers["location"] == "/admin/login"
