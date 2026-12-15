"""Trừ lượt hạn mức một cách nguyên tử (an toàn khi nhiều yêu cầu đến cùng lúc).

Lỗi cũ (red team 12/2026): mã "đọc số lượt -> kiểm tra -> cộng 1 -> ghi" chạy song song thì nhiều
yêu cầu cùng đọc thấy số cũ và cùng qua kiểm tra (20 yêu cầu đồng thời được 15 chữ ký mù dù hạn
mức là 5); `with_for_update()` không có tác dụng trên SQLite. Thêm dòng hạn mức mới cũng va ràng
buộc UNIQUE -> HTTP 500.

Cách làm: một câu `INSERT ... ON CONFLICT DO NOTHING` (tạo dòng nếu chưa có) rồi một câu
`UPDATE ... SET n = n + 1 WHERE n < giới_hạn`. SQLite tuần tự hóa các lệnh ghi, nên điều kiện
`n < giới_hạn` được kiểm tra và cộng trong cùng một bước — không thể vượt hạn mức.
Hàm KHÔNG commit: lượt chỉ bị trừ khi thao tác của người gọi commit thành công.
"""
from __future__ import annotations

from datetime import datetime, timedelta, timezone
from typing import Any, Mapping, Type

from fastapi import HTTPException, status
from sqlalchemy import func, update
from sqlalchemy.dialects.sqlite import insert as sqlite_insert
from sqlalchemy.orm import Session


def consume_quota(db: Session, model: Type[Any], keys: Mapping[str, Any], counter: str, limit: int) -> bool:
    """Trừ 1 lượt của dòng `keys` trong bảng `model`. Trả về False nếu đã hết lượt."""
    db.execute(sqlite_insert(model).values(**keys, **{counter: 0}).on_conflict_do_nothing())
    column = getattr(model, counter)
    result = db.execute(
        update(model)
        .where(*(getattr(model, k) == v for k, v in keys.items()), column < limit)
        .values({counter: column + 1})
        .execution_options(synchronize_session=False)
    )
    return result.rowcount == 1


def used(db: Session, model: Type[Any], keys: Mapping[str, Any], counter: str) -> int:
    """Số lượt đã dùng (0 nếu chưa có dòng)."""
    return db.query(getattr(model, counter)).filter_by(**keys).scalar() or 0


# Giới hạn tần suất cho nội dung CÓ TÊN (nội dung ẩn danh đã có hạn mức theo ngày ở anonymity.py).
# Red team 12/2026: một tài khoản gửi 25 bình luận / 20 tin nhắn liên tục đều được nhận -> spam,
# làm phình CSDL và tràn thông báo. Đếm số mục người dùng tạo trong cửa sổ gần nhất.
RATE_WINDOW_SECONDS = 60
POSTS_PER_WINDOW = 5
COMMENTS_PER_WINDOW = 10
CHAT_MESSAGES_PER_WINDOW = 30


def ensure_rate_limit(db: Session, model: Type[Any], owner_column: str, user_id: int, limit: int, what: str) -> None:
    """Báo HTTP 429 nếu người dùng đã tạo >= `limit` mục trong RATE_WINDOW_SECONDS giây gần nhất."""
    since = datetime.now(timezone.utc).replace(tzinfo=None) - timedelta(seconds=RATE_WINDOW_SECONDS)
    count = (
        db.query(func.count())
        .select_from(model)
        .filter(getattr(model, owner_column) == user_id, model.created_at >= since)
        .scalar()
    )
    if count >= limit:
        raise HTTPException(
            status_code=status.HTTP_429_TOO_MANY_REQUESTS,
            detail=f"Bạn đang {what} quá nhanh. Vui lòng đợi một phút rồi thử lại.",
        )
