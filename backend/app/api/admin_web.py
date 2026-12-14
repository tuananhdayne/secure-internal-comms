"""Web Admin (Jinja2 SSR) cho SYSTEM_ADMIN và COMPLIANCE_OFFICER.

Bản đồ route (prefix /admin):

    Phiên đăng nhập      GET  /login, POST /login, GET /logout, GET /
    Cụm 1 (Admin)        GET  /dashboard           (mọi vai trò web)
                         GET  /users               POST /users/create, /users/toggle/{id}
                         GET  /posts (mọi vai trò)  POST /posts/create, /posts/delete/{id}
    Cụm 2 (Thanh tra)    GET  /cases               GET  /cases/{id}/decrypt (JSON)
                         POST /cases/{id}/status   POST /cases/{id}/reply

Phân quyền: cookie `admin_token` (JWT, HttpOnly) -> `get_current_admin()`; mỗi route gọi
`_guard()` với tập vai trò được phép. System Admin KHÔNG có quyền giải mã hồ sơ (Cụm 2);
nghiệp vụ mật mã nằm ở `app.services.case_crypto`.
"""
from __future__ import annotations

import logging
import re
from datetime import datetime, timezone
from typing import Iterable, List, Optional, Tuple
from urllib.parse import quote
from zoneinfo import ZoneInfo, ZoneInfoNotFoundError

from fastapi import APIRouter, Depends, File, Form, HTTPException, Request, UploadFile, status
from fastapi.responses import HTMLResponse, JSONResponse, RedirectResponse, Response
from fastapi.templating import Jinja2Templates
from sqlalchemy.orm import Session, joinedload

from app.core.config import settings
from app.core.constants import CaseStatus, Role
from app.core.permissions import PRIVILEGED_ROLES, WEB_ASSIGNABLE_ROLES, Perm, has_permission
from app.core.security import create_access_token, decode_access_token, token_is_current, verify_password
from app.db.session import get_db
from app.models.anonymous import CaseEvidence, WhistleCase
from app.models.chat import Attachment
from app.models.identified import AuditLog, Comment, Post, User
from app.services.passwords import MIN_LENGTH as MIN_PASSWORD_LENGTH, TEMP_EXPIRED_MESSAGE, set_temporary_password, temporary_password_expired
from app.services.login_throttle import lockout_message, login_throttle
from app.services import attachments as attachment_service
from app.services import audience, departments as department_service, passwords
from app.services import posts as post_service
from app.services.audit import Action, record as audit
from app.services.evidence import evidence_response, is_placeholder, read_name
from app.services.case_crypto import build_officer_reply, decrypt_case_payload, officer_message_view

logger = logging.getLogger(__name__)
templates = Jinja2Templates(directory=str(settings.templates_dir))

try:
    _DISPLAY_TZ = ZoneInfo(settings.DISPLAY_TIMEZONE)
except ZoneInfoNotFoundError:
    _DISPLAY_TZ = timezone.utc


def _local_dt(value: Optional[datetime], fmt: str = "%d/%m/%Y %H:%M") -> str:
    """Đổi thời điểm UTC (naive hoặc aware) trong CSDL sang múi giờ hiển thị."""
    if value is None:
        return ""
    if value.tzinfo is None:
        value = value.replace(tzinfo=timezone.utc)
    return value.astimezone(_DISPLAY_TZ).strftime(fmt)


def _real_evidences(evidences: Iterable) -> list:
    """Bỏ tệp giữ chỗ do app tự đính kèm (không có giá trị với cán bộ)."""
    return [e for e in evidences if not is_placeholder(e.file_url, e.mime_type)]


def _case_code(token: Optional[str]) -> str:
    """Mã hồ sơ rút gọn, khớp với mã hiển thị trên ứng dụng: 6 ký tự chữ/số cuối, viết hoa."""
    alnum = re.sub(r"[^A-Za-z0-9]", "", token or "")
    return "#" + alnum[-6:].upper()


templates.env.filters["local_dt"] = _local_dt
templates.env.filters["real_evidences"] = _real_evidences
templates.env.filters["case_code"] = _case_code
templates.env.globals["can"] = has_permission  # template: {% if can(current_user.role, "post.manage") %}
templates.env.globals["Perm"] = Perm
templates.env.globals["show_demo_accounts"] = settings.SHOW_DEMO_ACCOUNTS
router = APIRouter(prefix="/admin", tags=["Web Admin Interface"])

