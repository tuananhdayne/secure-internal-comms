"""Hồi quy cho các lỗ hổng tìm thấy khi red team (12/2026).

1. Hạn mức xin chữ ký mù (5/tuần) bị vượt khi gửi đồng thời.
2. Hạn mức đăng ẩn danh (5/ngày) bị vượt khi gửi đồng thời + HTTP 500 do tạo trùng dòng hạn mức.
3. Dò mã nhân viên có tồn tại qua thời gian đăng nhập (bcrypt chỉ chạy khi mã có thật).
4. Kênh nộp hồ sơ (không cần đăng nhập) mã hóa + ghi tệp TRƯỚC khi kiểm chữ ký.
"""
import concurrent.futures as cf
import secrets

import pytest

from fastapi.testclient import TestClient

from app.api.v1 import anonymous as anonymous_route
from app.core import security
from app.core.config import settings
from app.core.security import create_access_token, get_password_hash
from app.db.session import Base, SessionLocal, engine
from app.main import app
from app.models.identified import User
from app.services import anonymity
from app.services import evidence as evidence_service
from tests.credentials import WRONG_PW, api_login_form, web_login_form

client = TestClient(app)


@pytest.fixture(autouse=True, scope="module")
def _tables():
    # Tạo bảng lúc test chạy (file test khác có thể đã xóa bảng khi kết thúc).
    Base.metadata.create_all(bind=engine)
    yield


def _fresh_employee() -> dict:
    """Nhân viên mới (chưa dùng lượt nào) và header token của họ."""
    code = "RT" + secrets.token_hex(4).upper()
    with SessionLocal() as db:
        user = User(employee_code=code, full_name="Red Team", department="Phòng thử", role="EMPLOYEE",
                    password_hash=get_password_hash(secrets.token_urlsafe(12)), is_active=True)
        db.add(user)
        db.commit()
        uid, version = user.id, user.token_version
    return {"Authorization": f"Bearer {create_access_token(str(uid), 'EMPLOYEE', version=version)}"}


def _burst(fn, n: int = 16) -> list:
    with cf.ThreadPoolExecutor(n) as pool:
        return list(pool.map(lambda _: fn(), range(n)))


def test_blind_sign_quota_holds_under_concurrent_requests():
    headers = _fresh_employee()
    codes = _burst(lambda: client.post("/api/v1/compliance/blind-sign", headers=headers,
                                       json={"blinded_hash": str(secrets.randbits(512))}).status_code)
    assert codes.count(200) == settings.WEEKLY_BLIND_SIGN_QUOTA, codes
    assert set(codes) <= {200, 429}, codes  # không có lỗi 500


def test_invalid_blinded_hash_does_not_consume_quota():
    headers = _fresh_employee()
    for _ in range(3):
        assert client.post("/api/v1/compliance/blind-sign", headers=headers,
                           json={"blinded_hash": "khong-phai-so"}).status_code == 400
    ok = client.post("/api/v1/compliance/blind-sign", headers=headers, json={"blinded_hash": str(secrets.randbits(512))})
    assert ok.status_code == 200
    assert ok.json()["remaining_quota"] == settings.WEEKLY_BLIND_SIGN_QUOTA - 1


def test_anonymous_post_quota_holds_under_concurrent_requests():
    headers = _fresh_employee()
    codes = _burst(lambda: client.post("/api/v1/posts", headers=headers, json={
        "title": "an danh", "content": "x", "is_pinned": False, "is_anonymous": True}).status_code)
    assert sum(1 for c in codes if c < 300) == anonymity.DAILY_ANONYMOUS_POST_LIMIT, codes
    assert all(c < 300 or c == 429 for c in codes), codes  # không có lỗi 500


def test_login_runs_bcrypt_even_for_unknown_employee_code(monkeypatch):
    calls = []
    real = security.verify_password
    monkeypatch.setattr(security, "verify_password", lambda p, h: calls.append(h) or real(p, h))

    assert client.post("/api/v1/auth/login", data=api_login_form("KHONG_TON_TAI_1", WRONG_PW)).status_code == 400
    assert client.post("/admin/login", data=web_login_form("KHONG_TON_TAI_2", WRONG_PW)).status_code == 200
    assert len(calls) == 2  # mỗi lần đăng nhập với mã không tồn tại vẫn so bcrypt (thời gian như nhau)


