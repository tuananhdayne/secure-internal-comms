"""Danh mục phòng ban (suy ra từ tài khoản) và đổi phòng ban."""

from typing import List

from sqlalchemy.orm import Session

from app.models.identified import User
from app.services.audit import Action, record as audit

MAX_NAME_LENGTH = 100


def all_departments(db: Session) -> List[str]:
    """Mọi phòng đang được gán, kể cả của tài khoản đã khóa."""
    return sorted(d for (d,) in db.query(User.department).distinct() if d)


def resolve(db: Session, selected: str, new_name: str) -> str:
    """Tên phòng để lưu: ô "phòng mới" được ưu tiên; trùng tên có sẵn (khác hoa/thường,
    thừa khoảng trắng) thì dùng lại tên cũ để không sinh hai phòng. Trả "" nếu không hợp lệ."""
    name = " ".join((new_name.strip() or selected).split())
    if not name or len(name) > MAX_NAME_LENGTH:
        return ""
    existing = {d.casefold(): d for d in all_departments(db)}
    return existing.get(name.casefold(), name)


def change_department(db: Session, actor: User, target: User, department: str) -> None:
    """Quyền xem bài tính theo phòng ban hiện tại nên thay đổi có hiệu lực ngay."""
    old = target.department
    if department == old:
        return
    target.department = department
    db.commit()
    audit(db, actor, Action.USER_DEPARTMENT, f"user:{target.employee_code}", f"{old} → {department}")
