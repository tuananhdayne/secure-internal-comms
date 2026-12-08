from datetime import datetime, timezone
from typing import List, Optional
from sqlalchemy import String, Text, Boolean, Integer, DateTime, Float, ForeignKey, LargeBinary, UniqueConstraint
from sqlalchemy.orm import Mapped, mapped_column, relationship

from app.db.session import Base


class User(Base):
    """Cụm 1: Quản lý người dùng và định danh nhân viên doanh nghiệp."""
    __tablename__ = "users"

    id: Mapped[int] = mapped_column(Integer, primary_key=True, index=True)
    employee_code: Mapped[str] = mapped_column(String(50), unique=True, index=True, nullable=False)
    password_hash: Mapped[str] = mapped_column(String(255), nullable=False)
    full_name: Mapped[str] = mapped_column(String(100), nullable=False)
    department: Mapped[str] = mapped_column(String(100), nullable=False)
    role: Mapped[str] = mapped_column(String(50), default="EMPLOYEE", nullable=False)
    is_active: Mapped[bool] = mapped_column(Boolean, default=True, nullable=False)
    must_change_password: Mapped[bool] = mapped_column(Boolean, default=False, server_default="0", nullable=False)
    # Hạn dùng của mật khẩu tạm (do Quản trị viên / người vận hành đặt). Hết hạn mà chưa đổi -> không đăng nhập được.
    temp_password_expires_at: Mapped[Optional[datetime]] = mapped_column(DateTime, nullable=True)
    # Tăng mỗi lần đổi mật khẩu: token cấp trước đó (mang "ver" cũ) mất hiệu lực ngay.
    token_version: Mapped[int] = mapped_column(Integer, default=0, server_default="0", nullable=False)
    created_at: Mapped[datetime] = mapped_column(DateTime, default=lambda: datetime.now(timezone.utc), nullable=False)

    # Relationships
    quotas: Mapped[List["BlindSignQuota"]] = relationship("BlindSignQuota", back_populates="user", cascade="all, delete-orphan")
    posts: Mapped[List["Post"]] = relationship("Post", back_populates="author")
    comments: Mapped[List["Comment"]] = relationship("Comment", back_populates="author", cascade="all, delete-orphan")


class BlindSignQuota(Base):
    """Cụm 1: Hạn mức xin chữ ký mù tuần của nhân viên.
    
    NGUYÊN TẮC AN TOÀN BẢO MẬT TUYỆT ĐỐI (UNLINKABILITY):
    Bảng này NGHIÊM CẤM có bất kỳ cột timestamp (created_at, updated_at, last_requested_at)
    nào để loại trừ hoàn toàn nguy cơ Correlation Attack so khớp thời gian với hồ sơ tố giác.
    """
    __tablename__ = "blind_sign_quotas"

    id: Mapped[int] = mapped_column(Integer, primary_key=True, index=True)
    user_id: Mapped[int] = mapped_column(Integer, ForeignKey("users.id", ondelete="CASCADE"), nullable=False, index=True)
    week_epoch: Mapped[int] = mapped_column(Integer, nullable=False, index=True)  # Định dạng YYYYWW, vd: 202644
    request_count: Mapped[int] = mapped_column(Integer, default=0, nullable=False)

    __table_args__ = (
        UniqueConstraint("user_id", "week_epoch", name="uq_user_week_quota"),
    )

    # Relationship
    user: Mapped["User"] = relationship("User", back_populates="quotas")


