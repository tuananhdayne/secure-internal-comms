# Giao thức nộp hồ sơ ẩn danh (dành cho người bảo trì)

Giao thức do dự án tự định nghĩa và **phải khớp từng byte** giữa app Android (Kotlin) và server
(Python). Mọi thay đổi phải sửa **cả hai bên cùng lúc** và sinh lại bộ dữ liệu kiểm thử dùng chung.

| Thành phần | Android | Server |
|---|---|---|
| Thông điệp ký mù + RFC 9474 | `domain/crypto/RsaBlindClient` (`payloadMessage`, `blind`, `finalize`) | `app/crypto/blind_signature.py` (`payload_message`, `BlindSignatureEngine`) |
| ECIES | `domain/crypto/EciesHelper` | `app/crypto/ecies.py` |
| Luồng gửi | `domain/submission/WhistleblowerSubmission.kt` | `app/api/v1/anonymous.py` `submit_anonymous_case` |
| Dữ liệu kiểm thử | `src/test/.../ProtocolVectorsTest.kt` | `tests/blackbox/test_protocol_vectors.py` |

Bộ dữ liệu: `protocol/test_vectors.json` (khóa thử, sinh bằng `backend/scripts/gen_protocol_vectors.py`).
Chạy kiểm tra: `./dev.sh test` (server) và `cd android && ./gradlew testDebugUnitTest` (app).

## Các bước (app)

1. Lấy khóa công khai Ban Thanh tra: `GET /api/v1/compliance/public-keys` → RSA `(e, n)` + EC `chat_pub_hex`.
2. Sinh cặp khóa EC P-256 riêng cho hồ sơ và mã hồ sơ `CASE-` + 32 hex ngẫu nhiên (server từ chối mã < 24 ký tự chữ-số).
3. Mã hóa `tiêu đề + "|||" + mô tả` (UTF-8) bằng ECIES tới `chat_pub_hex`.
   - `encrypted_description` = ciphertext hex đầy đủ; `encrypted_title` = 32 ký tự hex đầu của ciphertext (chỉ để tương thích cột cũ, không mang thông tin riêng).
4. Với mỗi tệp, làm sạch **trước** khi băm rồi tính SHA-256 hex của byte sẽ gửi:
   - Ảnh: giải mã điểm ảnh, nén lại JPEG mới (bỏ EXIF/GPS) → `image/jpeg`.
   - Video / ghi âm: chép luồng audio/video sang MP4 mới (MediaMuxer, bỏ GPS / luồng phụ), rồi ghi 0 vào
     `creation_time`/`modification_time` của `mvhd`/`tkhd`/`mdhd` và đổi hộp `udta`/`meta` thành `free`
     (`Mp4Scrubber`) → `video/mp4` hoặc `audio/mp4`.
   - Không làm sạch được ảnh / video / ghi âm → **dừng gửi** (không bao giờ gửi bản gốc).
   - Tài liệu khác (PDF…): gửi nguyên văn; giao diện cảnh báo người dùng khi chọn tệp.
   - Tên tệp gửi lên là tên trung tính `tep_<n>.<ext>` (tên gốc kiểu `IMG_20261120_143022` lộ thời điểm).
   Không có tệp nào → app gửi một tệp giữ chỗ tên `evidence_0.bin`, nội dung ngẫu nhiên (KHÔNG chứa thời điểm);
   server đánh dấu MIME `application/x-atbm-placeholder` và ẩn khỏi giao diện.
5. Dựng **thông điệp** `msg` (xem dưới) rồi làm mù theo **RFC 9474** (RSABSSA-SHA384-PSS-Deterministic):
   `m = OS2IP(EMSA-PSS-ENCODE(msg))` (SHA-384, MGF1-SHA384, salt 48 byte ngẫu nhiên), `m* = m · r^e mod n`;
   gửi `"0x" + hex(m*)` tới `POST /api/v1/compliance/blind-sign` (có JWT, trừ 1 lượt/tuần).
