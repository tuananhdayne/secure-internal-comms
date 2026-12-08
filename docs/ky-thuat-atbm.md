# Kỹ thuật An toàn Bảo mật áp dụng trong hệ thống

Tài liệu tra cứu nhanh: **mỗi kỹ thuật ATBM → dùng cho chức năng nào → nằm ở file nào → test nào chứng minh**.
Phần chứng minh toán học (chữ ký mù, tính không liên kết) xem [security-whitepaper.md](security-whitepaper.md);
định dạng gói tin xem [protocol.md](protocol.md); câu hỏi phản biện xem [demo-defense-guide.md](demo-defense-guide.md).

Đường dẫn mã: `be/` = `backend/app/`, `and/` = `android/app/src/main/kotlin/com/atbm/app/`.

---

## 1. Mật mã học

| Kỹ thuật | Áp dụng ở chức năng | Vị trí mã | Kiểm chứng |
|---|---|---|---|
| **Chữ ký mù RSA — RFC 9474** (RSABSSA-SHA384-PSS-Deterministic, RSA 2048) | Gửi tố giác: Ban Thanh tra ký "mù" xác nhận người gửi là nhân viên hợp lệ mà không biết nội dung; máy chủ chỉ nhận hồ sơ có chữ ký hợp lệ | `be/crypto/blind_signature.py`, `and/domain/crypto/RsaBlindClient.kt`, `be/api/v1/compliance.py` (`/blind-sign`), `be/api/v1/anonymous.py` | `run_security_tests.py` kịch bản 1; `test_protocol_vectors.py` + `ProtocolVectorsTest.kt` (cùng bộ vector `protocol/test_vectors.json`) |
| **Băm toàn vẹn SHA-256 nhúng vào thông điệp ký** | Chống tráo nội dung / bằng chứng: băm của tiêu đề, mô tả và từng tệp bằng chứng nằm trong thông điệp được ký mù | `and/domain/submission/WhistleblowerSubmission.kt`, `be/services/evidence.py` | Kịch bản 3 (đổi 1 byte tệp hoặc sửa mô tả → HTTP 400) |
| **ECIES** (ECDH P-256 + HKDF-SHA256 + AES-256-GCM) | Mã hóa nội dung tố giác ngay trên điện thoại tới khóa công khai Ban Thanh tra; kênh trao đổi hai chiều với người tố giác | `be/crypto/ecies.py`, `and/domain/crypto/EciesHelper.kt` | `test_ecies.py`, `CryptoUnitTest.kt` |
| **Chữ ký số ECDSA P-256** | (a) Tin nhắn người tố giác ký bằng khóa riêng của hồ sơ — máy chủ kiểm tra khớp khóa công khai ban đầu; (b) phản hồi của Thanh tra ký bằng khóa Ban Thanh tra — app ẩn tin có chữ ký sai, chống giả danh Thanh tra | `be/services/case_crypto.py`, `be/api/v1/anonymous.py`, `and/ui/screens/VaultScreen.kt` | `test_officer_reply_is_signed_and_forgery_detectable`, `test_replayed_whistleblower_message_is_rejected`, `test_malleated_signature_replay_is_rejected`; `CryptoUnitTest.testEcdsaMessageSigning` |
| **Mã hóa phong bì (envelope) AES-256-GCM** | Tệp bằng chứng lưu trên đĩa: mỗi tệp một File_Key ngẫu nhiên, File_Key bọc ECIES tới Ban Thanh tra; cả tên tệp gốc cũng mã hóa (`<uuid>.enc`) | `be/services/evidence.py` | `test_multimedia_evidence.py` |
| **AEAD có AAD + DEK/KEK** | Tin nhắn trò chuyện nội bộ: mỗi tin một DEK (AES-256-GCM), AAD gắn bản mã với cuộc trò chuyện + tin nhắn (chép sang bản ghi khác không giải mã được), DEK bọc bằng KEK ngoài CSDL | `be/crypto/chat_vault.py` | `test_chat_api.py`; tệp đính kèm: `test_attachment_is_encrypted_on_disk_and_downloads_intact` |
| **Chia sẻ bí mật 2 phần (2-of-2)** | Đăng bài / nhắn tin **ẩn danh**: danh tính người đăng mã hóa bằng khóa chia đôi, mỗi phần bọc bằng KEK của một vai trò — chỉ mở được khi **cả Ban Giám đốc và Ban Thanh tra cùng phê duyệt** (có lý do, ghi nhật ký) | `be/crypto/chat_vault.py`, `be/services/posts.py`, `be/services/chat.py` | `test_posts_api.py`, `test_chat_api.py` |
| **bcrypt** | Lưu mật khẩu tài khoản (chỉ lưu bản băm có muối) | `be/core/security.py` | `test_auth_api.py` |
| **PBKDF2-HMAC-SHA256** (120.000 vòng, muối 16 byte) + so sánh thời gian hằng | Mã khẩn cấp (xóa nhanh dữ liệu) trên điện thoại: chỉ lưu băm, không lưu mã rõ | `and/data/security/EmergencyCode.kt` | Xem mã (chưa có unit test riêng) |
| **JWT HS256**, hạn 15 phút, có `token_version` | Phiên đăng nhập app & web; đổi / đặt lại mật khẩu → tăng `token_version` → mọi token cũ mất hiệu lực ngay | `be/core/security.py`, `be/api/deps.py`, `be/services/passwords.py` | `test_changing_password_revokes_old_tokens`, `test_public_jwt_secrets_cannot_forge_tokens`, `test_default_jwt_secret_is_replaced` |