COOKIE_NAME = "admin_token"
MAX_COMMENT_LENGTH = 2000
DENY_PREFIX = "Truy cập bị từ chối: "


# ============================================================================
# Phiên đăng nhập & phân quyền
# ============================================================================

def get_current_admin(request: Request, db: Session = Depends(get_db)) -> Optional[User]:
    """Người dùng web được phép thao tác (đã đổi mật khẩu khởi tạo), hoặc None."""
    user = _session_user(request, db)
    return None if user is None or user.must_change_password else user


def _session_user(request: Request, db: Session) -> Optional[User]:
    """Người dùng web hiện tại từ cookie JWT, hoặc None nếu chưa đăng nhập / token không hợp lệ.

    Vai trò luôn được kiểm lại theo CSDL (token có thể đã cũ nếu tài khoản bị đổi vai trò / khóa).
    """
    token = request.cookies.get(COOKIE_NAME)
    payload = decode_access_token(token) if token else None
    if not payload or not has_permission(payload.get("role", ""), Perm.WEB_PORTAL):
        return None
    try:
        user_id = int(payload.get("sub"))
    except (TypeError, ValueError):
        return None
    user = db.query(User).filter(User.id == user_id).first()
    if not user or not user.is_active or not has_permission(user.role, Perm.WEB_PORTAL):
        return None
    if not token_is_current(payload, user.token_version):
        return None  # đã đổi mật khẩu sau khi cấp cookie này
    return user


def _home_url(user: User) -> str:
    """Trang đầu tiên theo quyền của vai trò."""
    if has_permission(user.role, Perm.CASE_MANAGE):
        return "/admin/cases"
    if has_permission(user.role, Perm.USER_MANAGE):
        return "/admin/dashboard"
    return "/admin/stats"


def _redirect(url: str) -> RedirectResponse:
    return RedirectResponse(url=url, status_code=status.HTTP_303_SEE_OTHER)


# Thông báo kết quả thao tác (hiện dạng "toast" ở góc trang). URL chỉ mang MÃ (?ok=post_created),
# nội dung lấy từ bảng cố định này — không hiển thị chữ tùy ý từ URL, tránh link giả mạo kiểu
# "/admin/users?ok=Hãy gọi số ... để xác minh tài khoản".
NOTICES: dict[str, str] = {
    "user_created": "Đã tạo tài khoản. Nhân viên sẽ phải đổi mật khẩu ở lần đăng nhập đầu.",
    "user_department": "Đã đổi phòng ban.",
    "user_locked": "Đã khóa tài khoản.",
    "user_unlocked": "Đã mở khóa tài khoản.",
    "user_password_reset": "Đã đặt lại mật khẩu tạm. Nhân viên phải đổi mật khẩu ở lần đăng nhập kế tiếp.",
    "post_created": "Đã đăng bài lên bảng tin.",
    "post_deleted": "Đã xóa bài viết.",
    "comment_added": "Đã gửi bình luận.",
    "case_status": "Đã cập nhật trạng thái hồ sơ. Người gửi sẽ nhận được thông báo.",
    "case_reply": "Đã gửi phản hồi tới người tố giác.",
}


def _done(url: str, notice: str) -> RedirectResponse:
    """Chuyển trang kèm mã thông báo thành công (giữ nguyên query và #neo của url)."""
    assert notice in NOTICES, notice
    path, _, fragment = url.partition("#")
    path += ("&" if "?" in path else "?") + f"ok={notice}"
    return _redirect(path + (f"#{fragment}" if fragment else ""))


def _forbidden(reason: str) -> JSONResponse:
    return JSONResponse(status_code=status.HTTP_403_FORBIDDEN, content={"error": DENY_PREFIX + reason})


