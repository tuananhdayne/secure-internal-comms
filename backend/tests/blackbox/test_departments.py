"""Danh mục phòng ban và đổi phòng ban trên cổng web."""

import pytest
from fastapi.testclient import TestClient

from app.core.security import create_access_token
from app.db import seed
from app.db.session import Base, SessionLocal, engine
from app.main import app
from app.models.identified import AuditLog, Post, PostAudience, User
from tests.credentials import INITIAL_PW

SALES = "Phòng Kinh doanh"


@pytest.fixture
def web():
    Base.metadata.create_all(bind=engine)
    with SessionLocal() as db:
        seed.seed_database(db)
        db.query(User).filter(User.employee_code.in_(["PB001"])).delete()
        db.commit()
        admin = db.query(User).filter(User.employee_code == "AD001").one()
        token = create_access_token(subject=str(admin.id), role=admin.role)
    client = TestClient(app)
    client.cookies.set("admin_token", token)
    yield client


def _create(web, department="", new_department=""):
    web.post("/admin/users/create", follow_redirects=False, data={
        "employee_code": "PB001", "full_name": "Nhan Vien", "department": department,
        "new_department": new_department, "role": "EMPLOYEE", "password": INITIAL_PW,
    })
    with SessionLocal() as db:
        return db.query(User).filter(User.employee_code == "PB001").first()


def _change(web, user_id, department="", new_department=""):
    return web.post(f"/admin/users/{user_id}/department", follow_redirects=False,
                    data={"department": department, "new_department": new_department})


def test_new_department_name_matching_existing_one_is_reused(web):
    user = _create(web, new_department="  ban   giám đốc ")
    assert user.department == "Ban Giám Đốc"


def test_user_without_department_is_not_created(web):
    assert _create(web) is None


def test_department_change_is_audited(web):
    user = _create(web, new_department=SALES)
    _change(web, user.id, department="Ban Giám Đốc")
    with SessionLocal() as db:
        entry = db.query(AuditLog).filter(AuditLog.action == "user.department").order_by(AuditLog.id.desc()).first()
    assert (entry.actor_code, entry.target, entry.detail) == ("AD001", "user:PB001", f"{SALES} → Ban Giám Đốc")


def test_department_change_takes_effect_on_post_visibility(web):
    user = _create(web, new_department=SALES)
    with SessionLocal() as db:
        db.query(User).filter(User.id == user.id).update({"must_change_password": False})
        post = Post(title="Chi cho ban giam doc", content="x", audience=[PostAudience(department="Ban Giám Đốc")])
        db.add(post)
        db.commit()
        post_id = post.id
    headers = {"Authorization": f"Bearer {create_access_token(str(user.id), 'EMPLOYEE')}"}
    before = web.get(f"/api/v1/posts/{post_id}", headers=headers).status_code
    _change(web, user.id, department="Ban Giám Đốc")
    after = web.get(f"/api/v1/posts/{post_id}", headers=headers).status_code
    assert (before, after) == (404, 200)


def test_privileged_account_department_cannot_be_changed_from_web(web):
    with SessionLocal() as db:
        officer_id = db.query(User).filter(User.employee_code == "TT001").one().id
    assert _change(web, officer_id, new_department=SALES).status_code == 403
