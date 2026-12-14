import pytest
from fastapi.testclient import TestClient
from sqlalchemy.orm import Session

from app.main import app
from app.db.session import SessionLocal, Base, engine
from app.models.identified import User, Post
from app.core.security import get_password_hash
from tests.credentials import ADMIN_PW, EMPLOYEE_PW, INITIAL_PW, OFFICER_PW, WRONG_PW, web_login_form


@pytest.fixture(scope="module")
def client():
    Base.metadata.create_all(bind=engine)
    db: Session = SessionLocal()
    
    # Tạo sẵn admin nếu chưa có
    admin = db.query(User).filter(User.employee_code == "AD001").first()
    if not admin:
        admin = User(
            employee_code="AD001",
            full_name="Quản Trị Viên",
            password_hash=get_password_hash(ADMIN_PW),
            role="SYSTEM_ADMIN",
            department="Khối Quản trị",
            is_active=True
        )
        db.add(admin)
    else:
        admin.password_hash = get_password_hash(ADMIN_PW)
        admin.is_active = True
    db.commit()
    
    # Tạo nhân viên thường
    emp = db.query(User).filter(User.employee_code == "EMP_WEB_01").first()
    if not emp:
        emp = User(
            employee_code="EMP_WEB_01",
            full_name="Nhân viên Web Test",
            password_hash=get_password_hash(EMPLOYEE_PW),
            role="EMPLOYEE",
            department="Ban Kế toán",
            is_active=True
        )
        db.add(emp)
        db.commit()

    # Tạo cán bộ thanh tra
    officer = db.query(User).filter(User.employee_code == "TT001").first()
    if not officer:
        officer = User(
            employee_code="TT001",
            full_name="Lê Thanh Tra",
            password_hash=get_password_hash(OFFICER_PW),
            role="COMPLIANCE_OFFICER",
            department="Ban Thanh tra & Tuân thủ",
            is_active=True
        )
        db.add(officer)
    else:
        officer.password_hash = get_password_hash(OFFICER_PW)
        officer.is_active = True
    db.commit()
    
    db.close()
    
    with TestClient(app) as test_client:
        yield test_client


def test_admin_login_page_renders(client: TestClient):
    response = client.get("/admin/login")
    assert response.status_code == 200
    assert "Đăng nhập cổng quản trị" in response.text
    # Bản bàn giao: không lộ tài khoản dùng thử / thuật ngữ kỹ thuật trên trang đăng nhập
    assert "admin123" not in response.text
    for term in ("ECIES", "RSA", "E2EE", "AES-GCM"):
        assert term not in response.text


def test_admin_login_and_dashboard_access(client: TestClient):
    # Đăng nhập sai
    bad_login = client.post(
        "/admin/login",
        data=web_login_form("AD001", WRONG_PW),
        follow_redirects=False
    )
    assert bad_login.status_code == 200  # Trả về form báo lỗi
    assert "không chính xác" in bad_login.text or "Lỗi" in bad_login.text

    # Đăng nhập đúng
    good_login = client.post(
        "/admin/login",
        data=web_login_form("AD001", ADMIN_PW),
        follow_redirects=False
    )
    assert good_login.status_code in [302, 303]
    assert good_login.headers["location"] == "/admin/dashboard"
    
    # Kiểm tra cookie
    cookie = good_login.cookies.get("admin_token")
    assert cookie is not None

    # Truy cập dashboard có cookie
    dash_resp = client.get("/admin/dashboard", cookies={"admin_token": cookie})
    assert dash_resp.status_code == 200
    assert "Quản Trị" in dash_resp.text or "Dashboard" in dash_resp.text


def test_admin_toggle_user_status(client: TestClient):
    # Lấy cookie admin
    login_resp = client.post(
        "/admin/login",
        data=web_login_form("AD001", ADMIN_PW)
    )
    admin_cookie = login_resp.cookies.get("admin_token")

    db: Session = SessionLocal()
    target_user = db.query(User).filter(User.employee_code == "EMP_WEB_01").first()
    assert target_user is not None
    original_status = target_user.is_active
    user_id = target_user.id
    db.close()

    # Toggle status
    toggle_resp = client.post(
        f"/admin/users/toggle/{user_id}",
        cookies={"admin_token": admin_cookie},
        follow_redirects=False
    )
    assert toggle_resp.status_code in [302, 303]

    db = SessionLocal()
    updated_user = db.query(User).filter(User.id == user_id).first()
    assert updated_user.is_active != original_status
    db.close()