def _guard(
    request: Request,
    db: Session,
    perm: str = Perm.WEB_PORTAL,
    *,
    page: bool = False,
    deny_reason: Optional[str] = None,
) -> Tuple[Optional[User], Optional[Response]]:
    """Kiểm tra đăng nhập + quyền (theo app/core/permissions.py) cho một route web.

    Trả về (user, None) nếu được phép; ngược lại (None, response) để route `return` ngay:
    - chưa đăng nhập -> chuyển về /admin/login
    - thiếu quyền    -> trang GET (`page=True`): về trang đầu của vai trò; thao tác: JSON 403
    """
    user = _session_user(request, db)
    if not user:
        return None, _redirect("/admin/login")
    if user.must_change_password:
        return None, _redirect("/admin/password")
    if not has_permission(user.role, perm):
        if page:
            return None, _redirect(_home_url(user))
        return None, _forbidden(deny_reason or "Bạn không có quyền thực hiện thao tác này.")
    return user, None


def _render(request: Request, name: str, **context) -> HTMLResponse:
    context.setdefault("notice", NOTICES.get(request.query_params.get("ok", "")))
    return templates.TemplateResponse(request=request, name=name, context=context)


@router.get("", response_class=HTMLResponse)
@router.get("/", response_class=HTMLResponse)
def admin_root(request: Request, db: Session = Depends(get_db)):
    user = get_current_admin(request, db)
    return _redirect(_home_url(user) if user else "/admin/login")


@router.get("/login", response_class=HTMLResponse)
def login_page(request: Request, db: Session = Depends(get_db)):
    user = get_current_admin(request, db)
    if user:
        return _redirect(_home_url(user))
    return _render(request, "login.html", current_user=None, error=None)


@router.post("/login")
def login_submit(
    request: Request,
    employee_code: str = Form(...),
    password: str = Form(...),
    db: Session = Depends(get_db),
):
    """Xác thực Quản trị viên / Thanh tra và đặt cookie JWT."""
    code = employee_code.strip()
    retry_after = login_throttle.retry_after(code)
    if retry_after:
        response = _render(request, "login.html", current_user=None, error=lockout_message(retry_after))
        response.status_code = status.HTTP_429_TOO_MANY_REQUESTS
        response.headers["Retry-After"] = str(retry_after)
        return response

    user = db.query(User).filter(User.employee_code == code).first()
    if not user or not verify_password(password, user.password_hash) or not has_permission(user.role, Perm.WEB_PORTAL):
        login_throttle.record_failure(code)
        return _render(request, "login.html", current_user=None,
                       error="Mã nhân viên hoặc mật khẩu không chính xác hoặc không có quyền truy cập.")
    if not user.is_active:
        return _render(request, "login.html", current_user=None, error="Tài khoản này đã bị vô hiệu hóa.")
    login_throttle.record_success(code)
    if temporary_password_expired(user):
        return _render(request, "login.html", current_user=None, error=TEMP_EXPIRED_MESSAGE)
    audit(db, user, Action.WEB_LOGIN)

    response = _redirect("/admin/password" if user.must_change_password else _home_url(user))
    _set_session_cookie(response, request, user)
    return response


def _set_session_cookie(response, request: Request, user: User) -> None:
    response.set_cookie(
        key=COOKIE_NAME,
        value=create_access_token(subject=str(user.id), role=user.role, version=user.token_version),
        httponly=True,
        secure=request.url.scheme == "https",  # chỉ gửi qua TLS khi chạy run_https.py
        max_age=settings.ACCESS_TOKEN_EXPIRE_MINUTES * 60,  # khớp thời hạn JWT
        samesite="lax",
    )


@router.get("/password", response_class=HTMLResponse)
def password_page(request: Request, db: Session = Depends(get_db)):
    user = _session_user(request, db)
    if not user:
        return _redirect("/admin/login")
    return _render(request, "password.html", current_user=user, error=None, done=False)


@router.post("/password", response_class=HTMLResponse)
def password_submit(
    request: Request,
    current_password: str = Form(...),
    new_password: str = Form(...),
    confirm_password: str = Form(...),
    db: Session = Depends(get_db),
):
    user = _session_user(request, db)
    if not user:
        return _redirect("/admin/login")
    error = None
    if new_password != confirm_password:
        error = "Hai lần nhập mật khẩu mới không khớp."
    else:
        try:
            passwords.change_password(db, user, current_password, new_password)
        except HTTPException as rejected:
            error = rejected.detail
    response = _render(request, "password.html", current_user=user, error=error, done=error is None)
    if error is None:
        _set_session_cookie(response, request, user)  # cookie cũ đã mất hiệu lực sau khi đổi mật khẩu
    return response


