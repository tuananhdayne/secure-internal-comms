"""Mã hóa phía server cho tin nhắn (Chương 3.2: AEAD, AAD, phiên bản gói, DEK/KEK).

- Mỗi tin nhắn có một DEK riêng, nội dung mã hóa bằng AES-256-GCM.
- AAD ràng buộc bản mã với cuộc trò chuyện và tin nhắn, nên bản mã bị chép sang
  bản ghi khác sẽ không giải mã được.
- DEK được bọc bằng KEK lưu ngoài database.
- Danh tính người đăng ẩn danh được mã hóa bằng một khóa chia làm hai phần, mỗi
  phần bọc bằng KEK của một vai trò.

Giới hạn: các KEK mô phỏng KMS bằng tệp trên cùng máy chủ. Người có toàn quyền
máy chủ vẫn lấy được; muốn tách thật cần KMS hoặc mỗi người giữ khóa riêng.
"""

import os
from dataclasses import dataclass

from cryptography.hazmat.primitives.ciphers.aead import AESGCM

from app.core.config import settings

CRYPTO_VERSION = 1
NONCE_BYTES = 12
KEY_BYTES = 32

CONTENT_KEK = "chat_content_kek"
BOARD_KEK = "identity_board_kek"
COMPLIANCE_KEK = "identity_compliance_kek"


@dataclass(frozen=True)
class SealedMessage:
    crypto_version: int
    wrapped_dek: bytes
    nonce: bytes
    ciphertext: bytes


@dataclass(frozen=True)
class SealedIdentity:
    board_share: bytes
    compliance_share: bytes
    nonce: bytes
    ciphertext: bytes


def _load_kek(name: str) -> bytes:
    path = settings.keys_path / f"{name}.bin"
    try:
        with open(path, "xb") as new_file:
            new_file.write(AESGCM.generate_key(bit_length=256))
    except FileExistsError:
        pass
    return path.read_bytes()


def _aad(purpose: str, conversation_id: int, message_uid: str) -> bytes:
    return f"atbm/{purpose}/v{CRYPTO_VERSION}/{conversation_id}/{message_uid}".encode("utf-8")


def _seal(key: bytes, plaintext: bytes, aad: bytes) -> bytes:
    nonce = os.urandom(NONCE_BYTES)
    return nonce + AESGCM(key).encrypt(nonce, plaintext, aad)


def _open(key: bytes, sealed: bytes, aad: bytes) -> bytes:
    return AESGCM(key).decrypt(sealed[:NONCE_BYTES], sealed[NONCE_BYTES:], aad)


def _xor(left: bytes, right: bytes) -> bytes:
    return bytes(a ^ b for a, b in zip(left, right))


def seal_message(conversation_id: int, message_uid: str, content: str) -> SealedMessage:
    dek = AESGCM.generate_key(bit_length=256)
    nonce = os.urandom(NONCE_BYTES)
    ciphertext = AESGCM(dek).encrypt(
        nonce, content.encode("utf-8"), _aad("chat", conversation_id, message_uid)
    )
    wrapped_dek = _seal(_load_kek(CONTENT_KEK), dek, _aad("chat-dek", conversation_id, message_uid))
    return SealedMessage(CRYPTO_VERSION, wrapped_dek, nonce, ciphertext)


def open_message(conversation_id: int, message_uid: str, sealed: SealedMessage) -> str:
    if sealed.crypto_version != CRYPTO_VERSION:
        raise ValueError("Unsupported encrypted message version")
    dek = _open(
        _load_kek(CONTENT_KEK), sealed.wrapped_dek, _aad("chat-dek", conversation_id, message_uid)
    )
    plaintext = AESGCM(dek).decrypt(
        sealed.nonce, sealed.ciphertext, _aad("chat", conversation_id, message_uid)
    )
    return plaintext.decode("utf-8")


def seal_identity(conversation_id: int, message_uid: str, user_id: int) -> SealedIdentity:
    board_part = os.urandom(KEY_BYTES)
    compliance_part = os.urandom(KEY_BYTES)
    aad = _aad("identity", conversation_id, message_uid)
    nonce = os.urandom(NONCE_BYTES)
    ciphertext = AESGCM(_xor(board_part, compliance_part)).encrypt(nonce, str(user_id).encode("ascii"), aad)
    return SealedIdentity(
        board_share=_seal(_load_kek(BOARD_KEK), board_part, aad),
        compliance_share=_seal(_load_kek(COMPLIANCE_KEK), compliance_part, aad),
        nonce=nonce,
        ciphertext=ciphertext,
    )


def open_identity(conversation_id: int, message_uid: str, sealed: SealedIdentity) -> int:
    """Chỉ gọi sau khi đã kiểm tra đủ hai phê duyệt."""
    aad = _aad("identity", conversation_id, message_uid)
    board_part = _open(_load_kek(BOARD_KEK), sealed.board_share, aad)
    compliance_part = _open(_load_kek(COMPLIANCE_KEK), sealed.compliance_share, aad)
    plaintext = AESGCM(_xor(board_part, compliance_part)).decrypt(sealed.nonce, sealed.ciphertext, aad)
    return int(plaintext.decode("ascii"))


def seal_file(scope: str, file_uid: str, content: bytes) -> SealedMessage:
    """Mã hóa phong bì cho tệp; AAD ràng buộc bản mã với đúng bài hoặc tin nhắn chứa nó."""
    dek = AESGCM.generate_key(bit_length=256)
    nonce = os.urandom(NONCE_BYTES)
    aad = f"atbm/file/v{CRYPTO_VERSION}/{scope}/{file_uid}".encode("utf-8")
    wrapped_dek = _seal(_load_kek(CONTENT_KEK), dek, aad)
    return SealedMessage(CRYPTO_VERSION, wrapped_dek, nonce, AESGCM(dek).encrypt(nonce, content, aad))


def open_file(scope: str, file_uid: str, sealed: SealedMessage) -> bytes:
    if sealed.crypto_version != CRYPTO_VERSION:
        raise ValueError("Unsupported encrypted file version")
    aad = f"atbm/file/v{CRYPTO_VERSION}/{scope}/{file_uid}".encode("utf-8")
    dek = _open(_load_kek(CONTENT_KEK), sealed.wrapped_dek, aad)
    return AESGCM(dek).decrypt(sealed.nonce, sealed.ciphertext, aad)
