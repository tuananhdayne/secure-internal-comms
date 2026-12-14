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

from typing import Any, Mapping, Type

from sqlalchemy import update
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