def test_admin_create_post(client: TestClient):
    login_resp = client.post(
        "/admin/login",
        data=web_login_form("AD001", ADMIN_PW)
    )
    admin_cookie = login_resp.cookies.get("admin_token")

    # Tạo bài viết mới từ Web
    create_resp = client.post(
        "/admin/posts/create",
        data={
            "title": "Thông báo bảo trì hệ thống máy chủ nội bộ",
            "content": "Toàn bộ hệ thống sẽ bảo trì từ 22h00 đêm nay.",
            "is_pinned": "true"
        },
        cookies={"admin_token": admin_cookie},
        follow_redirects=False
    )
    assert create_resp.status_code in [302, 303]

    # Kiểm tra bài viết đã có trong DB
    db: Session = SessionLocal()
    new_post = db.query(Post).filter(Post.title == "Thông báo bảo trì hệ thống máy chủ nội bộ").first()
    assert new_post is not None
    assert new_post.is_pinned is True
    db.close()


def test_system_admin_forbidden_from_compliance_cases(client: TestClient):
    """Kiểm tra SYSTEM_ADMIN bị chặn nghiêm ngặt không được can thiệp vào các vụ việc thanh tra."""
    login_resp = client.post(
        "/admin/login",
        data=web_login_form("AD001", ADMIN_PW)
    )
    admin_cookie = login_resp.cookies.get("admin_token")

    # 1. Admin vào /admin/cases -> Bị chuyển hướng về dashboard
    resp = client.get("/admin/cases", cookies={"admin_token": admin_cookie}, follow_redirects=False)
    assert resp.status_code in [302, 303]
    assert resp.headers["location"] == "/admin/dashboard"

    # 2. Admin thử giải mã hồ sơ -> 403 Forbidden
    resp = client.get("/admin/cases/1/decrypt", cookies={"admin_token": admin_cookie})
    assert resp.status_code == 403
    assert "Truy cập bị từ chối" in resp.json()["error"]

    # 3. Admin thử cập nhật trạng thái hồ sơ -> 403 Forbidden
    resp = client.post(
        "/admin/cases/1/status",
        data={"new_status": "INVESTIGATING"},
        cookies={"admin_token": admin_cookie}
    )
    assert resp.status_code == 403
    assert "Truy cập bị từ chối" in resp.json()["error"]

    # 4. Admin thử gửi tin nhắn điều tra -> 403 Forbidden
    resp = client.post(
        "/admin/cases/1/reply",
        data={"message": "Admin can thiệp trái phép"},
        cookies={"admin_token": admin_cookie}
    )
    assert resp.status_code == 403
    assert "Truy cập bị từ chối" in resp.json()["error"]