@router.get("/logout")
def logout():
    response = _redirect("/admin/login")
    response.delete_cookie(key=COOKIE_NAME)
    return response


# ============================================================================
# Cụm 1: Tổng quan, Nhân sự, Truyền thông (SYSTEM_ADMIN)
# ============================================================================

@router.get("/dashboard", response_class=HTMLResponse)
def dashboard(request: Request, db: Session = Depends(get_db)):
    user, denied = _guard(request, db, Perm.USER_MANAGE, page=True)
    if denied:
        return denied
    # Quản trị không có quyền thống kê tố giác (tách bạch nhiệm vụ) -> không hiển thị số hồ sơ.
    stats = {
        "total_users": db.query(User).count(),
        "officer_users": db.query(User).filter(User.role == Role.COMPLIANCE_OFFICER).count(),
        "locked_users": db.query(User).filter(User.is_active.is_(False)).count(),
        "total_posts": db.query(Post).count(),
        "total_comments": db.query(Comment).count(),
    }
    latest_posts = db.query(Post).order_by(Post.created_at.desc()).limit(5).all()
    return _render(request, "dashboard.html", current_user=user, stats=stats, latest_posts=latest_posts)


@router.get("/users", response_class=HTMLResponse)
def users_list(request: Request, db: Session = Depends(get_db)):
    user, denied = _guard(request, db, Perm.USER_MANAGE, page=True)
    if denied:
        return denied
    users = db.query(User).order_by(User.id.asc()).all()
    return _render(request, "users.html", current_user=user, users=users,
                   privileged_roles=PRIVILEGED_ROLES, departments=department_service.all_departments(db),
                   error=request.query_params.get("error"))


@router.post("/users/create")
def create_user(
    request: Request,
    employee_code: str = Form(...),
    full_name: str = Form(...),
    department: str = Form(""),
    new_department: str = Form(""),
    role: str = Form(...),
    password: str = Form(...),
    db: Session = Depends(get_db),
):
    actor, denied = _guard(request, db, Perm.USER_MANAGE,
                       deny_reason="Chỉ Quản trị viên hệ thống mới được tạo tài khoản.")
    if denied:
        return denied

    role_clean = role.strip().upper()
    if role_clean not in Role.ALL:
        return JSONResponse(status_code=status.HTTP_400_BAD_REQUEST, content={"error": f"Vai trò không hợp lệ: {role}"})
    if role_clean not in WEB_ASSIGNABLE_ROLES:
        # Vai trò Thanh tra / Quản trị chỉ cấp qua scripts/manage_roles.py trên máy chủ.
        return _forbidden("Vai trò này không thể cấp qua cổng web.")

    department_name = department_service.resolve(db, department, new_department)
    if not department_name:
        return _redirect(f"/admin/users?error={quote('Hãy chọn hoặc nhập tên phòng ban.')}")

    code = employee_code.strip()
    if db.query(User).filter(User.employee_code == code).first():
        return _redirect(f"/admin/users?error={quote(f'Mã nhân viên {code} đã tồn tại.')}")
    new_user = User(employee_code=code, full_name=full_name.strip(), department=department_name,
                    role=role_clean, password_hash="", is_active=True)
    # Quản trị viên biết mật khẩu này -> mật khẩu tạm: bắt đổi ở lần đăng nhập đầu, hết hạn sau 72 giờ.
    set_temporary_password(new_user, password, revoke_sessions=False)
    db.add(new_user)
    db.commit()
    audit(db, actor, Action.USER_CREATE, f"user:{code}", f"vai trò {role_clean}")
    return _done("/admin/users", "user_created")