class Post(Base):
    """Cụm 1: Bài viết truyền thông nội bộ, thông báo doanh nghiệp."""
    __tablename__ = "posts"

    id: Mapped[int] = mapped_column(Integer, primary_key=True, index=True)
    author_id: Mapped[Optional[int]] = mapped_column(Integer, ForeignKey("users.id", ondelete="SET NULL"), nullable=True, index=True)
    title: Mapped[str] = mapped_column(String(255), nullable=False)
    content: Mapped[str] = mapped_column(Text, nullable=False)
    category: Mapped[str] = mapped_column(String(50), default="GENERAL", nullable=False, index=True)
    attachment_url: Mapped[Optional[str]] = mapped_column(String(500), nullable=True)
    is_pinned: Mapped[bool] = mapped_column(Boolean, default=False, nullable=False)
    created_at: Mapped[datetime] = mapped_column(DateTime, default=lambda: datetime.now(timezone.utc), nullable=False)

    # Relationships
    author: Mapped[Optional["User"]] = relationship("User", back_populates="posts")
    comments: Mapped[List["Comment"]] = relationship("Comment", back_populates="post", cascade="all, delete-orphan")
    anonymity: Mapped[Optional["AnonymousPost"]] = relationship("AnonymousPost", cascade="all, delete-orphan")
    reports: Mapped[List["PostReport"]] = relationship("PostReport", cascade="all, delete-orphan")

    audience: Mapped[List["PostAudience"]] = relationship("PostAudience", cascade="all, delete-orphan")
    ack_requirement: Mapped[Optional["PostAckRequirement"]] = relationship("PostAckRequirement", cascade="all, delete-orphan")
    acknowledgements: Mapped[List["PostAcknowledgement"]] = relationship("PostAcknowledgement", cascade="all, delete-orphan")

    @property
    def is_anonymous(self) -> bool:
        return self.anonymity is not None

    @property
    def audience_departments(self) -> List[str]:
        return sorted(a.department for a in self.audience)

    @property
    def requires_ack(self) -> bool:
        return self.ack_requirement is not None


def can_delete_post(post: "Post", user: "User") -> bool:
    """Chỉ Quản trị viên hệ thống hoặc chính người đăng được xóa bài."""
    return user.role == "SYSTEM_ADMIN" or post.author_id == user.id


class Comment(Base):
    """Cụm 1: Bình luận và trao đổi trên bản tin nội bộ."""
    __tablename__ = "comments"

    id: Mapped[int] = mapped_column(Integer, primary_key=True, index=True)
    post_id: Mapped[int] = mapped_column(Integer, ForeignKey("posts.id", ondelete="CASCADE"), nullable=False, index=True)
    author_id: Mapped[int] = mapped_column(Integer, ForeignKey("users.id", ondelete="CASCADE"), nullable=False, index=True)
    content: Mapped[str] = mapped_column(Text, nullable=False)
    created_at: Mapped[datetime] = mapped_column(DateTime, default=lambda: datetime.now(timezone.utc), nullable=False)

    # Relationships
    post: Mapped["Post"] = relationship("Post", back_populates="comments")
    author: Mapped["User"] = relationship("User", back_populates="comments")


class AuditLog(Base):
    """Cụm 1: Nhật ký thao tác của người có ĐẶC QUYỀN (Thanh tra, Quản trị, Ban Giám đốc, lệnh máy chủ).

    NGUYÊN TẮC: chỉ ghi hành động của người xử lý / vận hành để bảo đảm trách nhiệm giải trình.
    TUYỆT ĐỐI KHÔNG ghi hoạt động của nhân viên thường trên app (đăng nhập, xin chữ ký mù, đọc tin):
    mốc thời gian các hoạt động đó có thể đối chiếu với thời điểm hồ sơ xuất hiện để đoán người gửi.
    Không ghi IP.
    """
    __tablename__ = "audit_logs"

    id: Mapped[int] = mapped_column(Integer, primary_key=True, index=True)
    created_at: Mapped[datetime] = mapped_column(DateTime, default=lambda: datetime.now(timezone.utc), nullable=False, index=True)
    actor_id: Mapped[Optional[int]] = mapped_column(Integer, ForeignKey("users.id", ondelete="SET NULL"), nullable=True)
    actor_code: Mapped[str] = mapped_column(String(50), nullable=False)        # ảnh chụp mã NV (hoặc "server-cli")
    actor_role: Mapped[str] = mapped_column(String(50), nullable=False)
    action: Mapped[str] = mapped_column(String(50), nullable=False, index=True)  # vd: case.view, user.lock
    target: Mapped[str] = mapped_column(String(100), default="", nullable=False)  # vd: "case:12", "user:NV005"
    detail: Mapped[str] = mapped_column(String(255), default="", nullable=False)