def test_compliance_officer_web_portal_access_and_actions(client: TestClient):
    """Kiểm tra Cán bộ Thanh tra đăng nhập, bị chặn quản lý user, và thụ lý/phản hồi E2EE hồ sơ thành công."""
    from datetime import datetime, timezone
    from app.models.anonymous import WhistleCase
    from app.crypto.key_manager import key_manager
    from app.crypto.ecies import ecies_encrypt

    login_resp = client.post(
        "/admin/login",
        data=web_login_form("TT001", OFFICER_PW),
        follow_redirects=False
    )
    assert login_resp.status_code in [302, 303]
    assert login_resp.headers["location"] == "/admin/cases"
    officer_cookie = login_resp.cookies.get("admin_token")

    # 1. Officer bị chặn không được tạo hoặc khóa user của Admin
    forbidden_create = client.post(
        "/admin/users/create",
        data={
            "employee_code": "HACK01",
            "full_name": "Hacker",
            "department": "IT",
            "role": "SYSTEM_ADMIN",
            "password": INITIAL_PW
        },
        cookies={"admin_token": officer_cookie}
    )
    assert forbidden_create.status_code == 403

    # 2. Vào trang danh sách hồ sơ
    cases_resp = client.get("/admin/cases", cookies={"admin_token": officer_cookie})
    assert cases_resp.status_code == 200
    assert "Cổng Thanh Tra" in cases_resp.text or "cases" in cases_resp.text

    # 3. Tạo một hồ sơ mã hóa ECIES thật để kiểm thử giải mã và phản hồi E2EE
    db: Session = SessionLocal()
    enc_payload = ecies_encrypt(
        key_manager.ec_public_key_hex,
        "Tiêu đề mật|||Nội dung tố giác chi tiết".encode("utf-8")
    )
    test_case = WhistleCase(
        case_token="CASE-WEB-TEST-001",
        category="THAM_NHUNG",
        encrypted_title=enc_payload["ciphertext"][:32],
        encrypted_description=enc_payload["ciphertext"],
        payload_ephemeral_pub=enc_payload["ephemeral_public_key"],
        payload_iv=enc_payload["iv"],
        payload_auth_tag=enc_payload["auth_tag"],
        unblinded_signature="0xabc123",
        case_public_key=key_manager.ec_public_key_hex,
        status="PENDING",
        created_bucket=datetime.now(timezone.utc).replace(minute=0, second=0, microsecond=0)
    )
    db.add(test_case)
    db.commit()
    db.refresh(test_case)
    cid = test_case.id
    db.close()

    # 4. Officer cập nhật trạng thái và gửi phản hồi E2EE
    status_resp = client.post(
        f"/admin/cases/{cid}/status",
        data={"new_status": "INVESTIGATING"},
        cookies={"admin_token": officer_cookie},
        follow_redirects=False
    )
    assert status_resp.status_code in [302, 303]

    reply_resp = client.post(
        f"/admin/cases/{cid}/reply",
        data={"message": "Phản hồi điều tra bảo mật E2EE"},
        cookies={"admin_token": officer_cookie},
        follow_redirects=False
    )
    assert reply_resp.status_code in [302, 303]

    # 5. Officer giải mã lại hồ sơ & lịch sử tin nhắn trên Web
    dec_resp = client.get(f"/admin/cases/{cid}/decrypt", cookies={"admin_token": officer_cookie})
    assert dec_resp.status_code == 200
    dec_json = dec_resp.json()
    assert dec_json["title"] == "Tiêu đề mật"
    assert dec_json["description"] == "Nội dung tố giác chi tiết"
    assert dec_json["status"] == "INVESTIGATING"
    assert any(m["content"] == "Phản hồi điều tra bảo mật E2EE" for m in dec_json["messages"])

    # 6. Kiểm tra API nặc danh KHÔNG làm lộ bản rõ trong digital_signature
    anon_resp = client.get("/api/v1/anonymous/cases/CASE-WEB-TEST-001")
    assert anon_resp.status_code == 200
    anon_messages = anon_resp.json()["messages"]
    assert len(anon_messages) >= 1
    for m in anon_messages:
        assert "Phản hồi điều tra bảo mật E2EE" not in m["digital_signature"]
        assert not m["digital_signature"].startswith("ENC:")  # không lộ bản sao nội bộ
        bytes.fromhex(m["digital_signature"])                  # là chữ ký ECDSA thật (hex DER)


def test_case_code_matches_mobile_rule():
    """Mã rút gọn phải trùng với DisplayText.shortCaseCode trên app."""
    from app.api.admin_web import _case_code
    assert _case_code("CASE-1795012984047") == "#984047"
    assert _case_code("CASE-0123456789abcdef0123456789a9f3a2c") == "#9F3A2C"
    assert _case_code("") == "#"


def test_admin_can_comment_on_post_from_web(client: TestClient):
    login = client.post("/admin/login", data=web_login_form("AD001", ADMIN_PW), follow_redirects=False)
    cookie = {"admin_token": login.cookies.get("admin_token")}
    client.post("/admin/posts/create", data={"title": "Bai de binh luan", "content": "Noi dung"}, cookies=cookie)
    with SessionLocal() as db:
        post_id = db.query(Post).filter(Post.title == "Bai de binh luan").first().id

    client.post(f"/admin/posts/{post_id}/comments", data={"content": "Binh luan tu web"}, cookies=cookie)

    assert "Binh luan tu web" in client.get("/admin/posts", cookies=cookie).text


def test_comment_from_web_requires_login(client: TestClient):
    client.cookies.clear()

    response = client.post("/admin/posts/1/comments", data={"content": "an danh"}, follow_redirects=False)

    assert response.headers["location"] == "/admin/login"


def test_officer_cannot_delete_post_of_another_user_from_web(client: TestClient):
    admin_login = client.post("/admin/login", data=web_login_form("AD001", ADMIN_PW), follow_redirects=False)
    client.post("/admin/posts/create", data={"title": "Bai cua admin", "content": "Noi dung"},
                cookies={"admin_token": admin_login.cookies.get("admin_token")})
    with SessionLocal() as db:
        post_id = db.query(Post).filter(Post.title == "Bai cua admin").first().id
    client.cookies.clear()
    officer_login = client.post("/admin/login", data=web_login_form("TT001", OFFICER_PW), follow_redirects=False)

    response = client.post(f"/admin/posts/delete/{post_id}",
                           cookies={"admin_token": officer_login.cookies.get("admin_token")}, follow_redirects=False)

    assert response.status_code == 403