6. Server trả `s* = m*^d mod n` (đã tự kiểm tra `s*^e == m*`). App bóc mù `s = s* · r⁻¹ mod n` và **kiểm tra
   `s^e mod n == m`** trước khi dùng, rồi gửi multipart **không kèm JWT** tới `POST /api/v1/anonymous/cases`.
   Trước khi gửi, app **chờ ngẫu nhiên 20–60 giây** sau bước xin chữ ký, và luồng ẩn danh dùng
   OkHttpClient riêng (ConnectionPool + SSLContext riêng): không bao giờ đi chung kết nối TCP/TLS hay
   phiên TLS với request mang JWT. Nhờ vậy người quan sát máy chủ / đường truyền không ghép được
   "nhân viên X vừa xin chữ ký" với "hồ sơ ẩn danh đến ngay sau đó".
7. Server dựng lại `msg` và xác minh `s` là chữ ký **RSASSA-PSS chuẩn** của `msg` (thư viện `cryptography`).

## Thông điệp được ký

```
msg = category | enc_title | enc_desc | case_token | case_pubkey_hex | sha_1 | ... | sha_k     (bytes UTF-8)
```

- Mỗi trường được **trim** khoảng trắng hai đầu rồi mã hóa UTF-8; dấu phân cách là byte `|`.
- `sha_i` là SHA-256 hex chữ thường của từng tệp, **sắp xếp tăng dần** (thứ tự tải lên không quan trọng).
- Vì sao: chữ ký ràng buộc nội dung + mã hồ sơ + khóa hồ sơ + từng tệp, nên tráo bất kỳ thành phần nào
  sau khi ký đều làm chữ ký vô hiệu.
- Vì sao RFC 9474 thay cho RSA "trơn" (`s^e == SHA256(...) mod n`) trước đây: RSA trơn có tính nhân và giá trị
  băm 256 bit không phủ miền 2048 bit; với PSS, chữ ký cuối cùng là chữ ký RSA-PSS tiêu chuẩn.
  **App phiên bản cũ (RSA trơn) không gửi được nữa** — phải cài APK mới.

## ECIES

`ECDH(P-256)` → `HKDF-SHA256(salt = 32 byte 0, info = "atbm-ecies-aes256gcm", 32 byte)` → `AES-256-GCM`
(IV 12 byte, tag 16 byte tách riêng). Khóa công khai: điểm không nén 65 byte (`04‖X‖Y`) dạng hex; khóa riêng
trên app: PKCS#8 DER hex.

## Kênh trao đổi

- Người tố giác → Thanh tra: ECIES tới `chat_pub_hex`, ký `SHA256withECDSA` (DER hex) bằng khóa riêng hồ sơ
  trên **chuỗi `ciphertext` hex** (UTF-8); server kiểm tra chữ ký bằng `case_public_key`.
  Chống phát lại: server từ chối (409) tin có **bản mã trùng** với tin đã có của hồ sơ — không so theo chữ ký,
  vì chữ ký ECDSA đổi `(r, s) → (r, n − s)` vẫn hợp lệ.
- Thanh tra → người tố giác: server mã hóa ECIES tới `case_public_key` và **ký** bằng khóa EC Ban Thanh tra:

  ```
  signed = "ATBM-OFFICER-MSG-v1" | case_token | ephemeral_pub_key | nonce_iv | encrypted_message | auth_tag
  digital_signature = SHA256withECDSA(signed)   (DER hex; mỗi trường trim, UTF-8, phân cách bằng byte '|')
  ```

  App kiểm chữ ký bằng `chat_pub_hex` (từ `/public-keys`) và **ẩn** tin không hợp lệ kèm cảnh báo, nên kẻ
  ghi được vào CSDL không giả danh Thanh tra được. Gắn `case_token` để không bê tin sang hồ sơ khác được.
  Bản sao mã hóa tới khóa Ban Thanh tra (để Thanh tra đọc lại lịch sử) nằm ở cột `officer_copy` (`ENC:...`).
  Bản ghi cũ trước khi có chữ ký (bản sao nằm trong `digital_signature`) được API ẩn danh trả chữ ký rỗng →
  app hiển thị là chưa xác thực. Vector kiểm thử chung: `protocol/test_vectors.json` → `officer_message`.

## Những điều KHÔNG được làm

- Đổi thứ tự trường, dấu phân cách, cách trim hay chữ hoa/thường của hash ở một bên.
- Thêm mốc thời gian vào bảng `blind_sign_quotas` hoặc ghi log hoạt động xin chữ ký (phá tính không liên kết).
- Ghi IP hoặc `case_token` vào log (xem `app/core/logging.py`).
