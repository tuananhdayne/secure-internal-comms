import pytest
from cryptography.exceptions import InvalidTag
from fastapi import FastAPI
from fastapi.testclient import TestClient

from app.api.v1.chat import router as chat_router
from app.core.security import create_access_token
from app.crypto import chat_vault
from app.db.session import Base, SessionLocal, engine
from app.models.chat import ChatMessage
from app.models.identified import User
from app.services.anonymity import DAILY_ANONYMOUS_POST_LIMIT

app = FastAPI()
app.include_router(chat_router, prefix="/api/v1/chat")
client = TestClient(app)

ROLES = {
    "alice": "EMPLOYEE",
    "bob": "EMPLOYEE",
    "outsider": "EMPLOYEE",
    "director": "BOARD_DIRECTOR",
    "officer": "COMPLIANCE_OFFICER",
    "admin": "SYSTEM_ADMIN",
}


@pytest.fixture
def users():
    Base.metadata.drop_all(bind=engine)
    Base.metadata.create_all(bind=engine)
    with SessionLocal() as db:
        records = {
            name: User(employee_code=name, password_hash="x", full_name=name, department="QA", role=role)
            for name, role in ROLES.items()
        }
        db.add_all(records.values())
        db.commit()
        result = {
            name: {
                "id": user.id,
                "headers": {"Authorization": f"Bearer {create_access_token(str(user.id), user.role)}"},
            }
            for name, user in records.items()
        }
    yield result
    Base.metadata.drop_all(bind=engine)


@pytest.fixture
def group(users):
    response = client.post(
        "/api/v1/chat/conversations",
        headers=users["alice"]["headers"],
        json={"type": "GROUP", "name": "Du an", "member_ids": [users["bob"]["id"]]},
    )
    return response.json()["id"]


def _send(users, conversation_id, sender, content="xin chao", anonymous=False):
    return client.post(
        f"/api/v1/chat/conversations/{conversation_id}/messages",
        headers=users[sender]["headers"],
        json={"content": content, "is_anonymous": anonymous},
    )


def _reported_anonymous_message(users, group_id):
    message_id = _send(users, group_id, "alice", "tin don", anonymous=True).json()["id"]
    client.post(
        f"/api/v1/chat/messages/{message_id}/report",
        headers=users["bob"]["headers"],
        json={"reason": "Tin that thiet"},
    )
    return message_id


def _approve(users, message_id, approver):
    return client.post(
        f"/api/v1/chat/moderation/messages/{message_id}/approve-unmask",
        headers=users[approver]["headers"],
        json={"reason": "Xac minh vi pham"},
    )


def test_member_reads_message_that_is_encrypted_at_rest(users, group):
    _send(users, group, "alice", "bi mat du an")
    messages = client.get(f"/api/v1/chat/conversations/{group}/messages", headers=users["bob"]["headers"]).json()
    with SessionLocal() as db:
        stored = db.query(ChatMessage).one()
    assert messages[0]["content"] == "bi mat du an"
    assert b"bi mat du an" not in stored.ciphertext


def test_outsider_gets_404_for_group_messages(users, group):
    response = client.get(f"/api/v1/chat/conversations/{group}/messages", headers=users["outsider"]["headers"])
    assert response.status_code == 404


def test_any_member_can_add_another_member(users, group):
    response = client.post(
        f"/api/v1/chat/conversations/{group}/members",
        headers=users["bob"]["headers"],
        json={"member_ids": [users["outsider"]["id"]]},
    )
    assert len(response.json()["members"]) == 3


def test_direct_conversation_is_reused(users):
    first = client.post("/api/v1/chat/conversations", headers=users["alice"]["headers"],
                        json={"type": "DIRECT", "member_ids": [users["bob"]["id"]]})
    second = client.post("/api/v1/chat/conversations", headers=users["bob"]["headers"],
                         json={"type": "DIRECT", "member_ids": [users["alice"]["id"]]})
    assert first.json()["id"] == second.json()["id"]


def test_anonymous_post_stores_no_sender_and_shows_no_name(users, group):
    response = _send(users, group, "alice", anonymous=True)
    with SessionLocal() as db:
        stored = db.query(ChatMessage).one()
    assert response.json()["sender_name"] == "Ẩn danh"
    assert stored.sender_id is None


def test_anonymous_post_is_rejected_in_direct_chat(users):
    direct = client.post("/api/v1/chat/conversations", headers=users["alice"]["headers"],
                         json={"type": "DIRECT", "member_ids": [users["bob"]["id"]]}).json()["id"]
    assert _send(users, direct, "alice", anonymous=True).status_code == 400


def test_anonymous_posts_are_limited_per_day(users, group):
    statuses = [_send(users, group, "alice", anonymous=True).status_code for _ in range(DAILY_ANONYMOUS_POST_LIMIT + 1)]
    assert statuses == [201] * DAILY_ANONYMOUS_POST_LIMIT + [429]