class LoginAttempt(Base):
    """Cụm 1: Bộ đếm đăng nhập SAI theo tài khoản (chống dò mật khẩu), dùng chung cho mọi tiến trình.

    Chỉ lưu khi đăng nhập sai; đăng nhập đúng thì xóa dòng -> không tạo dấu vết thời điểm đăng nhập
    của nhân viên. Không lưu IP. Thời gian là epoch giây (UTC).
    """
    __tablename__ = "login_attempts"

    account_key: Mapped[str] = mapped_column(String(50), primary_key=True)  # mã NV đã chuẩn hóa (UPPER)
    fail_count: Mapped[int] = mapped_column(Integer, default=0, nullable=False)
    window_start: Mapped[float] = mapped_column(Float, default=0.0, nullable=False)
    locked_until: Mapped[float] = mapped_column(Float, default=0.0, nullable=False)


class AnonymousPost(Base):
    """Danh tính người đăng bài ẩn danh, mã hóa bằng khóa chia hai phần."""
    __tablename__ = "anonymous_posts"

    post_id: Mapped[int] = mapped_column(Integer, ForeignKey("posts.id", ondelete="CASCADE"), primary_key=True)
    post_uid: Mapped[str] = mapped_column(String(32), nullable=False, unique=True)
    board_share: Mapped[bytes] = mapped_column(LargeBinary, nullable=False)
    compliance_share: Mapped[bytes] = mapped_column(LargeBinary, nullable=False)
    nonce: Mapped[bytes] = mapped_column(LargeBinary, nullable=False)
    ciphertext: Mapped[bytes] = mapped_column(LargeBinary, nullable=False)


class PostReport(Base):
    __tablename__ = "post_reports"
    __table_args__ = (UniqueConstraint("post_id", "reporter_id", name="uq_post_report"),)

    id: Mapped[int] = mapped_column(Integer, primary_key=True)
    post_id: Mapped[int] = mapped_column(Integer, ForeignKey("posts.id", ondelete="CASCADE"), nullable=False, index=True)
    reporter_id: Mapped[int] = mapped_column(Integer, ForeignKey("users.id"), nullable=False)
    reason: Mapped[str] = mapped_column(Text, nullable=False)


class PostUnmaskApproval(Base):
    """Nhật ký kiểm toán; không khóa ngoại tới posts để còn lại sau khi bài bị xóa."""
    __tablename__ = "post_unmask_approvals"
    __table_args__ = (UniqueConstraint("post_uid", "approver_role", name="uq_post_unmask_role"),)

    id: Mapped[int] = mapped_column(Integer, primary_key=True)
    post_uid: Mapped[str] = mapped_column(String(32), nullable=False, index=True)
    approver_id: Mapped[int] = mapped_column(Integer, ForeignKey("users.id"), nullable=False)
    approver_role: Mapped[str] = mapped_column(String(50), nullable=False)
    reason: Mapped[str] = mapped_column(Text, nullable=False)
    created_at: Mapped[datetime] = mapped_column(DateTime, default=lambda: datetime.now(timezone.utc), nullable=False)


class PostAudience(Base):
    """Phòng ban được xem bài. Không có dòng nào = toàn công ty."""
    __tablename__ = "post_audiences"

    post_id: Mapped[int] = mapped_column(Integer, ForeignKey("posts.id", ondelete="CASCADE"), primary_key=True)
    department: Mapped[str] = mapped_column(String(100), primary_key=True)


class PostAckRequirement(Base):
    """Đánh dấu bài yêu cầu xác nhận đã đọc."""
    __tablename__ = "post_ack_requirements"

    post_id: Mapped[int] = mapped_column(Integer, ForeignKey("posts.id", ondelete="CASCADE"), primary_key=True)


class PostAcknowledgement(Base):
    """Ai đã xác nhận đọc. Chỉ lưu ngày để không tạo dấu vết thời điểm hoạt động."""
    __tablename__ = "post_acknowledgements"

    post_id: Mapped[int] = mapped_column(Integer, ForeignKey("posts.id", ondelete="CASCADE"), primary_key=True)
    user_id: Mapped[int] = mapped_column(Integer, ForeignKey("users.id", ondelete="CASCADE"), primary_key=True)
    day: Mapped[str] = mapped_column(String(10), nullable=False)