def test_evidence_is_not_encrypted_or_written_when_signature_is_invalid(monkeypatch):
    def must_not_run(*_args, **_kwargs):
        raise AssertionError("đã mã hóa / ghi tệp trước khi kiểm chữ ký")
    monkeypatch.setattr(evidence_service, "encrypt_blob", must_not_run)
    before = set((settings.uploads_path / "evidences").glob("*")) if (settings.uploads_path / "evidences").exists() else set()

    resp = client.post("/api/v1/anonymous/cases", data={
        "category": "Khác", "encrypted_title": "aa", "encrypted_description": "bb",
        "payload_ephemeral_pub": "04" + "ab" * 64, "payload_iv": "00" * 12, "payload_auth_tag": "00" * 16,
        "case_token": "CASE-" + secrets.token_hex(16), "case_public_key": "04" + "cd" * 64,
        "unblinded_signature": str(secrets.randbits(2048)),
    }, files=[("files", ("anh.jpg", b"\xff\xd8\xff" + b"0" * 2048, "image/jpeg"))])

    assert resp.status_code == 400
    assert resp.json()["detail"] == anonymous_route.ERR_SIG_INVALID
    after = set((settings.uploads_path / "evidences").glob("*")) if (settings.uploads_path / "evidences").exists() else set()
    assert after == before


# ----- Phát hiện của subagent red team -----

def _employee_in(department: str) -> dict:
    code = "RD" + secrets.token_hex(4).upper()
    with SessionLocal() as db:
        user = User(employee_code=code, full_name="Phong ban", department=department, role="EMPLOYEE",
                    password_hash=get_password_hash(secrets.token_urlsafe(12)), is_active=True)
        db.add(user)
        db.commit()
        uid, version = user.id, user.token_version
    return {"Authorization": f"Bearer {create_access_token(str(uid), 'EMPLOYEE', version=version)}"}


def test_delete_does_not_reveal_posts_of_other_departments():
    """Xóa bài phòng khác phải trả 404 như xem / báo cáo, không phải 403 (403 lộ bài có tồn tại)."""
    author = _employee_in("Phòng Kín")
    outsider = _employee_in("Phòng Ngoài")
    post = client.post("/api/v1/posts", headers=author, json={
        "title": "noi bo", "content": "x", "is_pinned": False, "is_anonymous": False,
        "audience_departments": ["Phòng Kín"]})
    assert post.status_code == 201, post.text
    pid = post.json()["id"]
    assert client.get(f"/api/v1/posts/{pid}", headers=outsider).status_code == 404
    assert client.delete(f"/api/v1/posts/{pid}", headers=outsider).status_code == 404
    assert client.delete("/api/v1/posts/987654321", headers=outsider).status_code == 404


def test_named_comments_are_rate_limited():
    from app.services import quota
    headers = _fresh_employee()
    pid = client.post("/api/v1/posts", headers=headers, json={
        "title": "binh luan", "content": "x", "is_pinned": False, "is_anonymous": False}).json()["id"]
    codes = [client.post(f"/api/v1/posts/{pid}/comments", headers=headers, json={"content": f"c{i}"}).status_code
             for i in range(quota.COMMENTS_PER_WINDOW + 3)]
    assert codes.count(201) == quota.COMMENTS_PER_WINDOW, codes
    assert codes[-1] == 429


def test_named_posts_are_rate_limited():
    from app.services import quota
    headers = _fresh_employee()
    codes = [client.post("/api/v1/posts", headers=headers, json={
        "title": f"bai {i}", "content": "x", "is_pinned": False, "is_anonymous": False}).status_code
        for i in range(quota.POSTS_PER_WINDOW + 2)]
    assert codes.count(201) == quota.POSTS_PER_WINDOW, codes
    assert codes[-1] == 429


def test_signed_fields_containing_separator_are_rejected():
    resp = client.post("/api/v1/anonymous/cases", data={
        "category": "Khác|chen", "encrypted_title": "aa", "encrypted_description": "bb",
        "payload_ephemeral_pub": "04" + "ab" * 64, "payload_iv": "00" * 12, "payload_auth_tag": "00" * 16,
        "case_token": "CASE-" + secrets.token_hex(16), "case_public_key": "04" + "cd" * 64,
        "unblinded_signature": str(secrets.randbits(2048)),
    })
    assert resp.status_code == 400
    assert "ký tự không hợp lệ" in resp.json()["detail"]
