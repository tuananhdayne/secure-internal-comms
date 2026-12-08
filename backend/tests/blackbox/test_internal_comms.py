"""Đổi mật khẩu, bài theo phòng ban, tệp đính kèm, xác nhận đã đọc, rời/xóa khỏi nhóm."""

import pytest
from fastapi.testclient import TestClient

from app.core.security import create_access_token, get_password_hash
from app.db import seed
from app.db.session import Base, SessionLocal, engine
from app.main import app
from app.models.chat import Attachment
from app.models.identified import User
from app.services import attachments as attachment_service
from tests.credentials import INITIAL_PW, api_login_form, random_password
NEW_PW = random_password()

client = TestClient(app)

PEOPLE = {
    "it_one": ("EMPLOYEE", "IT"),
    "it_two": ("EMPLOYEE", "IT"),
    "sales": ("EMPLOYEE", "Sales"),
    "director": ("BOARD_DIRECTOR", "Board"),
}
INITIAL_PASSWORD = INITIAL_PW
PDF = b"%PDF-1.4 noi dung bi mat"


@pytest.fixture
def people():
    Base.metadata.drop_all(bind=engine)
    Base.metadata.create_all(bind=engine)
    with SessionLocal() as db:
        records = {
            name: User(employee_code=name, password_hash=get_password_hash(INITIAL_PASSWORD),
                       full_name=name, department=department, role=role)
            for name, (role, department) in PEOPLE.items()
        }
        db.add_all(records.values())
        db.commit()
        result = {
            name: {"id": u.id, "headers": {"Authorization": f"Bearer {create_access_token(str(u.id), u.role)}"}}
            for name, u in records.items()
        }
    yield result
    # Trả lại dữ liệu mẫu cho các test chạy sau (conftest nạp một lần lúc đầu).
    Base.metadata.drop_all(bind=engine)
    Base.metadata.create_all(bind=engine)
    with SessionLocal() as db:
        seed.seed_database(db)


def _require_password_change(name: str) -> None:
    with SessionLocal() as db:
        db.query(User).filter(User.employee_code == name).update({"must_change_password": True})
        db.commit()


def _change(people, name: str, new_password: str, current: str = INITIAL_PASSWORD):
    return client.post("/api/v1/auth/change-password", headers=people[name]["headers"],
                       json={"current_password": current, "new_password": new_password})


def _post(people, author: str, **extra):
    return client.post("/api/v1/posts", headers=people[author]["headers"],
                       json={"title": "Thong bao", "content": "Noi dung", **extra})


def _visible_ids(people, name: str):
    return [p["id"] for p in client.get("/api/v1/posts", headers=people[name]["headers"]).json()]


def _upload(people, author: str, post_id: int, filename: str = "bao-cao.pdf", content: bytes = PDF):
    return client.post(f"/api/v1/posts/{post_id}/attachments", headers=people[author]["headers"],
                       files={"file": (filename, content)})


def _group(people) -> int:
    response = client.post("/api/v1/chat/conversations", headers=people["it_one"]["headers"],
                           json={"type": "GROUP", "name": "Nhom", "member_ids": [people["it_two"]["id"], people["sales"]["id"]]})
    return response.json()["id"]


def _read_messages(people, name: str, group_id: int) -> int:
    return client.get(f"/api/v1/chat/conversations/{group_id}/messages", headers=people[name]["headers"]).status_code


# ---------- Mật khẩu ----------

def test_features_are_blocked_until_initial_password_is_changed(people):
    _require_password_change("it_one")
    response = client.get("/api/v1/posts", headers=people["it_one"]["headers"])
    assert response.status_code == 403


def test_changing_password_unblocks_features(people):
    _require_password_change("it_one")
    response = _change(people, "it_one", NEW_PW)
    assert response.status_code == 200
    fresh = {"Authorization": f"Bearer {response.json()['access_token']}"}
    assert client.get("/api/v1/posts", headers=fresh).status_code == 200


def test_changing_password_revokes_old_tokens(people):
    """Lộ mật khẩu/token: đổi mật khẩu phải đăng xuất ngay mọi phiên cũ, không chờ token hết hạn."""
    old_headers = people["it_one"]["headers"]
    assert client.get("/api/v1/auth/me", headers=old_headers).status_code == 200
    response = _change(people, "it_one", NEW_PW)
    assert response.status_code == 200
    assert client.get("/api/v1/auth/me", headers=old_headers).status_code == 401
    assert client.get("/api/v1/posts", headers=old_headers).status_code == 401
    fresh = {"Authorization": f"Bearer {response.json()['access_token']}"}
    assert client.get("/api/v1/auth/me", headers=fresh).status_code == 200
    # Đăng nhập lại bằng mật khẩu mới cũng nhận token hợp lệ
    login = client.post("/api/v1/auth/login", data=api_login_form("it_one", NEW_PW))
    assert login.status_code == 200
    relogin = {"Authorization": f"Bearer {login.json()['access_token']}"}
    assert client.get("/api/v1/auth/me", headers=relogin).status_code == 200


@pytest.mark.parametrize("new_password", ["Ngan1", "khongcoso", "12345678", INITIAL_PASSWORD, "it_one12345"])
def test_weak_password_is_rejected(people, new_password):
    assert _change(people, "it_one", new_password).status_code == 400