def test_one_approval_does_not_reveal_sender(users, group):
    message_id = _reported_anonymous_message(users, group)
    assert _approve(users, message_id, "director").json()["revealed_sender"] is None


def test_two_roles_approving_reveals_sender(users, group):
    message_id = _reported_anonymous_message(users, group)
    _approve(users, message_id, "director")
    revealed = _approve(users, message_id, "officer").json()["revealed_sender"]
    assert revealed["id"] == users["alice"]["id"]


def test_system_admin_cannot_approve_unmask(users, group):
    message_id = _reported_anonymous_message(users, group)
    assert _approve(users, message_id, "admin").status_code == 403


def test_unreported_message_cannot_be_unmasked(users, group):
    message_id = _send(users, group, "alice", anonymous=True).json()["id"]
    assert _approve(users, message_id, "director").status_code == 400


def test_only_group_owner_can_hide_message(users, group):
    message_id = _send(users, group, "alice").json()["id"]
    response = client.post(f"/api/v1/chat/messages/{message_id}/hide", headers=users["bob"]["headers"])
    assert response.status_code == 403


def test_ciphertext_moved_to_another_conversation_is_rejected(users):
    sealed = chat_vault.seal_message(1, "a" * 32, "noi dung")
    with pytest.raises(InvalidTag):
        chat_vault.open_message(2, "a" * 32, sealed)


def test_tampered_ciphertext_is_rejected(users):
    sealed = chat_vault.seal_message(1, "a" * 32, "noi dung")
    tampered = chat_vault.SealedMessage(
        sealed.crypto_version, sealed.wrapped_dek, sealed.nonce,
        sealed.ciphertext[:-1] + bytes([sealed.ciphertext[-1] ^ 1]),
    )
    with pytest.raises(InvalidTag):
        chat_vault.open_message(1, "a" * 32, tampered)


def _conversation(users, name, conversation_id):
    listing = client.get("/api/v1/chat/conversations", headers=users[name]["headers"]).json()
    return next(c for c in listing if c["id"] == conversation_id)


def _unread_total(users, name):
    return client.get("/api/v1/chat/unread-count", headers=users[name]["headers"]).json()["count"]


def test_unread_count_tracks_new_messages_until_opened(users, group):
    _send(users, group, "alice", "mot")
    _send(users, group, "alice", "hai")

    assert _conversation(users, "bob", group)["unread_count"] == 2
    assert _unread_total(users, "bob") == 2
    # Tin của chính mình không tính là tin mới.
    assert _conversation(users, "alice", group)["unread_count"] == 0

    client.get(f"/api/v1/chat/conversations/{group}/messages", headers=users["bob"]["headers"])
    assert _conversation(users, "bob", group)["unread_count"] == 0
    assert _unread_total(users, "bob") == 0


def test_own_anonymous_message_is_not_unread_for_sender(users, group):
    _send(users, group, "alice", "an danh", anonymous=True)
    assert _conversation(users, "alice", group)["unread_count"] == 0
    assert _conversation(users, "bob", group)["unread_count"] == 1


def test_new_member_does_not_get_old_history_as_unread(users, group):
    _send(users, group, "alice", "cu")
    client.post(
        f"/api/v1/chat/conversations/{group}/members",
        headers=users["alice"]["headers"],
        json={"member_ids": [users["director"]["id"]]},
    )
    assert _conversation(users, "director", group)["unread_count"] == 0
    _send(users, group, "bob", "moi")
    assert _conversation(users, "director", group)["unread_count"] == 1


def test_conversations_sorted_by_latest_message(users, group):
    direct = client.post(
        "/api/v1/chat/conversations",
        headers=users["alice"]["headers"],
        json={"type": "DIRECT", "member_ids": [users["bob"]["id"]]},
    ).json()["id"]
    _send(users, direct, "alice", "rieng")
    _send(users, group, "alice", "nhom")
    ids = [c["id"] for c in client.get("/api/v1/chat/conversations", headers=users["bob"]["headers"]).json()]
    assert ids.index(group) < ids.index(direct)


def test_conversation_preview_shows_last_message_without_revealing_anonymous_sender(users, group):
    _send(users, group, "bob", "Hop luc 3 gio")
    assert _conversation(users, "alice", group)["last_message_preview"] == "bob: Hop luc 3 gio"
    assert _conversation(users, "bob", group)["last_message_preview"] == "Bạn: Hop luc 3 gio"
    _send(users, group, "bob", "bi mat", anonymous=True)
    for viewer in ("alice", "bob"):
        assert _conversation(users, viewer, group)["last_message_preview"] == "Ẩn danh: bi mat"