@router.post("/users/{user_id}/department")
def change_user_department(
    user_id: int,
    request: Request,
    department: str = Form(""),
    new_department: str = Form(""),
    db: Session = Depends(get_db),
):
    actor, denied = _guard(request, db, Perm.USER_MANAGE,
                       deny_reason="Chỉ Quản trị viên hệ thống mới được đổi phòng ban.")
    if denied:
        return denied
    target = db.query(User).filter(User.id == user_id).first()
    if not target:
        return _redirect("/admin/users")
    if target.role not in WEB_ASSIGNABLE_ROLES:
        return _forbidden("Tài khoản này chỉ được quản lý trên máy chủ.")
    name = department_service.resolve(db, department, new_department)
    if not name:
        return _redirect(f"/admin/users?error={quote('Hãy chọn hoặc nhập tên phòng ban.')}")
    department_service.change_department(db, actor, target, name)
    return _done("/admin/users", "user_department")


@router.post("/users/{user_id}/reset-password")
def reset_user_password(user_id: int, request: Request, password: str = Form(...), db: Session = Depends(get_db)):
    """Quản trị viên đặt lại mật khẩu cho Nhân viên / Ban Giám đốc quên mật khẩu.

    Trước đây chỉ làm được bằng lệnh trên máy chủ, dù app và web đều hướng dẫn "liên hệ Quản trị viên".
    Quản trị viên biết mật khẩu này nên nó là mật khẩu TẠM: bắt đổi lần đầu, hết hạn 72 giờ, thu hồi
    mọi phiên cũ. Tài khoản Thanh tra / Quản trị vẫn chỉ đặt lại trên máy chủ.
    """
    actor, denied = _guard(request, db, Perm.USER_MANAGE,
                           deny_reason="Chỉ Quản trị viên hệ thống mới được đặt lại mật khẩu.")
    if denied:
        return denied
    target = db.query(User).filter(User.id == user_id).first()
    if not target:
        return _redirect("/admin/users")
    if target.role not in WEB_ASSIGNABLE_ROLES:
        return _forbidden("Tài khoản này chỉ được quản lý trên máy chủ.")
    if len(password) < MIN_PASSWORD_LENGTH:
        return _redirect(f"/admin/users?error={quote(f'Mật khẩu tạm phải có ít nhất {MIN_PASSWORD_LENGTH} ký tự.')}")
    set_temporary_password(target, password)
    db.commit()
    audit(db, actor, Action.PASSWORD_RESET, f"user:{target.employee_code}", "qua cổng web")
    return _done("/admin/users", "user_password_reset")


@router.post("/users/toggle/{user_id}")
def toggle_user(user_id: int, request: Request, db: Session = Depends(get_db)):
    """Khóa / mở khóa tài khoản Nhân viên & Ban Giám đốc.

    Tài khoản Thanh tra / Quản trị chỉ quản lý qua scripts/manage_roles.py (tránh việc Quản trị
    vô hiệu hóa toàn bộ Ban Thanh tra từ web).
    """
    actor, denied = _guard(request, db, Perm.USER_MANAGE,
                       deny_reason="Chỉ Quản trị viên hệ thống mới được khóa/mở khóa tài khoản.")
    if denied:
        return denied
    target = db.query(User).filter(User.id == user_id).first()
    if target and target.role not in WEB_ASSIGNABLE_ROLES:
        return _forbidden("Tài khoản này chỉ được quản lý trên máy chủ.")
    if target:
        target.is_active = not target.is_active
        db.commit()
        audit(db, actor, Action.USER_UNLOCK if target.is_active else Action.USER_LOCK, f"user:{target.employee_code}")
        return _done("/admin/users", "user_unlocked" if target.is_active else "user_locked")
    return _redirect("/admin/users")


@router.get("/posts", response_class=HTMLResponse)
def posts_list(request: Request, db: Session = Depends(get_db)):
    user, denied = _guard(request, db, Perm.POST_MANAGE, page=True)
    if denied:
        return denied
    posts = db.query(Post).order_by(Post.created_at.desc()).all()
    files = {p.id: attachment_service.for_post(db, p.id) for p in posts}
    ack = {p.id: post_service.ack_status(db, user, p.id) for p in posts if p.requires_ack}
    return _render(request, "posts.html", current_user=user, posts=posts, files=files, ack=ack,
                   departments=audience.list_departments(db), error=request.query_params.get("error"))