# ----- Thông báo kết quả thao tác (toast) -----

def _admin_cookie(client: TestClient) -> dict:
    login = client.post("/admin/login", data=web_login_form("AD001", ADMIN_PW), follow_redirects=False)
    return {"admin_token": login.cookies.get("admin_token")}


def test_create_post_redirects_with_success_notice(client: TestClient):
    cookie = _admin_cookie(client)
    resp = client.post("/admin/posts/create", data={"title": "Bai co thong bao", "content": "Noi dung"},
                       cookies=cookie, follow_redirects=False)
    assert resp.headers["location"] == "/admin/posts?ok=post_created"

    page = client.get(resp.headers["location"], cookies=cookie)
    assert 'id="toast"' in page.text
    assert "Đã đăng bài lên bảng tin." in page.text


def test_comment_notice_keeps_anchor_after_query(client: TestClient):
    cookie = _admin_cookie(client)
    client.post("/admin/posts/create", data={"title": "Bai neo binh luan", "content": "Noi dung"}, cookies=cookie)
    with SessionLocal() as db:
        post_id = db.query(Post).filter(Post.title == "Bai neo binh luan").first().id
    resp = client.post(f"/admin/posts/{post_id}/comments", data={"content": "ok"}, cookies=cookie, follow_redirects=False)
    assert resp.headers["location"] == f"/admin/posts?ok=comment_added#post-{post_id}"


def test_notice_from_url_is_never_reflected(client: TestClient):
    """Chỉ hiện thông báo theo mã cố định: link giả mạo ?ok=<chữ tùy ý> không hiện gì."""
    cookie = _admin_cookie(client)
    fake = "Hay goi so 0900000000 de xac minh tai khoan"
    page = client.get("/admin/posts", params={"ok": fake}, cookies=cookie)
    assert page.status_code == 200
    assert fake not in page.text
    assert 'id="toast"' not in page.text


def test_toggle_user_reports_lock_and_unlock(client: TestClient):
    cookie = _admin_cookie(client)
    with SessionLocal() as db:
        user = db.query(User).filter(User.employee_code == "EMP_WEB_01").first()
        user_id, was_active = user.id, user.is_active
    first = client.post(f"/admin/users/toggle/{user_id}", cookies=cookie, follow_redirects=False)
    second = client.post(f"/admin/users/toggle/{user_id}", cookies=cookie, follow_redirects=False)
    expected = ["user_locked", "user_unlocked"] if was_active else ["user_unlocked", "user_locked"]
    assert first.headers["location"] == f"/admin/users?ok={expected[0]}"
    assert second.headers["location"] == f"/admin/users?ok={expected[1]}"


def test_create_user_with_existing_code_reports_error(client: TestClient):
    """Trước đây trùng mã nhân viên thì im lặng quay lại danh sách, người tạo tưởng đã tạo xong."""
    cookie = _admin_cookie(client)
    resp = client.post("/admin/users/create", data={
        "employee_code": "EMP_WEB_01", "full_name": "Trung ma", "department": "Ban Kế toán",
        "role": "EMPLOYEE", "password": INITIAL_PW,
    }, cookies=cookie, follow_redirects=False)
    assert "ok=" not in resp.headers["location"]
    page = client.get(resp.headers["location"], cookies=cookie)
    assert "Mã nhân viên EMP_WEB_01 đã tồn tại." in page.text


def test_cases_page_includes_closable_evidence_lightbox(client: TestClient):
    """Xem ảnh bằng chứng trên trang Thanh tra phải mở trong lightbox có nút X và hỗ trợ Esc."""
    client.cookies.clear()
    login = client.post("/admin/login", data=web_login_form("TT001", OFFICER_PW), follow_redirects=False)
    cookie = {"admin_token": login.cookies.get("admin_token")}

    page = client.get("/admin/cases", cookies=cookie)
    assert page.status_code == 200
    assert 'id="evidenceLightbox"' in page.text
    assert 'id="lightboxClose"' in page.text
    assert 'closeEvidenceLightbox()' in page.text

    js = client.get("/static/js/cases.js")
    assert js.status_code == 200
    assert "openEvidenceLightbox" in js.text
    assert "closeEvidenceLightbox" in js.text
    assert 'target: \'_blank\'' not in js.text

    css = client.get("/static/css/cases.css")
    assert css.status_code == 200
    assert ".lightbox.open" in css.text