## 2. Ẩn danh & chống liên kết

| Kỹ thuật | Áp dụng ở chức năng | Vị trí mã | Kiểm chứng |
|---|---|---|---|
| **Hai cụm dữ liệu tách biệt** | CSDL Cụm 1 (định danh: tài khoản, bảng tin) và Cụm 2 (ẩn danh: hồ sơ, tin nhắn tố giác) không có khóa ngoại / cột định danh nối với nhau | `be/models/identified.py`, `be/models/anonymous.py` | Kịch bản 2; `test_anonymous_models.py` |
| **Hạn mức không dấu thời gian** | Giới hạn 5 lần xin chữ ký mù / tuần / nhân viên (chống spam) mà bảng hạn mức chỉ có bộ đếm, không có thời điểm xin | `be/api/v1/compliance.py`, `be/core/config.py` (`WEEKLY_BLIND_SIGN_QUOTA`) | Kịch bản 2 |
| **Làm tròn thời gian (time-bucketing)** | Thời điểm nhận hồ sơ chỉ lưu tới giờ chẵn → không ghép được với giờ xin chữ ký | `be/models/anonymous.py` (`created_bucket`) | Kịch bản 2 |
| **Trễ ngẫu nhiên 20–60 giây + kết nối TLS riêng** | Gửi tố giác: tách thời điểm xin chữ ký và thời điểm nộp; luồng ẩn danh không dùng chung kết nối/phiên với request có JWT | `and/domain/submission/WhistleblowerSubmission.kt`, `and/data/api/NetworkClient.kt` | Xem mã; whitepaper mục 4 |
| **Không lưu / không chuyển IP** | Mọi route ẩn danh: middleware xóa các header chứa IP; log không ghi IP; Caddy không bật access log và không chuyển `X-Forwarded-For` | `be/core/middleware.py`, `be/core/logging.py`, `deploy/Caddyfile` | `test_anonymous_requests_are_not_access_logged`, `test_uvicorn_access_log_is_disabled`; Caddy đã chạy thử (IP rỗng ở phía ứng dụng) |
| **Mã hồ sơ ngẫu nhiên 128 bit** | Người tố giác theo dõi hồ sơ không cần đăng nhập; Thanh tra thấy mã rút gọn | `and/domain/submission/WhistleblowerSubmission.kt` | `test_admin_web.py` (`test_case_code_matches_mobile_rule`) |
| **Nhật ký không ghi người đăng ẩn danh** | Bài / tin ẩn danh không tạo dòng nhật ký có tên người đăng | `be/api/admin_web.py`, `be/services/audit.py` | `test_audit_log.py` |

## 3. Bảo vệ dữ liệu trên điện thoại

