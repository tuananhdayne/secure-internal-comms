import pytest
from fastapi import FastAPI
from fastapi.testclient import TestClient

from app.db.session import engine, SessionLocal, Base
from app.models.identified import User, Post
from app.core.security import get_password_hash, create_access_token
from app.api.v1.posts import router as posts_router
from tests.credentials import EMPLOYEE_PW

app = FastAPI()
app.include_router(posts_router, prefix="/api/v1/posts")
client = TestClient(app)

employee_token = ""
admin_token = ""


def setup_module(module):
    global employee_token, admin_token
    Base.metadata.create_all(bind=engine)
    db = SessionLocal()

    emp = User(
        employee_code="NV_POST_TEST",
        password_hash=get_password_hash(EMPLOYEE_PW),
        full_name="Nhân viên Test",
        department="Kỹ thuật",
        role="EMPLOYEE"
    )
    admin = User(
        employee_code="AD_POST_TEST",
        password_hash=get_password_hash(EMPLOYEE_PW),
        full_name="Admin Post Test",
        department="IT",
        role="SYSTEM_ADMIN"
    )
    db.add(emp)
    db.add(admin)
    db.commit()
    db.refresh(emp)
    db.refresh(admin)

    employee_token = create_access_token(subject=str(emp.id), role=emp.role)
    admin_token = create_access_token(subject=str(admin.id), role=admin.role)
    db.close()


def teardown_module(module):
    Base.metadata.drop_all(bind=engine)


def test_employee_can_create_post():
    response = client.post(
        "/api/v1/posts",
        headers={"Authorization": f"Bearer {employee_token}"},
        json={"title": "Bai viet cua nhan vien", "content": "Noi dung"}
    )
    assert response.status_code == 201


def test_employee_cannot_pin_post():
    response = client.post(
        "/api/v1/posts",
        headers={"Authorization": f"Bearer {employee_token}"},
        json={"title": "Bai muon ghim", "content": "Noi dung", "is_pinned": True}
    )
    assert response.status_code == 403


def test_admin_can_create_post_and_list():
    # Admin đăng bài
    response = client.post(
        "/api/v1/posts",
        headers={"Authorization": f"Bearer {admin_token}"},
        json={"title": "Thông báo nội bộ quan trọng", "content": "Nội dung thông báo", "category": "ANNOUNCEMENT", "is_pinned": True}
    )
    assert response.status_code == 201
    post_data = response.json()
    post_id = post_data["id"]
    assert post_data["title"] == "Thông báo nội bộ quan trọng"
    assert post_data["is_pinned"] is True

    # Employee xem danh sách
    list_resp = client.get(
        "/api/v1/posts",
        headers={"Authorization": f"Bearer {employee_token}"}
    )
    assert list_resp.status_code == 200
    assert len(list_resp.json()) >= 1

    # Employee bình luận
    comment_resp = client.post(
        f"/api/v1/posts/{post_id}/comments",
        headers={"Authorization": f"Bearer {employee_token}"},
        json={"content": "Tôi đã đọc và ghi nhận thông báo."}
    )
    assert comment_resp.status_code == 201
    assert comment_resp.json()["content"] == "Tôi đã đọc và ghi nhận thông báo."

    # Xem chi tiết bài viết kèm bình luận
    detail_resp = client.get(
        f"/api/v1/posts/{post_id}",
        headers={"Authorization": f"Bearer {employee_token}"}
    )
    assert detail_resp.status_code == 200
    assert len(detail_resp.json()["comments"]) == 1


def _create_post(token: str) -> int:
    response = client.post(
        "/api/v1/posts",
        headers={"Authorization": f"Bearer {token}"},
        json={"title": "Bai de xoa", "content": "Noi dung"}
    )
    return response.json()["id"]


def _delete_post(post_id: int, token: str) -> int:
    return client.delete(f"/api/v1/posts/{post_id}", headers={"Authorization": f"Bearer {token}"}).status_code


def test_author_can_delete_own_post():
    assert _delete_post(_create_post(employee_token), employee_token) == 204


def test_admin_can_delete_post_of_another_user():
    assert _delete_post(_create_post(employee_token), admin_token) == 204


def test_employee_cannot_delete_post_of_another_user():
    assert _delete_post(_create_post(admin_token), employee_token) == 403


def _create_anonymous_post() -> dict:
    return client.post(
        "/api/v1/posts",
        headers={"Authorization": f"Bearer {employee_token}"},
        json={"title": "Bai an danh", "content": "Noi dung", "is_anonymous": True}
    ).json()


def _approve_unmask(post_id: int, role: str):
    with SessionLocal() as db:
        moderator = db.query(User).filter(User.employee_code == f"MOD_{role}").first()
        if not moderator:
            moderator = User(employee_code=f"MOD_{role}", password_hash="x", full_name=role, department="QA", role=role)
            db.add(moderator)
            db.commit()
            db.refresh(moderator)
        token = create_access_token(subject=str(moderator.id), role=role)
    return client.post(
        f"/api/v1/posts/moderation/{post_id}/approve-unmask",
        headers={"Authorization": f"Bearer {token}"},
        json={"reason": "Xac minh vi pham"}
    )


def _report(post_id: int) -> None:
    client.post(f"/api/v1/posts/{post_id}/report",
                headers={"Authorization": f"Bearer {employee_token}"}, json={"reason": "Tin that thiet"})


def test_anonymous_post_hides_author_and_stores_no_author_id():
    post = _create_anonymous_post()
    with SessionLocal() as db:
        stored_author_id = db.get(Post, post["id"]).author_id
    assert (post["author_name"], post["author_id"], stored_author_id) == ("Ẩn danh", None, None)


def test_anonymous_post_cannot_be_deleted_by_its_author():
    assert _delete_post(_create_anonymous_post()["id"], employee_token) == 403


def test_one_approval_does_not_reveal_post_author():
    post_id = _create_anonymous_post()["id"]
    _report(post_id)
    assert _approve_unmask(post_id, "BOARD_DIRECTOR").json()["revealed_author"] is None


def test_two_approvals_reveal_post_author():
    post_id = _create_anonymous_post()["id"]
    _report(post_id)
    _approve_unmask(post_id, "BOARD_DIRECTOR")
    revealed = _approve_unmask(post_id, "COMPLIANCE_OFFICER").json()["revealed_author"]
    assert revealed["employee_code"] == "NV_POST_TEST"