@router.post("/posts/create")
def create_post(
    request: Request,
    title: str = Form(...),
    content: str = Form(...),
    is_pinned: Optional[str] = Form(None),
    is_anonymous: Optional[str] = Form(None),
    requires_ack: Optional[str] = Form(None),
    departments: List[str] = Form([]),
    files: List[UploadFile] = File([]),
    db: Session = Depends(get_db),
):
    user, denied = _guard(request, db, Perm.POST_MANAGE, deny_reason="Chỉ Quản trị viên hệ thống mới được đăng bài.")
    if denied:
        return denied
    anonymous = is_anonymous == "true"
    uploads = [(f.filename, f.file.read(attachment_service.MAX_FILE_BYTES + 1)) for f in files if f.filename]
    try:
        # Kiểm tra mọi tệp trước khi đăng để không tạo bài thiếu tệp.
        if anonymous and uploads:
            raise HTTPException(status.HTTP_400_BAD_REQUEST, "Bài ẩn danh không đính kèm tệp.")
        if len(uploads) > attachment_service.MAX_FILES_PER_POST:
            raise HTTPException(status.HTTP_400_BAD_REQUEST, "Quá số tệp cho phép.")
        for filename, data in uploads:
            attachment_service.validate_upload(filename, data)
        chosen = [] if anonymous else audience.validate_audience(db, user, departments)
    except HTTPException as rejected:
        return _redirect(f"/admin/posts?error={quote(rejected.detail)}")

    post = Post(title=title.strip(), content=content.strip(), author_id=user.id,
                is_pinned=(is_pinned == "true" and not anonymous))
    post_service.apply_audience_and_ack(post, chosen, requires_ack == "true" and not anonymous)
    post_service.save_post(db, post, user, anonymous)
    for filename, data in uploads:
        post_service.add_attachment(db, user, post.id, filename, data)
    # Bài ẩn danh không ghi nhật ký người đăng (nhật ký sẽ làm lộ danh tính).
    if not anonymous:
        audit(db, user, Action.POST_CREATE, f"post:{post.id}", post.title[:120])
    return _done("/admin/posts", "post_created")


@router.get("/attachments/{attachment_id}")
def download_attachment_web(attachment_id: int, request: Request, db: Session = Depends(get_db)):
    user, denied = _guard(request, db, Perm.POST_MANAGE, deny_reason="Bạn không có quyền tải tệp này.")
    if denied:
        return denied
    attachment = db.query(Attachment).filter(Attachment.id == attachment_id).first()
    # Web chỉ phục vụ tệp của bài viết, không phục vụ tệp trong trò chuyện.
    if not attachment or not attachment.post_id:
        return JSONResponse(status_code=status.HTTP_404_NOT_FOUND, content={"error": "Không tìm thấy tệp"})
    return attachment_service.download(db, user, attachment_id)


@router.post("/posts/{post_id}/comments")
def create_comment_web(
    post_id: int,
    request: Request,
    content: str = Form(..., max_length=MAX_COMMENT_LENGTH),
    db: Session = Depends(get_db),
):
    user, denied = _guard(request, db, Perm.POST_MANAGE, deny_reason="Chỉ Quản trị viên hệ thống mới được bình luận.")
    if denied:
        return denied
    text = content.strip()
    if text and post_service.find_post(db, post_id):
        post_service.save_comment(db, post_id, user, text)
        return _done(f"/admin/posts#post-{post_id}", "comment_added")
    return _redirect(f"/admin/posts#post-{post_id}")


@router.post("/posts/delete/{post_id}")
def delete_post(post_id: int, request: Request, db: Session = Depends(get_db)):
    actor, denied = _guard(request, db, Perm.POST_MANAGE, deny_reason="Chỉ Quản trị viên hệ thống mới được xóa bài.")
    if denied:
        return denied
    target = db.query(Post).filter(Post.id == post_id).first()
    if target:
        title = target.title
        file_uids = attachment_service.uids_of_post(db, post_id)
        db.delete(target)
        db.commit()
        attachment_service.delete_files(file_uids)
        audit(db, actor, Action.POST_DELETE, f"post:{post_id}", title[:120])
        return _done("/admin/posts", "post_deleted")
    return _redirect("/admin/posts")


# ============================================================================
# Thống kê tố giác (Ban Giám đốc, Thanh tra) — CHỈ số lượng, không có nội dung
# ============================================================================