def test_wrong_current_password_is_rejected(people):
    assert _change(people, "it_one", NEW_PW, current="sai-mat-khau").status_code == 400


# ---------- Phòng ban ----------

def test_department_post_is_hidden_from_other_departments(people):
    post_id = _post(people, "it_one", audience_departments=["IT"]).json()["id"]
    assert post_id in _visible_ids(people, "it_two")
    assert post_id not in _visible_ids(people, "sales")
    assert client.get(f"/api/v1/posts/{post_id}", headers=people["sales"]["headers"]).status_code == 404


def test_outsider_cannot_comment_on_department_post(people):
    post_id = _post(people, "it_one", audience_departments=["IT"]).json()["id"]
    response = client.post(f"/api/v1/posts/{post_id}/comments", headers=people["sales"]["headers"], json={"content": "x"})
    assert response.status_code == 404


def test_employee_cannot_target_another_department(people):
    assert _post(people, "it_one", audience_departments=["Sales"]).status_code == 403


def test_anonymous_post_cannot_target_a_department(people):
    assert _post(people, "it_one", is_anonymous=True, audience_departments=["IT"]).status_code == 400


# ---------- Tệp đính kèm ----------

def test_attachment_is_encrypted_on_disk_and_downloads_intact(people):
    post_id = _post(people, "it_one").json()["id"]
    attachment_id = _upload(people, "it_one", post_id).json()["id"]
    with SessionLocal() as db:
        uid = db.get(Attachment, attachment_id).uid
    stored = attachment_service._path(uid).read_bytes()
    downloaded = client.get(f"/api/v1/attachments/{attachment_id}", headers=people["sales"]["headers"]).content
    assert b"noi dung bi mat" not in stored
    assert downloaded == PDF


def test_outsider_cannot_download_department_attachment(people):
    post_id = _post(people, "it_one", audience_departments=["IT"]).json()["id"]
    attachment_id = _upload(people, "it_one", post_id).json()["id"]
    response = client.get(f"/api/v1/attachments/{attachment_id}", headers=people["sales"]["headers"])
    assert response.status_code == 404


@pytest.mark.parametrize("filename,content", [("virus.exe", b"MZ"), ("gia.pdf", b"MZ khong phai pdf")])
def test_disallowed_or_mismatched_file_is_rejected(people, filename, content):
    post_id = _post(people, "it_one").json()["id"]
    assert _upload(people, "it_one", post_id, filename, content).status_code == 400


def test_oversized_file_is_rejected(people):
    post_id = _post(people, "it_one").json()["id"]
    too_big = b"%PDF" + b"0" * attachment_service.MAX_FILE_BYTES
    assert _upload(people, "it_one", post_id, "to.pdf", too_big).status_code == 413


def test_only_author_can_attach(people):
    post_id = _post(people, "it_one").json()["id"]
    assert _upload(people, "it_two", post_id).status_code == 403


def test_removed_member_loses_access_to_chat_file(people):
    group_id = _group(people)
    message = client.post(f"/api/v1/chat/conversations/{group_id}/files", headers=people["it_one"]["headers"],
                          files={"file": ("tai-lieu.pdf", PDF)}).json()
    url = f"/api/v1/attachments/{message['attachment']['id']}"
    before = client.get(url, headers=people["sales"]["headers"]).status_code
    client.delete(f"/api/v1/chat/conversations/{group_id}/members/{people['sales']['id']}", headers=people["it_one"]["headers"])
    after = client.get(url, headers=people["sales"]["headers"]).status_code
    assert (before, after) == (200, 404)


# ---------- Xác nhận đã đọc ----------

def test_acknowledgement_is_listed_for_director(people):
    post_id = _post(people, "director", requires_ack=True).json()["id"]
    client.post(f"/api/v1/posts/{post_id}/ack", headers=people["sales"]["headers"])
    status = client.get(f"/api/v1/posts/{post_id}/ack-status", headers=people["director"]["headers"]).json()
    assert status["acknowledged"] == ["sales (sales)"]
    assert len(status["pending"]) == 2


def test_employee_cannot_require_acknowledgement(people):
    assert _post(people, "it_one", requires_ack=True).status_code == 403


def test_employee_cannot_see_who_read_another_post(people):
    post_id = _post(people, "director", requires_ack=True).json()["id"]
    response = client.get(f"/api/v1/posts/{post_id}/ack-status", headers=people["sales"]["headers"])
    assert response.status_code == 403


# ---------- Nhóm ----------

def test_member_who_left_cannot_read_group(people):
    group_id = _group(people)
    client.delete(f"/api/v1/chat/conversations/{group_id}/members/me", headers=people["sales"]["headers"])
    assert _read_messages(people, "sales", group_id) == 404


def test_non_owner_cannot_remove_member(people):
    group_id = _group(people)
    response = client.delete(f"/api/v1/chat/conversations/{group_id}/members/{people['sales']['id']}",
                             headers=people["it_two"]["headers"])
    assert response.status_code == 403


def test_ownership_moves_when_owner_leaves(people):
    group_id = _group(people)
    client.delete(f"/api/v1/chat/conversations/{group_id}/members/me", headers=people["it_one"]["headers"])
    groups = client.get("/api/v1/chat/conversations", headers=people["it_two"]["headers"]).json()
    assert groups[0]["is_owner"] is True