| Kỹ thuật | Áp dụng ở chức năng | Vị trí mã | Kiểm chứng |
|---|---|---|---|
| **SQLCipher + Android Keystore** | Kho "Tố giác của tôi": CSDL mã hóa, khóa 32 byte ngẫu nhiên bọc bằng khóa AES-256-GCM trong Keystore (không trích xuất được) | `and/data/db/SecureVaultDatabase.kt`, `and/data/db/VaultKey.kt` | Thử trên máy |
| **Xóa nhanh dữ liệu (crypto-shredding + ghi đè)** | Bị ép mở máy: nhập mã khẩn cấp → hủy khóa Keystore trước, ghi đè ngẫu nhiên rồi xóa tệp CSDL, gỡ thông báo, không hiện dấu hiệu đã xóa | `and/data/db/SecureVaultDatabase.kt` (`emergencyWipe`), `and/ui/screens/VaultScreen.kt` | Kịch bản 5; thử trên máy ảo |
| **Tẩy siêu dữ liệu ảnh** | Đính kèm ảnh: giải mã thành điểm ảnh rồi nén lại → mất toàn bộ EXIF/GPS/thông tin máy; máy chủ tẩy thêm lần nữa | `and/domain/crypto/MetadataSanitizer.kt`, `be/crypto/sanitizer.py` | Kịch bản 4 |
| **Tẩy siêu dữ liệu video / ghi âm** | Chép luồng sang MP4 mới, xóa thời điểm quay và hộp metadata (tọa độ, tên máy); không làm sạch được thì từ chối gửi; tên tệp đổi thành `tep_<n>` | `and/domain/crypto/MediaSanitizer.kt`, `and/domain/crypto/Mp4Scrubber.kt` | `Mp4ScrubberTest.kt` |
| **FLAG_SECURE** (bản release) | Chặn chụp / quay màn hình và ảnh xem trước trong danh sách ứng dụng gần đây | `and/MainActivity.kt` | Thử trên máy (ảnh chụp màn hình bị đen) |
| **Tắt Autofill** | Dịch vụ tự điền / quản lý mật khẩu của hệ thống không đọc được ô nhập (kể cả nội dung tố giác) | `and/MainActivity.kt` | Xem mã |
| **Watermark động** | Bảng tin, trò chuyện: chữ chìm mã nhân viên + thời gian → ảnh chụp lại bằng máy khác truy ra được người làm lộ | `and/ui/components/DynamicWatermark.kt` | Thử trên máy |
| **Thông báo trung tính** | Thanh Tra phản hồi: thông báo hệ thống chỉ ghi "Cổng Nội Bộ — Bạn có thông báo mới", không mã hồ sơ, `VISIBILITY_SECRET` (ẩn trên màn hình khóa) | `and/domain/notification/CaseNotificationManager.kt` | `NeutralNotificationTest.kt`; thử trên máy ảo có PIN |
| **Chặn sao lưu & chuyển máy** | `allowBackup=false` + `dataExtractionRules` + `fullBackupContent` loại trừ mọi dữ liệu → kho tố giác không theo sang máy khác / đám mây | `android/app/src/main/AndroidManifest.xml`, `res/xml/*_rules.xml` | Kiểm tra trong APK |
| **Không lưu bằng chứng tạm** | Xóa bản sao tệp đính kèm trong cache sau khi gửi và khi mở app | `and/MainActivity.kt`, `and/domain/submission/WhistleblowerSubmission.kt` | Xem mã |

## 4. Kênh truyền