@router.get("/stats", response_class=HTMLResponse)
def case_stats(request: Request, db: Session = Depends(get_db)):
    user, denied = _guard(request, db, Perm.CASE_STATS, page=True)
    if denied:
        return denied
    from sqlalchemy import func

    def _norm(st: str) -> str:
        return CaseStatus.INVESTIGATING if st == CaseStatus.UNDER_INVESTIGATION else st

    by_status: dict = {}
    for st, n in db.query(WhistleCase.status, func.count()).group_by(WhistleCase.status).all():
        by_status[_norm(st)] = by_status.get(_norm(st), 0) + n
    by_category = (
        db.query(WhistleCase.category, func.count())
        .group_by(WhistleCase.category)
        .order_by(func.count().desc())
        .all()
    )
    by_month: dict = {}
    for (bucket,) in db.query(WhistleCase.created_bucket).all():
        key = _local_dt(bucket, "%m/%Y")
        by_month[key] = by_month.get(key, 0) + 1
    return _render(
        request, "stats.html", current_user=user,
        total=sum(by_status.values()), by_status=by_status,
        by_category=by_category, by_month=sorted(by_month.items(), key=lambda kv: kv[0][3:] + kv[0][:2]),
    )


@router.get("/audit", response_class=HTMLResponse)
def audit_page(request: Request, action: str = "", actor: str = "", db: Session = Depends(get_db)):
    """Nhật ký thao tác của người có đặc quyền — dành cho Ban Giám đốc giám sát."""
    user, denied = _guard(request, db, Perm.AUDIT_VIEW, page=True)
    if denied:
        return denied
    q = db.query(AuditLog)
    if action:
        q = q.filter(AuditLog.action == action)
    if actor.strip():
        q = q.filter(AuditLog.actor_code == actor.strip().upper())
    rows = q.order_by(AuditLog.id.desc()).limit(300).all()
    return _render(request, "audit.html", current_user=user, rows=rows, labels=Action.LABELS,
                   f_action=action, f_actor=actor.strip())


# ============================================================================
# Cụm 2: Cổng Thanh tra (COMPLIANCE_OFFICER)
# ============================================================================

def _case_url(case_id: int) -> str:
    """Quay lại trang hồ sơ và tự mở lại modal của vụ việc."""
    return f"/admin/cases?active_case_id={case_id}"


@router.get("/cases", response_class=HTMLResponse)
def cases_page(request: Request, db: Session = Depends(get_db)):
    user, denied = _guard(request, db, Perm.CASE_MANAGE, page=True)
    if denied:
        return denied
    cases = (
        db.query(WhistleCase)
        .options(joinedload(WhistleCase.evidences), joinedload(WhistleCase.messages))
        .order_by(WhistleCase.id.desc())
        .all()
    )
    return _render(request, "cases.html", current_user=user, cases=cases)


@router.get("/cases/{case_id}/decrypt", response_class=JSONResponse)
def decrypt_case_json(case_id: int, request: Request, db: Session = Depends(get_db)):
    """JSON cho modal thụ lý: bản rõ hồ sơ, bằng chứng và tin nhắn đã giải mã."""
    user = get_current_admin(request, db)
    if not user:
        return JSONResponse(status_code=status.HTTP_401_UNAUTHORIZED, content={"error": "Chưa xác thực"})
    if not has_permission(user.role, Perm.CASE_MANAGE):
        return _forbidden("Chỉ Ban Thanh Tra mới có thẩm quyền giải mã hồ sơ.")

    case = (
        db.query(WhistleCase)
        .options(joinedload(WhistleCase.evidences), joinedload(WhistleCase.messages))
        .filter(WhistleCase.id == case_id)
        .first()
    )
    if not case:
        return JSONResponse(status_code=status.HTTP_404_NOT_FOUND, content={"error": "Không tìm thấy hồ sơ"})

    plain = decrypt_case_payload(case)
    audit(db, user, Action.CASE_VIEW, f"case:{case.id}")
    return JSONResponse(content={
        "id": case.id,
        "case_token": case.case_token,
        "category": case.category,
        "status": case.status,
        "title": plain.title,
        "description": plain.description,
        "decrypted": plain.ok,
        "created_bucket": case.created_bucket.strftime("%Y-%m-%d %H:00:00 (UTC)"),
        "evidences": [
            {"id": e.id, "url": f"/admin/evidence/{e.id}", "name": read_name(e.file_url), "mime_type": e.mime_type}
            for e in case.evidences if not is_placeholder(e.file_url, e.mime_type)
        ],
        "messages": [officer_message_view(m) for m in case.messages],
    })


