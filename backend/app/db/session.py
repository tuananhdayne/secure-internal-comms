from typing import Generator
from sqlalchemy import create_engine, event, inspect, text, Engine
from sqlalchemy.orm import sessionmaker, DeclarativeBase, Session

from app.core.config import settings

connect_args = {}
if "sqlite" in settings.DATABASE_URL:
    connect_args["check_same_thread"] = False

engine = create_engine(
    settings.DATABASE_URL,
    connect_args=connect_args,
    echo=False
)


@event.listens_for(Engine, "connect")
def set_sqlite_pragma(dbapi_connection, connection_record):
    """Kích hoạt Foreign Key Constraints và WAL Mode cho SQLite."""
    if "sqlite" in settings.DATABASE_URL:
        cursor = dbapi_connection.cursor()
        cursor.execute("PRAGMA foreign_keys=ON")
        cursor.execute("PRAGMA journal_mode=WAL")
        cursor.close()


SessionLocal = sessionmaker(
    autocommit=False,
    autoflush=False,
    bind=engine
)


class Base(DeclarativeBase):
    """Base declarative class cho tất cả các SQLAlchemy Models."""
    pass


def get_db() -> Generator[Session, None, None]:
    """Dependency cung cấp Database Session cho các request."""
    db = SessionLocal()
    try:
        yield db
    finally:
        db.close()


# Cột được thêm sau khi đã có CSDL triển khai (create_all không tự thêm cột vào bảng có sẵn).
_ADDED_COLUMNS = (
    ("case_messages", "officer_copy", "TEXT"),
    ("users", "must_change_password", "BOOLEAN NOT NULL DEFAULT 0"),
    ("users", "token_version", "INTEGER NOT NULL DEFAULT 0"),
    ("users", "temp_password_expires_at", "DATETIME"),
    ("conversation_members", "last_read_message_id", "INTEGER NOT NULL DEFAULT 0"),
)


def ensure_schema(bind: Engine = engine) -> None:
    """Bổ sung các cột mới vào CSDL cũ (idempotent, gọi khi khởi động sau create_all)."""
    insp = inspect(bind)
    tables = set(insp.get_table_names())
    with bind.begin() as conn:
        for table, column, ddl in _ADDED_COLUMNS:
            if table in tables and column not in {c["name"] for c in insp.get_columns(table)}:
                conn.execute(text(f"ALTER TABLE {table} ADD COLUMN {column} {ddl}"))
                if (table, column) == ("conversation_members", "last_read_message_id"):
                    # CSDL cũ: coi mọi tin đã có là đã đọc, tránh báo cả lịch sử là "tin mới".
                    conn.execute(text(
                        "UPDATE conversation_members SET last_read_message_id = COALESCE((SELECT MAX(id) "
                        "FROM chat_messages WHERE chat_messages.conversation_id = conversation_members.conversation_id), 0)"
                    ))