| Kỹ thuật | Áp dụng ở chức năng | Vị trí mã | Kiểm chứng |
|---|---|---|---|
| **Chỉ HTTPS, cấm cleartext** | Toàn bộ app: chỉ chấp nhận địa chỉ `https://` | `android/.../res/xml/network_security_config.xml`, `and/data/api/ServerAddress.kt` | `ServerAddressTest.kt` |
| **CA nội bộ cho bản dev** | Thử nghiệm: app chỉ tin CA "ATBM Dev Root CA" với máy chủ dev → Burp/mitmproxy không đọc được lưu lượng | `backend/scripts/gen_dev_certs.py`, `network_security_config.xml` | Xem mã |
| **Ghim chứng chỉ (certificate pinning)** | Bản release: chỉ chấp nhận chuỗi chứng chỉ đi qua ISRG Root X1/X2 (Let's Encrypt) → CA giả hoặc CA do MDM cài không chặn đọc được | `android/app/build.gradle.kts` (sinh `pin-set`) | Đã kiểm tra trong APK release |
| **TLS 1.2/1.3, HSTS** | Máy chủ thật sau Caddy | `deploy/Caddyfile`, `be/core/middleware.py` | Caddy validate |

## 5. Phân quyền (kiểm soát truy cập)

### 5.1. Nguyên tắc

| Nguyên tắc | Áp dụng trong hệ thống |
|---|---|
| **RBAC — phân quyền theo vai trò, một nguồn duy nhất** | 4 vai trò × 13 quyền khai báo duy nhất trong `be/core/permissions.py`; mọi route API và web kiểm tra bằng `require_permission` / `has_permission`, không so vai trò thủ công |
| **Đặc quyền tối thiểu (least privilege)** | Mỗi vai trò chỉ có đúng quyền cho công việc: Quản trị viên không dùng app, không gửi tố giác; Ban Giám đốc chỉ thấy *số lượng* hồ sơ |
| **Biết khi cần biết (need-to-know)** | Chỉ Ban Thanh tra đọc được nội dung tố giác; Quản trị viên vận hành máy chủ nhưng không đọc được |
| **Tách bạch nhiệm vụ (separation of duties)** | Quản trị viên không tự cấp được quyền Thanh tra cho ai (kể cả mình). Vai trò Thanh tra / Quản trị chỉ cấp, khóa, đặt lại mật khẩu bằng lệnh trên máy chủ (`manage_roles.py`), không qua web |
| **Kiểm soát kép (dual control)** | Mở danh tính người đăng / nhắn tin ẩn danh bị báo cáo cần **cả Ban Giám đốc và Ban Thanh tra** cùng đồng ý, kèm lý do; thực thi bằng mật mã (khóa chia đôi, mỗi vai trò giữ một phần — mục 1) chứ không chỉ bằng kiểm tra quyền |
| **Từ chối mặc định & kiểm tra ở máy chủ** | Vai trò lạ không có quyền nào; giao diện ẩn nút chỉ để tiện dùng — máy chủ luôn kiểm tra lại (gọi API trực tiếp vẫn bị 403) |
| **Giám sát người có đặc quyền** | Thao tác của Thanh tra / Quản trị ghi vào nhật ký thao tác; người xem nhật ký là Ban Giám đốc (không phải chính họ) |

### 5.2. Ma trận quyền theo vai trò

Đúng như `ROLE_PERMISSIONS` trong `be/core/permissions.py` — kiểm thử **từng ô** trong `test_permissions.py`.
Bảng cùng nội dung, viết cho người dùng: [user-manual.md](user-manual.md) mục 0.

| Mã quyền | Ý nghĩa | Nhân viên | Ban Giám đốc | Ban Thanh tra | Quản trị viên |
|---|---|:---:|:---:|:---:|:---:|
| `app.access` | Đăng nhập app, đọc bảng tin | ✅ | ✅ | ✅ | ❌ |
| `feed.comment` | Bình luận | ✅ | ✅ | ✅ | ❌ |
| `feed.post` | Đăng bài (kể cả ẩn danh) | ✅ | ✅ | ✅ | ✅ (trên web) |
| `feed.pin` | Ghim bài, gửi cho mọi phòng ban, yêu cầu xác nhận đã đọc | ❌ | ✅ | ❌ | ✅ |
| `chat.use` | Trò chuyện riêng / nhóm | ✅ | ✅ | ✅ | ❌ |
| `whistle.submit` | Xin chữ ký mù để gửi tố giác | ✅ | ✅ | ✅ | ❌ |
| `identity.approve` | Đồng ý mở danh tính nội dung ẩn danh bị báo cáo | ❌ | ✅ | ✅ | ❌ |
| `web.portal` | Đăng nhập cổng web | ❌ | ✅ | ✅ | ✅ |
| `case.manage` | **Đọc nội dung tố giác**, trao đổi, đổi trạng thái | ❌ | ❌ | ✅ | ❌ |
| `case.stats` | Thống kê số lượng hồ sơ (không nội dung) | ❌ | ✅ | ✅ | ❌ |
| `audit.view` | Xem nhật ký thao tác | ❌ | ✅ | ❌ | ❌ |
| `user.manage` | Tạo, khóa / mở khóa, đổi phòng ban tài khoản Nhân viên & Ban Giám đốc | ❌ | ❌ | ❌ | ✅ |
| `post.manage` | Quản lý bảng tin trên web (xóa mọi bài) | ❌ | ❌ | ❌ | ✅ |

Ghi chú: người gửi tố giác không cần đăng nhập để **theo dõi** hồ sơ — quyền truy cập hồ sơ ẩn danh dựa trên
việc nắm mã hồ sơ 128 bit và khóa riêng của hồ sơ trên điện thoại (mục 1–2), không dựa trên tài khoản.

### 5.3. Phân quyền theo đối tượng (ngoài vai trò)

Có quyền theo vai trò chưa đủ — máy chủ còn kiểm tra **quan hệ giữa người dùng và đối tượng**:

| Quy tắc | Vị trí mã | Kiểm chứng |
|---|---|---|
| Chỉ **người đăng** hoặc **Quản trị viên** xóa được bài | `be/models/identified.py` (`can_delete_post`), `be/services/posts.py` | `test_officer_cannot_delete_post_of_another_user_from_web`, `test_officer_cannot_create_or_delete_posts_via_web` |
| Bài gửi cho phòng ban: người phòng khác **không thấy**, không bình luận, không tải tệp đính kèm | `be/services/audience.py`, `be/services/posts.py` | `test_department_post_is_hidden_from_other_departments`, `test_outsider_cannot_comment_on_department_post`, `test_outsider_cannot_download_department_attachment` |
| Nhân viên chỉ gửi bài cho phòng mình hoặc toàn công ty; bài ẩn danh không gửi theo phòng ban (tránh thu hẹp người đăng) | `be/services/audience.py` | `test_employee_cannot_target_another_department`, `test_anonymous_post_cannot_target_a_department` |
| Đổi phòng ban có hiệu lực ngay với quyền xem bài | `be/services/departments.py` | `test_department_change_takes_effect_on_post_visibility` |
| Chỉ người đăng, Ban Giám đốc và Quản trị viên xem được ai đã đọc bài | `be/services/read_receipts.py` | `test_employee_cannot_see_who_read_another_post` |
| Chỉ **người đăng bài** mới đính kèm tệp vào bài | `be/services/posts.py` | `test_only_author_can_attach` |
| Trò chuyện nhóm: chỉ thành viên đọc được; rời nhóm / bị xóa khỏi nhóm thì mất quyền đọc cả tin lẫn tệp; chỉ **chủ nhóm** xóa thành viên, ẩn tin; chủ nhóm rời đi thì quyền chủ nhóm chuyển cho người khác | `be/services/chat.py` | `test_member_who_left_cannot_read_group`, `test_removed_member_loses_access_to_chat_file`, `test_non_owner_cannot_remove_member`, `test_ownership_moves_when_owner_leaves` |
| Tải tệp bằng chứng: phải có quyền `case.manage`; Quản trị viên không tải được dù biết đường dẫn | `be/api/admin_web.py`, `be/api/v1/officer.py` | `test_evidence_download_requires_case_permission`, `test_system_admin_forbidden_from_compliance_cases` |
| Quản trị viên chỉ quản lý tài khoản Nhân viên & Ban Giám đốc; tài khoản Thanh tra / Quản trị trả 403 trên web | `be/core/permissions.py` (`WEB_ASSIGNABLE_ROLES`), `be/api/admin_web.py` | `test_permissions.py` |
| Chưa đổi mật khẩu khởi tạo thì **mọi** chức năng bị chặn | `be/api/deps.py` (`get_current_user`) | `test_features_are_blocked_until_initial_password_is_changed` |

### 5.4. Xác thực

| Kỹ thuật | Áp dụng ở chức năng | Vị trí mã | Kiểm chứng |
|---|---|---|---|
| **Chống dò mật khẩu** | Sai 5 lần → tạm khóa đăng nhập 15 phút (app và web) | `be/services/login_throttle.py` | `test_login_throttle.py` |
| **Mật khẩu tạm** | Tài khoản do Quản trị viên / người vận hành tạo hoặc đặt lại: bắt đổi ở lần đăng nhập đầu, hết hạn sau 72 giờ, đặt lại thì thu hồi phiên cũ → người cấp không biết mật khẩu thật | `be/services/passwords.py`, `be/api/deps.py` | `test_temporary_password.py` |
| **Chính sách mật khẩu** | Đổi mật khẩu: ≥ 8 ký tự, có chữ và số, khác mật khẩu cũ, không chứa mã nhân viên | `be/services/passwords.py` | `test_weak_password_is_rejected` |
| **Phiên có thể thu hồi** | JWT 15 phút + `token_version` (mục 1); cookie phiên web | `be/core/security.py`, `be/api/admin_web.py` | `test_changing_password_revokes_old_tokens` |
| **Cổng quản trị chỉ mạng nội bộ** | `/admin` và API giải mã của Thanh tra trả 404 khi truy cập từ Internet; API cho app vẫn mở để nộp qua 4G | `deploy/Caddyfile` | Caddy chạy thử (cả kiểu lách `../`, `%2e%2e`) |

## 6. Bảo vệ ứng dụng web & máy chủ

| Kỹ thuật | Áp dụng ở chức năng | Vị trí mã | Kiểm chứng |
|---|---|---|---|
| **Header bảo mật** | `nosniff`, `X-Frame-Options: DENY` (chống clickjacking), `Referrer-Policy: no-referrer`, HSTS | `be/core/middleware.py` | `test_admin_pages_send_anti_clickjacking_headers` |
| **CSP sandbox cho tệp bằng chứng** | Thanh tra mở ảnh / tệp bằng chứng (nội dung không tin cậy): trình duyệt không chạy được script trong tệp | `be/core/middleware.py` (`UPLOADS_CSP`) | `test_uploaded_html_is_served_sandboxed`, `test_malicious_filename_and_mime_are_neutralized` |
| **Không phục vụ tệp tĩnh `/uploads`** | Tải bằng chứng chỉ qua route có kiểm tra quyền | `be/main.py`, `be/api/admin_web.py` | `test_evidence_download_requires_case_permission` |
| **Giới hạn kích thước & số tệp** | Nộp bằng chứng: tối đa 10 tệp × 50 MB → HTTP 413 | `be/core/config.py`, `be/services/evidence.py` | `test_oversized_evidence_is_rejected_with_413`, `test_too_many_evidence_files_is_rejected_with_413` |
| **Thông báo theo mã cố định** | Toast trên web chỉ hiện chữ từ bảng cố định (`?ok=post_created`), không hiện chữ tùy ý từ URL → chống link giả mạo | `be/api/admin_web.py` (`NOTICES`) | `test_admin_web.py` (`test_notice_from_url_is_never_reflected`) |
| **Nhật ký thao tác** | Ban Giám đốc xem ai làm gì (tạo tài khoản, đổi trạng thái hồ sơ, phê duyệt mở danh tính...) — không ghi nội dung tin nhắn | `be/services/audit.py` | `test_audit_log.py` |
| **Kiểm tra cấu hình trước khi chạy** | `preflight --strict`: chặn khởi động nếu còn khóa JWT mặc định, tài khoản demo, `/docs` bật, quyền tệp khóa sai | `backend/scripts/preflight.py`, `deploy/atbm.service` | Chạy trước mỗi lần khởi động dịch vụ |
| **Gia cố tiến trình** | systemd: tài khoản riêng, `ProtectSystem=strict`, `NoNewPrivileges`, `UMask=0077`; tệp khóa 600 / thư mục 700 | `deploy/atbm.service`, `be/crypto/key_manager.py` | `test_private_keys_are_owner_only`; `preflight.py` |
| **Không viết cứng bí mật** | `.env`, khóa, CSDL nằm ngoài git; mật khẩu trong test sinh ngẫu nhiên mỗi lần chạy | `.gitignore`, `backend/tests/credentials.py` | GitGuardian quét mỗi pull request |

---

## 7. Giới hạn đã biết (nói rõ khi bảo vệ)

1. **Siêu dữ liệu mạng:** mật mã không che được việc mạng Wi-Fi công ty ghi lại *máy nào* kết nối máy chủ *lúc nào*. Giảm thiểu: khuyên nộp qua 4G (hướng dẫn sử dụng), cổng quản trị chỉ mạng nội bộ. Hướng phát triển: kênh ẩn danh qua Tor.
2. **Khóa trên cùng máy chủ:** khóa riêng Ban Thanh tra và các KEK (mô phỏng KMS) là tệp trên máy chủ — người có toàn quyền máy chủ vẫn lấy được. Giảm thiểu: máy chủ đặt tại tổ chức, mã hóa ổ đĩa, SSH chỉ bằng khóa. Hướng phát triển: HSM / KMS, mỗi Thanh tra giữ khóa riêng.
3. **Đổi CA gốc của Let's Encrypt:** khi Let's Encrypt chuyển sang CA gốc mới phải build lại app với pin mới trước thời điểm đổi (pin tự hết hạn sau 1 năm để không khóa chết app) — xem [deploy.md](deploy.md) mục 6.
4. **Tố giác chỉ lưu trên một máy:** đổi máy / gỡ app thì không theo dõi được hồ sơ cũ — đánh đổi có chủ đích để không có bản sao nào ngoài điện thoại.