@router.get("/evidence/{evidence_id}")
def download_evidence_web(evidence_id: int, request: Request, download: int = 0, db: Session = Depends(get_db)):
    """Tải / xem tệp bằng chứng (đã giải mã) — chỉ Cán bộ Thanh tra."""
    user = get_current_admin(request, db)
    if not user:
        return JSONResponse(status_code=status.HTTP_401_UNAUTHORIZED, content={"error": "Chưa xác thực"})
    if not has_permission(user.role, Perm.CASE_MANAGE):
        return _forbidden("Chỉ Ban Thanh Tra mới được xem bằng chứng.")
    ev = db.query(CaseEvidence).filter(CaseEvidence.id == evidence_id).first()
    if not ev:
        return JSONResponse(status_code=status.HTTP_404_NOT_FOUND, content={"error": "Không tìm thấy tệp"})
    try:
        resp = evidence_response(ev.file_url, ev.mime_type, download=bool(download))
        audit(db, user, Action.EVIDENCE_DOWNLOAD, f"case:{ev.case_id}", f"tệp #{ev.id}")
        return resp
    except (FileNotFoundError, ValueError):
        logger.warning("Không đọc được tệp bằng chứng id=%s", evidence_id)
        return JSONResponse(status_code=status.HTTP_404_NOT_FOUND, content={"error": "Tệp không khả dụng"})


@router.post("/cases/{case_id}/status")
def update_case_status_web(
    case_id: int,
    request: Request,
    new_status: str = Form(...),
    db: Session = Depends(get_db),
):
    actor, denied = _guard(request, db, Perm.CASE_MANAGE,
                       deny_reason="Chỉ Ban Thanh Tra mới có thẩm quyền cập nhật trạng thái hồ sơ.")
    if denied:
        return denied
    status_clean = new_status.strip().upper()
    if status_clean not in CaseStatus.ALL:
        return JSONResponse(status_code=status.HTTP_400_BAD_REQUEST,
                            content={"error": f"Trạng thái không hợp lệ: {new_status}"})
    case = db.query(WhistleCase).filter(WhistleCase.id == case_id).first()
    if case:
        old = case.status
        case.status = status_clean
        db.commit()
        audit(db, actor, Action.CASE_STATUS, f"case:{case_id}", f"{old} → {status_clean}")
        return _done(_case_url(case_id), "case_status")
    return _redirect(_case_url(case_id))


@router.post("/cases/{case_id}/reply")
def reply_case_web(
    case_id: int,
    request: Request,
    message: str = Form(...),
    db: Session = Depends(get_db),
):
    """Thanh tra gửi phản hồi: server mã hóa ECIES tới khóa công khai của hồ sơ."""
    actor, denied = _guard(request, db, Perm.CASE_MANAGE,
                       deny_reason="Chỉ Ban Thanh Tra mới có thẩm quyền gửi tin nhắn điều tra.")
    if denied:
        return denied
    text = message.strip()
    if not text:
        return _redirect(_case_url(case_id))
    case = db.query(WhistleCase).filter(WhistleCase.id == case_id).first()
    if not case:
        return JSONResponse(status_code=status.HTTP_404_NOT_FOUND, content={"error": "Hồ sơ không tồn tại"})
    try:
        db.add(build_officer_reply(case, text))
        db.commit()
        audit(db, actor, Action.CASE_REPLY, f"case:{case_id}")  # không ghi nội dung tin nhắn
    except Exception:
        db.rollback()
        logger.exception("Lỗi mã hóa / ghi phản hồi cho hồ sơ id=%s", case_id)
        return JSONResponse(status_code=status.HTTP_500_INTERNAL_SERVER_ERROR,
                            content={"error": "Không thể gửi tin nhắn phản hồi do lỗi mã hóa hoặc cơ sở dữ liệu."})
    return _done(_case_url(case_id), "case_reply")
