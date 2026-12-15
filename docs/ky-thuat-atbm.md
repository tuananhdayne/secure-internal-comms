# Kỹ thuật An toàn Bảo mật áp dụng trong hệ thống

Mỗi kỹ thuật được trình bày theo cùng một khung:

- **Nếu không áp dụng** — mối đe dọa cụ thể: ai tấn công, làm được gì, hậu quả ra sao.
- **Áp dụng ở** — chức năng nào của hệ thống dùng kỹ thuật này.
- **Mã nguồn** — file thực hiện.
- **Kiểm chứng** — test tự động hoặc cách thử chứng minh kỹ thuật hoạt động.

Đường dẫn mã viết tắt: `be/` = `backend/app/`, `and/` = `android/app/src/main/kotlin/com/atbm/app/`.
Chứng minh toán học chữ ký mù và tính không liên kết: [security-whitepaper.md](security-whitepaper.md).
Định dạng gói tin: [protocol.md](protocol.md). Câu hỏi phản biện: [demo-defense-guide.md](demo-defense-guide.md).

---

## Mục lục: kỹ thuật → mối đe dọa được chống

| # | Kỹ thuật | Chống mối đe dọa |
|---|---|---|
| 1.1 | Chữ ký mù RSA (RFC 9474) | Người ngoài gửi tố giác giả / spam; máy chủ biết ai gửi tố giác |
| 1.2 | Băm toàn vẹn SHA-256 trong thông điệp ký | Tráo nội dung hoặc tệp bằng chứng sau khi gửi |
| 1.3 | Mã hóa ECIES từ điện thoại | Quản trị viên / kẻ chiếm máy chủ đọc nội dung tố giác |
| 1.4 | Chữ ký số ECDSA trên tin nhắn | Giả danh Ban Thanh tra để dụ người tố giác khai danh tính; giả danh người tố giác |
| 1.5 | Mã hóa phong bì tệp bằng chứng | Lấy cắp ổ đĩa / bản sao lưu để xem ảnh, video bằng chứng |
| 1.6 | AEAD có AAD + DEK/KEK cho tin nhắn | Đọc tin nhắn từ bản sao CSDL; chép bản mã sang tin khác |
| 1.7 | Khóa chia đôi cho danh tính ẩn danh | Một người (hoặc một vai trò) tự ý lật mặt người đăng ẩn danh |
| 1.8 | bcrypt cho mật khẩu | Lộ CSDL → lộ mật khẩu mọi nhân viên |
| 1.9 | PBKDF2 cho mã khẩn cấp | Đọc được mã khẩn cấp từ bộ nhớ máy |
| 1.10 | JWT ngắn hạn có thể thu hồi | Token bị lộ dùng được mãi, kể cả sau khi đổi mật khẩu |
| 2.1 | Hai cụm dữ liệu tách biệt | Truy vấn CSDL nối thẳng hồ sơ tố giác với tài khoản |
| 2.2 | Hạn mức không dấu thời gian, trừ lượt nguyên tử | Ghép giờ xin chữ ký với giờ nộp hồ sơ; vượt hạn mức bằng yêu cầu đồng thời |
| 2.3 | Làm tròn thời gian nhận hồ sơ | Như trên, qua thời điểm lưu hồ sơ |
| 2.4 | Trễ ngẫu nhiên + kết nối TLS riêng | Ghép hai yêu cầu liên tiếp trên mạng / log |
| 2.5 | Không lưu, không chuyển IP | Log máy chủ / proxy cho biết máy nào gửi tố giác |
| 2.6 | Mã hồ sơ ngẫu nhiên 128 bit | Đoán mã để đọc hồ sơ của người khác |
| 2.7 | Nhật ký không ghi người đăng ẩn danh | Nhật ký thao tác làm lộ danh tính ẩn danh |
| 3.1 | SQLCipher + Android Keystore | Mất / bị lấy điện thoại → lộ danh sách tố giác |
| 3.2 | Xóa nhanh dữ liệu (crypto-shredding) | Bị ép mở máy cho xem tố giác |
| 3.3 | Tẩy siêu dữ liệu ảnh | GPS / thông tin máy trong ảnh lộ người chụp |
| 3.4 | Tẩy siêu dữ liệu video, ghi âm | Tọa độ, tên máy, giờ quay trong video lộ người quay |
| 3.5 | FLAG_SECURE | Ứng dụng độc / người khác chụp, quay màn hình |
| 3.6 | Tắt tự điền (Autofill) | Dịch vụ tự điền đọc nội dung tố giác, mật khẩu |
| 3.7 | Watermark động | Chụp màn hình bằng máy khác để tuồn tài liệu nội bộ mà không truy được |
| 3.8 | Thông báo trung tính | Người nhìn màn hình khóa biết chủ máy là người tố giác |
| 3.9 | Chặn sao lưu & chuyển máy | Kho tố giác bị chép lên đám mây / sang máy khác |
| 3.10 | Không giữ bản sao tạm bằng chứng | Bản sao ảnh, video còn sót trong bộ nhớ đệm |
| 4.1 | Chỉ HTTPS | Nghe lén, sửa dữ liệu trên đường truyền |
| 4.2 | CA nội bộ cho bản dev | Proxy chặn bắt (Burp, mitmproxy) đọc lưu lượng khi thử nghiệm |
| 4.3 | Ghim chứng chỉ (bản release) | CA giả / CA do MDM cài vào máy chặn đọc TLS |
| 4.4 | TLS 1.2/1.3 + HSTS | Hạ cấp giao thức, ép về HTTP |
| 5.1 | RBAC một nguồn duy nhất | Route bị quên kiểm tra quyền / kiểm tra không thống nhất |
| 5.2 | Đặc quyền tối thiểu | Một tài khoản bị chiếm → kẻ tấn công có quá nhiều quyền |
| 5.3 | Biết khi cần biết | Quản trị viên, lãnh đạo đọc nội dung tố giác về chính mình |
| 5.4 | Tách bạch nhiệm vụ | Quản trị viên tự cấp quyền Thanh tra cho mình để đọc tố giác |
| 5.5 | Kiểm soát kép mở danh tính | Một vai trò đơn phương lật mặt người ẩn danh |
| 5.6 | Phân quyền theo đối tượng | Có đúng vai trò nhưng truy cập dữ liệu không phải của mình |
| 5.7 | Chống dò mật khẩu, thời gian đăng nhập như nhau | Thử mật khẩu hàng loạt; dò mã nhân viên có tồn tại qua thời gian phản hồi |
| 5.8 | Mật khẩu tạm 72 giờ | Người cấp tài khoản biết và dùng mật khẩu của nhân viên |
| 5.9 | Chính sách mật khẩu | Mật khẩu yếu bị đoán |
| 5.10 | Cổng quản trị chỉ mạng nội bộ | Tấn công cổng quản trị và API giải mã từ Internet |
| 6.1 | Header bảo mật | Clickjacking, đoán sai kiểu tệp, lộ địa chỉ qua Referer |
| 6.2 | CSP sandbox cho tệp bằng chứng | Tệp bằng chứng độc hại chạy script trong phiên của Thanh tra |
| 6.3 | Không phục vụ tĩnh `/uploads` | Tải bằng chứng bằng đường dẫn trực tiếp, không qua kiểm tra quyền |
| 6.4 | Giới hạn kích thước, số tệp; kiểm chữ ký trước khi xử lý tệp | Làm đầy ổ đĩa / treo máy chủ bằng tệp lớn, kể cả khi không có chữ ký hợp lệ |
| 6.4b | Giới hạn tần suất nội dung có tên | Spam bình luận / tin nhắn / bài, tràn thông báo |
| 6.5 | Thông báo web theo mã cố định | Link giả mạo hiện thông báo lừa đảo trên trang quản trị |
| 6.6 | Nhật ký thao tác | Người có đặc quyền lạm quyền mà không để lại dấu vết |
| 6.7 | Kiểm tra cấu hình trước khi chạy | Triển khai với khóa mặc định, tài khoản demo, tài liệu API mở |
| 6.8 | Gia cố tiến trình & quyền tệp khóa | Lỗ hổng trong ứng dụng → chiếm cả máy chủ, đọc tệp khóa |
| 6.9 | Không viết cứng bí mật | Bí mật lộ lên GitHub |

---

## 1. Mật mã học

### 1.1. Chữ ký mù RSA (RFC 9474, RSABSSA-SHA384-PSS-Deterministic, khóa 2048 bit)
- **Nếu không áp dụng:** có hai lựa chọn tệ. (a) Cho gửi tố giác không cần xác thực → người ngoài, đối thủ, bot gửi hàng loạt tố giác giả làm ngập Ban Thanh tra. (b) Bắt đăng nhập khi gửi → máy chủ (và ai đọc được CSDL) biết chính xác ai gửi tố giác nào; người tố giác bị trả thù, không ai dám tố giác.
- **Áp dụng ở:** gửi tố giác. Nhân viên đã đăng nhập xin Ban Thanh tra ký "mù" (không thấy nội dung) → bóc mù → nộp hồ sơ ở kênh ẩn danh kèm chữ ký. Máy chủ chỉ nhận hồ sơ có chữ ký hợp lệ nhưng không liên kết được chữ ký với lần xin ký.
- **Mã nguồn:** `be/crypto/blind_signature.py`, `be/api/v1/compliance.py` (`/blind-sign`), `be/api/v1/anonymous.py`, `and/domain/crypto/RsaBlindClient.kt`.
- **Kiểm chứng:** `run_security_tests.py` kịch bản 1 (chữ ký ngẫu nhiên / chữ ký từ khóa khác → HTTP 400); `test_protocol_vectors.py` và `ProtocolVectorsTest.kt` dùng chung bộ vector `protocol/test_vectors.json`.

### 1.2. Băm toàn vẹn SHA-256 nhúng vào thông điệp được ký
- **Nếu không áp dụng:** Quản trị viên có quyền root (hoặc kẻ chiếm máy chủ) sửa mô tả, tráo ảnh bằng chứng sau khi hồ sơ đã nộp — làm sai lệch hoặc vô hiệu hóa tố giác mà không ai phát hiện.
- **Áp dụng ở:** gửi tố giác. Băm của tiêu đề, mô tả và từng tệp bằng chứng nằm trong thông điệp được ký mù; sửa 1 byte là chữ ký không còn khớp.
- **Mã nguồn:** `and/domain/submission/WhistleblowerSubmission.kt`, `be/services/evidence.py`.
- **Tách trường rõ ràng:** thông điệp nối các trường bằng `|`; máy chủ từ chối trường chứa `|` để một chuỗi byte không thể ứng với hai cách tách trường khác nhau.
- **Kiểm chứng:** kịch bản 3 (đổi 1 byte tệp hoặc sửa mô tả → HTTP 400; hồ sơ nguyên vẹn → 201); `test_signed_fields_containing_separator_are_rejected`.

### 1.3. ECIES (ECDH P-256 + HKDF-SHA256 + AES-256-GCM)
- **Nếu không áp dụng:** nội dung tố giác nằm dạng rõ trong CSDL → Quản trị viên, người sao lưu, kẻ chiếm máy chủ đọc được — kể cả khi tố giác nói về chính họ.
- **Áp dụng ở:** mã hóa nội dung tố giác ngay trên điện thoại tới khóa công khai Ban Thanh tra (máy chủ chỉ chuyển tiếp bản mã); kênh trao đổi hai chiều giữa Thanh tra và người tố giác.
- **Mã nguồn:** `be/crypto/ecies.py`, `and/domain/crypto/EciesHelper.kt`.
- **Kiểm chứng:** `test_ecies.py`, `CryptoUnitTest.testEciesRoundtrip`.

### 1.4. Chữ ký số ECDSA P-256 trên tin nhắn
- **Nếu không áp dụng:** kẻ ghi được vào CSDL chèn tin nhắn mạo danh "Ban Thanh tra" yêu cầu người tố giác cung cấp họ tên, số điện thoại → lật mặt người tố giác. Ngược lại, kẻ biết mã hồ sơ có thể gửi tin mạo danh người tố giác.
- **Áp dụng ở:** (a) tin của người tố giác ký bằng khóa riêng của hồ sơ, máy chủ kiểm tra khớp khóa công khai ban đầu và chặn gửi lại; (b) phản hồi của Thanh tra ký bằng khóa Ban Thanh tra, app ẩn tin có chữ ký sai.
- **Mã nguồn:** `be/services/case_crypto.py`, `be/api/v1/anonymous.py`, `and/ui/screens/VaultScreen.kt`.
- **Kiểm chứng:** `test_officer_reply_is_signed_and_forgery_detectable`, `test_replayed_whistleblower_message_is_rejected`, `test_malleated_signature_replay_is_rejected`, `CryptoUnitTest.testEcdsaMessageSigning`.

### 1.5. Mã hóa phong bì (envelope) AES-256-GCM cho tệp bằng chứng
- **Nếu không áp dụng:** ai lấy được ổ đĩa, bản sao lưu hoặc thư mục `uploads/` mở xem được ảnh, video, ghi âm bằng chứng — và tên tệp gốc (thường chứa ngày giờ, tên người).
- **Áp dụng ở:** lưu tệp bằng chứng. Mỗi tệp một khóa AES ngẫu nhiên; khóa này bọc ECIES tới Ban Thanh tra; trên đĩa chỉ có `<uuid>.enc`, cả tên tệp gốc cũng mã hóa.
- **Mã nguồn:** `be/services/evidence.py`.
- **Kiểm chứng:** `test_multimedia_evidence.py`.

### 1.6. AEAD có AAD + khóa dữ liệu / khóa bọc (DEK/KEK) cho tin nhắn trò chuyện
- **Nếu không áp dụng:** bản sao CSDL lộ toàn bộ tin nhắn nội bộ; kẻ ghi được CSDL có thể chép bản mã của tin này sang tin khác (đổi người gửi, đổi cuộc trò chuyện) mà không bị phát hiện.
- **Áp dụng ở:** trò chuyện riêng và nhóm, tệp đính kèm. Mỗi tin một DEK (AES-256-GCM); AAD gắn bản mã với đúng cuộc trò chuyện và tin nhắn; DEK bọc bằng KEK lưu ngoài CSDL.
- **Mã nguồn:** `be/crypto/chat_vault.py`.
- **Kiểm chứng:** `test_chat_api.py`, `test_attachment_is_encrypted_on_disk_and_downloads_intact`.

### 1.7. Khóa chia đôi (2-of-2) cho danh tính người đăng ẩn danh
- **Nếu không áp dụng:** danh tính người đăng bài / nhắn tin ẩn danh lưu thẳng trong CSDL → Quản trị viên hoặc một lãnh đạo tự ý tra ra người đăng, biến "ẩn danh" thành hình thức.
- **Áp dụng ở:** bài đăng và tin nhắn nhóm ẩn danh. Danh tính được mã hóa bằng khóa chia hai phần, mỗi phần bọc bằng KEK của một vai trò; chỉ khi nội dung bị báo cáo **và cả Ban Giám đốc lẫn Ban Thanh tra** đồng ý (có lý do, ghi nhật ký) mới ghép được khóa.
- **Mã nguồn:** `be/crypto/chat_vault.py`, `be/services/posts.py`, `be/services/chat.py`, `be/services/anonymity.py`.
- **Kiểm chứng:** `test_posts_api.py`, `test_chat_api.py`.

### 1.8. bcrypt cho mật khẩu tài khoản
- **Nếu không áp dụng:** lộ CSDL (sao lưu thất lạc, SQL injection) → lộ mật khẩu mọi nhân viên, kể cả mật khẩu họ dùng lại ở dịch vụ khác. Băm nhanh (MD5, SHA) không muối cũng bị bẻ hàng loạt bằng bảng tra.
- **Áp dụng ở:** mọi tài khoản; chỉ lưu bản băm bcrypt có muối.
- **Mã nguồn:** `be/core/security.py`.
- **Kiểm chứng:** `test_auth_api.py`.

### 1.9. PBKDF2-HMAC-SHA256 (120.000 vòng, muối 16 byte) cho mã khẩn cấp
- **Nếu không áp dụng:** người lấy được bộ nhớ app đọc thẳng mã khẩn cấp, hoặc thử hết 10⁶–10⁸ tổ hợp trong chớp mắt.
- **Áp dụng ở:** mã xóa nhanh dữ liệu trên điện thoại; chỉ lưu băm, so sánh thời gian hằng.
- **Mã nguồn:** `and/data/security/EmergencyCode.kt`.
- **Kiểm chứng:** xem mã (chưa có unit test riêng).

### 1.10. JWT HS256 hạn 15 phút, có `token_version`
- **Nếu không áp dụng:** token bị lộ (máy bị nhiễm mã độc, mượn máy) dùng được lâu dài; đổi mật khẩu xong kẻ gian vẫn đăng nhập bằng token cũ.
- **Áp dụng ở:** phiên đăng nhập app và web. Đổi / đặt lại mật khẩu → tăng `token_version` → mọi token cũ mất hiệu lực ngay. Khóa ký mặc định / công khai bị thay bằng khóa ngẫu nhiên.
- **Mã nguồn:** `be/core/security.py`, `be/api/deps.py`, `be/services/passwords.py`, `be/core/config.py`.
- **Kiểm chứng:** `test_changing_password_revokes_old_tokens`, `test_public_jwt_secrets_cannot_forge_tokens`, `test_default_jwt_secret_is_replaced`.

---

## 2. Ẩn danh & chống liên kết

### 2.1. Hai cụm dữ liệu tách biệt
- **Nếu không áp dụng:** hồ sơ tố giác có cột `user_id` hoặc khóa ngoại tới bảng tài khoản → một câu truy vấn là biết ai gửi.
- **Áp dụng ở:** CSDL. Cụm 1 (định danh: tài khoản, bảng tin) và Cụm 2 (ẩn danh: hồ sơ, tin nhắn tố giác) không có cột hay khóa nào nối với nhau (hai nhóm bảng trong cùng tệp `app.db`).
- **Mã nguồn:** `be/models/identified.py`, `be/models/anonymous.py`.
- **Kiểm chứng:** kịch bản 2; `test_anonymous_models.py`.

### 2.2. Hạn mức xin chữ ký không lưu thời điểm
- **Nếu không áp dụng:** không hạn mức → một nhân viên xin chữ ký vô hạn để spam; hạn mức có lưu giờ xin → ghép giờ xin ký (biết người) với giờ nộp hồ sơ (biết hồ sơ) là lộ người gửi.
- **Nếu trừ lượt không nguyên tử:** gửi nhiều yêu cầu **cùng lúc** thì các yêu cầu cùng đọc thấy số lượt cũ và cùng được duyệt — red team 12/2026 lấy được 15 chữ ký trong một tuần (hạn mức 5) bằng 20 yêu cầu đồng thời.
- **Áp dụng ở:** tối đa 5 lần xin chữ ký mù / tuần / nhân viên; bảng hạn mức chỉ có bộ đếm. Trừ lượt bằng **một câu lệnh nguyên tử** (`UPDATE … SET n = n + 1 WHERE n < 5`), dùng chung cho hạn mức đăng ẩn danh 5/ngày; yêu cầu sai định dạng không mất lượt.
- **Mã nguồn:** `be/services/quota.py` (`consume_quota`), `be/api/v1/compliance.py`, `be/services/anonymity.py`, `be/core/config.py` (`WEEKLY_BLIND_SIGN_QUOTA`).
- **Kiểm chứng:** kịch bản 2; `test_blind_sign_quota_holds_under_concurrent_requests`, `test_anonymous_post_quota_holds_under_concurrent_requests` (gửi đồng thời thật bằng nhiều luồng).

### 2.3. Làm tròn thời gian nhận hồ sơ (time-bucketing)
- **Nếu không áp dụng:** thời điểm nhận hồ sơ chính xác tới giây cho phép đối chiếu với log đăng nhập / log mạng để thu hẹp người gửi.
- **Áp dụng ở:** hồ sơ chỉ lưu thời điểm tới giờ chẵn; trang Thanh tra hiển thị thời gian đã làm tròn.
- **Mã nguồn:** `be/models/anonymous.py` (`created_bucket`).
- **Kiểm chứng:** kịch bản 2.

### 2.4. Trễ ngẫu nhiên 20–60 giây + kết nối TLS riêng cho luồng ẩn danh
- **Nếu không áp dụng:** yêu cầu xin chữ ký (có JWT) và yêu cầu nộp hồ sơ đến liền nhau, cùng một kết nối → người xem log mạng ghép được hai yêu cầu.
- **Áp dụng ở:** gửi tố giác: app chờ ngẫu nhiên trước khi nộp; luồng ẩn danh dùng kết nối và phiên TLS riêng, không mang token.
- **Mã nguồn:** `and/domain/submission/WhistleblowerSubmission.kt`, `and/data/api/NetworkClient.kt`.
- **Kiểm chứng:** xem mã; whitepaper mục 4.

### 2.5. Không lưu, không chuyển địa chỉ IP
- **Nếu không áp dụng:** access log của máy chủ / proxy ghi IP + thời điểm của mọi lần nộp tố giác → tra ngược ra máy, ra người.
- **Áp dụng ở:** route ẩn danh: middleware xóa mọi header chứa IP; log ứng dụng không ghi IP; uvicorn tắt access log; Caddy không bật log và không chuyển `X-Forwarded-For` vào ứng dụng.
- **Mã nguồn:** `be/core/middleware.py`, `be/core/logging.py`, `deploy/Caddyfile`, `deploy/atbm.service`.
- **Kiểm chứng:** `test_anonymous_requests_are_not_access_logged`, `test_uvicorn_access_log_is_disabled`; Caddy chạy thử (ứng dụng nhận IP rỗng).

### 2.6. Mã hồ sơ ngẫu nhiên 128 bit
- **Nếu không áp dụng:** mã hồ sơ tăng dần / ngắn → đoán được mã để đọc trạng thái, tin nhắn của hồ sơ người khác.
- **Áp dụng ở:** người tố giác theo dõi hồ sơ không cần đăng nhập; máy chủ từ chối mã yếu / sai định dạng; Thanh tra chỉ thấy mã rút gọn.
- **Mã nguồn:** `and/domain/submission/WhistleblowerSubmission.kt`, `be/api/v1/anonymous.py`.
- **Kiểm chứng:** `test_weak_or_malformed_case_token_rejected`, `test_case_code_matches_mobile_rule`.

### 2.7. Nhật ký không ghi người đăng ẩn danh
- **Nếu không áp dụng:** nhật ký thao tác ghi "NV001 đăng bài #12" → bài #12 dù hiển thị ẩn danh vẫn lộ người đăng cho ai xem nhật ký.
- **Áp dụng ở:** đăng bài / nhắn tin ẩn danh không tạo dòng nhật ký có tên; hoạt động thường ngày của nhân viên trên app không ghi nhật ký.
- **Mã nguồn:** `be/api/admin_web.py`, `be/services/audit.py`.
- **Kiểm chứng:** `test_audit_log.py` (`test_employee_app_activity_not_logged`).

---

## 3. Bảo vệ dữ liệu trên điện thoại

### 3.1. SQLCipher + Android Keystore
- **Nếu không áp dụng:** điện thoại bị mất, bị mượn, bị trích xuất dữ liệu → đọc được danh sách tố giác đã gửi và khóa đọc phản hồi.
- **Áp dụng ở:** kho "Tố giác của tôi" là CSDL mã hóa SQLCipher; khóa 32 byte ngẫu nhiên riêng từng máy, bọc bằng khóa AES-256-GCM nằm trong Keystore (không trích xuất được). Kho chứa: mã hồ sơ, chuyên mục, tiêu đề, **mô tả đã gửi**, khóa riêng của hồ sơ, trạng thái, và **bản sao các tin người tố giác đã gửi** (tin mã hóa tới khóa Ban Thanh tra nên chính người gửi không giải mã lại được — giữ bản sao để đọc lại khi trao đổi nhiều lượt). Tin của Ban Thanh tra không lưu: mỗi lần mở tải bản mã về và giải mã lại. Máy chủ chỉ có bản mã.
- **Mã nguồn:** `and/data/db/SecureVaultDatabase.kt`, `and/data/db/VaultKey.kt`.
- **Kiểm chứng:** thử trên máy.

### 3.2. Xóa nhanh dữ liệu (crypto-shredding + ghi đè)
- **Nếu không áp dụng:** bị ép buộc mở máy (bởi người bị tố giác, cấp trên) thì không có cách nào giấu bằng chứng mình đã tố giác.
- **Áp dụng ở:** nhập mã khẩn cấp → hủy khóa Keystore trước (dữ liệu không giải mã được nữa dù còn bản sao tệp), ghi đè ngẫu nhiên rồi xóa tệp CSDL, gỡ thông báo; app về màn đăng nhập, không hiện dấu hiệu đã xóa.
- **Mã nguồn:** `and/data/db/SecureVaultDatabase.kt` (`emergencyWipe`), `and/ui/screens/VaultScreen.kt`.
- **Kiểm chứng:** kịch bản 5; thử trên máy ảo.

### 3.3. Tẩy siêu dữ liệu ảnh
- **Nếu không áp dụng:** ảnh chụp bằng điện thoại chứa tọa độ GPS, hãng / số hiệu máy, giờ chụp → Thanh tra (hoặc người lấy được tệp) biết người chụp đứng ở đâu, dùng máy gì.
- **Áp dụng ở:** đính kèm ảnh: giải mã thành điểm ảnh rồi nén lại tệp mới (mất toàn bộ EXIF); máy chủ tẩy thêm lần nữa.
- **Mã nguồn:** `and/domain/crypto/MetadataSanitizer.kt`, `be/crypto/sanitizer.py`.
- **Kiểm chứng:** kịch bản 4.

### 3.4. Tẩy siêu dữ liệu video, ghi âm
- **Nếu không áp dụng:** video chứa tọa độ, tên máy, thời điểm quay; tên tệp gốc (`VID_20261208_101530.mp4`) lộ giờ quay.
- **Áp dụng ở:** chép luồng sang MP4 mới, xóa thời điểm và hộp metadata; không làm sạch được thì **từ chối gửi**; tên tệp đổi thành `tep_<n>`.
- **Mã nguồn:** `and/domain/crypto/MediaSanitizer.kt`, `and/domain/crypto/Mp4Scrubber.kt`.
- **Kiểm chứng:** `Mp4ScrubberTest.kt`.

### 3.5. FLAG_SECURE (bản release)
- **Nếu không áp dụng:** ứng dụng độc quay màn hình, hoặc ảnh xem trước trong danh sách app gần đây lộ nội dung tố giác cho người cầm máy.
- **Áp dụng ở:** toàn bộ app bản release: chặn chụp, quay màn hình và ảnh xem trước.
- **Mã nguồn:** `and/MainActivity.kt`.
- **Kiểm chứng:** thử trên máy (ảnh chụp màn hình bị đen).

### 3.6. Tắt tự điền (Autofill)
- **Nếu không áp dụng:** dịch vụ tự điền / quản lý mật khẩu của hãng điện thoại (có thể đồng bộ lên đám mây) đọc và lưu nội dung các ô nhập — gồm cả nội dung tố giác.
- **Áp dụng ở:** toàn bộ cửa sổ app.
- **Mã nguồn:** `and/MainActivity.kt`.
- **Kiểm chứng:** xem mã.

### 3.7. Watermark động
- **Nếu không áp dụng:** nhân viên dùng máy khác chụp lại màn hình bảng tin / trò chuyện để tuồn tài liệu nội bộ ra ngoài mà không truy được ai làm lộ.
- **Áp dụng ở:** bảng tin, trò chuyện: chữ chìm mã nhân viên + thời gian.
- **Mã nguồn:** `and/ui/components/DynamicWatermark.kt`.
- **Kiểm chứng:** thử trên máy.

### 3.8. Thông báo trung tính
- **Nếu không áp dụng:** thông báo "Tố giác #984047 có cập nhật mới — Ban Thanh tra đã gửi tin nhắn" hiện trên màn hình khóa → ai liếc điện thoại cũng biết chủ máy là người tố giác; mã `#984047` trùng mã trên cổng web → người có quyền xem hồ sơ ghép được người với hồ sơ.
- **Áp dụng ở:** khi Thanh tra phản hồi: chỉ một thông báo "Cổng Nội Bộ — Bạn có thông báo mới", không mã hồ sơ, ẩn hoàn toàn trên màn hình khóa (`VISIBILITY_SECRET`), không bật pop-up.
- **Lưu ý Android 13+:** app phải **xin quyền gửi thông báo** lúc chạy (xin khi vào bảng tin) — trước 12/2026 app không xin nên trên máy thật thông báo không bao giờ hiện. Nhắc trong app (thẻ xanh trên bảng tin) cũng trung tính: "Có N cập nhật mới trong mục Hồ sơ".
- **Mã nguồn:** `and/domain/notification/CaseNotificationManager.kt`, `and/MainActivity.kt` (`RequestNotificationPermissionOnce`).
- **Kiểm chứng:** `NeutralNotificationTest.kt`; thử trên máy ảo có PIN và trên máy thật Samsung SM-X710 (Android 16).

### 3.9. Chặn sao lưu & chuyển máy
- **Nếu không áp dụng:** Android sao lưu dữ liệu app lên đám mây, hoặc chép sang máy mới khi chuyển máy (Android 12+ vẫn chuyển máy dù `allowBackup=false`) → kho tố giác tồn tại ở nơi người dùng không kiểm soát.
- **Áp dụng ở:** `allowBackup=false` + `dataExtractionRules` + `fullBackupContent` loại trừ mọi dữ liệu.
- **Mã nguồn:** `android/app/src/main/AndroidManifest.xml`, `res/xml/backup_rules.xml`, `res/xml/data_extraction_rules.xml`.
- **Kiểm chứng:** kiểm tra trong APK.

### 3.10. Không giữ bản sao tạm của bằng chứng
- **Nếu không áp dụng:** bản sao ảnh, video đã tẩy còn nằm trong bộ nhớ đệm của app sau khi gửi.
- **Áp dụng ở:** xóa bản sao tạm sau khi gửi và mỗi lần mở app.
- **Mã nguồn:** `and/MainActivity.kt`, `and/domain/submission/WhistleblowerSubmission.kt`.
- **Kiểm chứng:** xem mã.

---

## 4. Kênh truyền

### 4.1. Chỉ HTTPS, cấm HTTP thường
- **Nếu không áp dụng:** ai cùng mạng Wi-Fi (hoặc nhà mạng) đọc được mật khẩu, token, nội dung bảng tin; sửa được dữ liệu trên đường đi.
- **Áp dụng ở:** toàn bộ app; ô nhập địa chỉ máy chủ chỉ nhận `https://`.
- **Mã nguồn:** `android/app/src/main/res/xml/network_security_config.xml`, `and/data/api/ServerAddress.kt`.
- **Kiểm chứng:** `ServerAddressTest.kt`.

### 4.2. CA nội bộ cho bản dev
- **Nếu không áp dụng:** khi thử nghiệm phải tắt kiểm tra chứng chỉ → proxy chặn bắt (Burp, mitmproxy) đọc được toàn bộ lưu lượng, và thói quen "tắt kiểm tra" dễ lọt vào bản thật.
- **Áp dụng ở:** bản dev chỉ tin CA "ATBM Dev Root CA" với máy chủ dev.
- **Mã nguồn:** `backend/scripts/gen_dev_certs.py`, `network_security_config.xml`.
- **Kiểm chứng:** xem mã.

### 4.3. Ghim chứng chỉ (bản release)
- **Nếu không áp dụng:** một CA bị lừa cấp chứng chỉ giả, hoặc CA do phần mềm quản lý thiết bị (MDM) của tổ chức cài vào máy → chặn đọc được lưu lượng tố giác dù vẫn là HTTPS.
- **Áp dụng ở:** bản release chỉ chấp nhận chuỗi chứng chỉ đi qua ISRG Root X1 / X2 (Let's Encrypt); pin tự hết hạn sau 1 năm để không khóa chết app.
- **Mã nguồn:** `android/app/build.gradle.kts` (sinh `pin-set` khi build release).
- **Kiểm chứng:** kiểm tra cấu hình trong APK release.

### 4.4. TLS 1.2/1.3 + HSTS
- **Nếu không áp dụng:** hạ cấp xuống giao thức cũ có lỗ hổng, hoặc ép trình duyệt về HTTP (SSL stripping) trên cổng web.
- **Áp dụng ở:** máy chủ thật sau Caddy; header HSTS khi chạy HTTPS.
- **Mã nguồn:** `deploy/Caddyfile`, `be/core/middleware.py`.
- **Kiểm chứng:** `caddy validate`.

---

## 5. Phân quyền (kiểm soát truy cập) & xác thực

### 5.1. RBAC — phân quyền theo vai trò, một nguồn duy nhất
- **Nếu không áp dụng:** mỗi route tự so vai trò theo kiểu riêng → có route bị quên kiểm tra, có route kiểm tra sai; khó rà soát ai được làm gì.
- **Áp dụng ở:** mọi route API và web: 4 vai trò × 13 quyền khai báo duy nhất ở một nơi, kiểm tra bằng `require_permission` / `has_permission`; vai trò lạ không có quyền nào (từ chối mặc định); máy chủ luôn kiểm tra lại — ẩn nút trên giao diện chỉ để tiện dùng.
- **Mã nguồn:** `be/core/permissions.py`, `be/api/deps.py`.
- **Kiểm chứng:** `test_permissions.py` kiểm thử **từng ô** của ma trận dưới đây.

**Ma trận quyền** (đúng `ROLE_PERMISSIONS`; bảng cho người dùng: [user-manual.md](user-manual.md) mục 0):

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

### 5.2. Đặc quyền tối thiểu (least privilege)
- **Nếu không áp dụng:** một tài khoản bị chiếm (lộ mật khẩu, bị lừa) cho kẻ tấn công quyền vượt xa công việc của chủ tài khoản — ví dụ tài khoản Quản trị viên bị chiếm mà đọc được cả tố giác.
- **Áp dụng ở:** ma trận trên: Quản trị viên không dùng app, không gửi tố giác, không đọc tố giác; Ban Giám đốc chỉ thấy *số lượng* hồ sơ.
- **Mã nguồn:** `be/core/permissions.py`.
- **Kiểm chứng:** `test_permissions.py`, `test_system_admin_forbidden_from_compliance_cases`.

### 5.3. Biết khi cần biết (need-to-know)
- **Nếu không áp dụng:** lãnh đạo hoặc Quản trị viên — có thể chính là người bị tố giác — đọc được nội dung tố giác, đoán ra người gửi qua chi tiết sự việc, tiêu hủy bằng chứng.
- **Áp dụng ở:** chỉ Ban Thanh tra có `case.manage` (đọc nội dung, tải bằng chứng, trao đổi); Ban Giám đốc chỉ có thống kê.
- **Mã nguồn:** `be/core/permissions.py`, `be/api/v1/officer.py`, `be/api/admin_web.py`.
- **Kiểm chứng:** `test_permissions.py`, `test_evidence_download_requires_case_permission`.

### 5.4. Tách bạch nhiệm vụ (separation of duties)
- **Nếu không áp dụng:** Quản trị viên — người vận hành hệ thống — tự cấp quyền Thanh tra cho mình hoặc người thân tín qua giao diện web để đọc tố giác; hoặc khóa toàn bộ tài khoản Ban Thanh tra để chặn xử lý.
- **Áp dụng ở:** Quản trị viên chỉ quản lý tài khoản Nhân viên & Ban Giám đốc; vai trò Thanh tra / Quản trị chỉ cấp, khóa, đặt lại mật khẩu bằng lệnh trên máy chủ (`manage_roles.py`); thao tác của Thanh tra / Quản trị ghi nhật ký và **Ban Giám đốc** là người xem nhật ký.
- **Mã nguồn:** `be/core/permissions.py` (`WEB_ASSIGNABLE_ROLES`, `PRIVILEGED_ROLES`), `be/api/admin_web.py`, `backend/scripts/manage_roles.py`.
- **Kiểm chứng:** `test_permissions.py`.

### 5.5. Kiểm soát kép mở danh tính (dual control)
- **Nếu không áp dụng:** một người, một vai trò đơn phương "mở danh tính" người đăng ẩn danh — với lý do bất kỳ.
- **Áp dụng ở:** nội dung ẩn danh bị báo cáo chỉ lộ người đăng khi **cả Ban Giám đốc và Ban Thanh tra** cùng đồng ý, mỗi bên ghi lý do; thực thi bằng mật mã (mục 1.7), không chỉ bằng kiểm tra quyền.
- **Mã nguồn:** `be/services/posts.py`, `be/services/chat.py`, `be/crypto/chat_vault.py`.
- **Kiểm chứng:** `test_posts_api.py`, `test_chat_api.py`.

### 5.6. Phân quyền theo đối tượng
- **Nếu không áp dụng:** có đúng vai trò "Nhân viên" là xem / sửa / xóa được dữ liệu của bất kỳ nhân viên nào chỉ bằng cách đổi số trong đường dẫn (lỗi IDOR — Insecure Direct Object Reference).
- **Áp dụng ở:** máy chủ kiểm tra thêm quan hệ giữa người dùng và đối tượng:

| Quy tắc | Mã nguồn | Kiểm chứng |
|---|---|---|
| Chỉ **người đăng** hoặc **Quản trị viên** xóa được bài; bài ẩn danh không lưu người đăng nên chỉ Quản trị viên xóa | `be/models/identified.py` (`can_delete_post`) | `test_officer_cannot_delete_post_of_another_user_from_web`, `test_officer_cannot_create_or_delete_posts_via_web` |
| Bài phòng khác: xem / báo cáo / **xóa** đều trả 404 như không tồn tại (xóa từng trả 403 → dò được bài nào tồn tại) | `be/services/posts.py` (`delete_post`) | `test_delete_does_not_reveal_posts_of_other_departments` |
| Bài gửi cho phòng ban: người phòng khác không thấy, không bình luận, không tải tệp | `be/services/audience.py`, `be/services/posts.py` | `test_department_post_is_hidden_from_other_departments`, `test_outsider_cannot_comment_on_department_post`, `test_outsider_cannot_download_department_attachment` |
| Nhân viên chỉ gửi bài cho phòng mình hoặc toàn công ty; bài ẩn danh không gửi theo phòng ban (tránh thu hẹp người đăng) | `be/services/audience.py` | `test_employee_cannot_target_another_department`, `test_anonymous_post_cannot_target_a_department` |
| Đổi phòng ban có hiệu lực ngay với quyền xem bài | `be/services/departments.py` | `test_department_change_takes_effect_on_post_visibility` |
| Chỉ người đăng, Ban Giám đốc, Quản trị viên xem được ai đã đọc bài | `be/services/read_receipts.py` | `test_employee_cannot_see_who_read_another_post` |
| Chỉ người đăng bài mới đính kèm tệp vào bài | `be/services/posts.py` | `test_only_author_can_attach` |
| Nhóm chat: chỉ thành viên đọc được; rời / bị xóa khỏi nhóm thì mất quyền đọc cả tin lẫn tệp; chỉ chủ nhóm xóa thành viên, ẩn tin; chủ nhóm rời đi thì quyền chuyển cho người khác | `be/services/chat.py` | `test_member_who_left_cannot_read_group`, `test_removed_member_loses_access_to_chat_file`, `test_non_owner_cannot_remove_member`, `test_ownership_moves_when_owner_leaves` |
| Chưa đổi mật khẩu khởi tạo thì mọi chức năng bị chặn | `be/api/deps.py` (`get_current_user`) | `test_features_are_blocked_until_initial_password_is_changed` |

### 5.7. Chống dò mật khẩu
- **Nếu không áp dụng:** kẻ tấn công thử hàng nghìn mật khẩu mỗi phút vào tài khoản Thanh tra (biết trước mã nhân viên) cho tới khi trúng.
- **Nếu thời gian phản hồi khác nhau:** mã có thật mất ~200 ms (chạy bcrypt), mã không có ~3 ms → đo thời gian là lập được danh sách tài khoản thật (vd. tài khoản Thanh tra) để dò mật khẩu hay cố tình làm khóa.
- **Áp dụng ở:** đăng nhập app và web: sai 5 lần → tạm khóa 15 phút; khóa cả khi lần sau nhập đúng. Mã không tồn tại vẫn so bcrypt với một bản băm giả → thời gian như nhau (~203 ms cả hai, đo lại sau khi sửa).
- **Mã nguồn:** `be/services/login_throttle.py`, `be/core/security.py` (`check_login_password`).
- **Kiểm chứng:** `test_login_throttle.py`, `test_login_runs_bcrypt_even_for_unknown_employee_code`.

### 5.8. Mật khẩu tạm (bắt đổi lần đầu, hết hạn 72 giờ)
- **Nếu không áp dụng:** Quản trị viên — người gõ mật khẩu khi tạo tài khoản — biết mật khẩu của nhân viên mãi mãi, đăng nhập thay họ để đọc trò chuyện, đăng bài mạo danh, dùng hết lượt tố giác của họ. Người chạy lệnh đặt lại mật khẩu trên máy chủ cũng vậy.
- **Áp dụng ở:** tài khoản do Quản trị viên tạo trên web, **Quản trị viên đặt lại mật khẩu trên web** (chỉ Nhân viên / Ban Giám đốc), và `manage_roles.py create` / `reset-password`: bắt đổi ở lần đăng nhập đầu (mọi chức năng bị chặn tới khi đổi), mật khẩu tạm hết hạn sau 72 giờ, đặt lại thì thu hồi mọi phiên cũ.
- **Mã nguồn:** `be/services/passwords.py`, `be/api/deps.py`, `be/api/v1/auth.py`, `be/api/admin_web.py`.
- **Kiểm chứng:** `test_temporary_password.py`.

### 5.9. Chính sách mật khẩu
- **Nếu không áp dụng:** nhân viên đặt mật khẩu "123456" hoặc trùng mã nhân viên → đoán được trong vài lần thử.
- **Áp dụng ở:** đổi mật khẩu: ≥ 8 ký tự, có cả chữ và số, khác mật khẩu cũ, không chứa mã nhân viên.
- **Mã nguồn:** `be/services/passwords.py`.
- **Kiểm chứng:** `test_weak_password_is_rejected`.

### 5.10. Cổng quản trị chỉ mạng nội bộ
- **Nếu không áp dụng:** cổng `/admin` và API giải mã hồ sơ của Thanh tra mở ra Internet → mục tiêu dò mật khẩu, khai thác lỗ hổng từ bất kỳ đâu.
- **Áp dụng ở:** từ Internet chỉ mở các API app cần (đăng nhập, bảng tin, chữ ký mù, hồ sơ ẩn danh); `/admin`, `/api/v1/officer/*` và mọi đường dẫn khác trả 404.
- **Mã nguồn:** `deploy/Caddyfile`.
- **Kiểm chứng:** Caddy chạy thử, kể cả các kiểu lách đường dẫn (`../`, `%2e%2e`, `//admin`, `/ADMIN`).

---

## 6. Bảo vệ ứng dụng web & máy chủ

### 6.1. Header bảo mật
- **Nếu không áp dụng:** trang quản trị bị nhúng vào trang giả trong khung ẩn để lừa bấm nút (clickjacking); trình duyệt đoán sai kiểu tệp và chạy nội dung như script; địa chỉ trang nội bộ lộ qua Referer.
- **Áp dụng ở:** mọi phản hồi: `X-Content-Type-Options: nosniff`, `X-Frame-Options: DENY`, `Referrer-Policy: no-referrer`, HSTS khi HTTPS.
- **Mã nguồn:** `be/core/middleware.py`.
- **Kiểm chứng:** `test_admin_pages_send_anti_clickjacking_headers`.

### 6.2. CSP sandbox cho tệp bằng chứng
- **Nếu không áp dụng:** kẻ xấu nộp "bằng chứng" là tệp HTML / SVG chứa script; Thanh tra mở ra → script chạy trong phiên đăng nhập của Thanh tra, đọc và gửi trộm các hồ sơ khác.
- **Áp dụng ở:** tải / xem tệp bằng chứng: `Content-Security-Policy: sandbox; default-src 'none'`; tên tệp và kiểu MIME do người gửi khai được làm sạch.
- **Mã nguồn:** `be/core/middleware.py` (`UPLOADS_CSP`), `be/services/evidence.py`.
- **Kiểm chứng:** `test_uploaded_html_is_served_sandboxed`, `test_malicious_filename_and_mime_are_neutralized`.

### 6.3. Không phục vụ tĩnh thư mục `/uploads`
- **Nếu không áp dụng:** ai biết (hoặc đoán) đường dẫn tệp là tải được bằng chứng, không qua kiểm tra quyền.
- **Áp dụng ở:** tệp bằng chứng và đính kèm chỉ tải qua route có kiểm tra quyền.
- **Mã nguồn:** `be/main.py`, `be/api/admin_web.py`, `be/api/v1/officer.py`.
- **Kiểm chứng:** `test_evidence_download_requires_case_permission`.

### 6.4. Giới hạn kích thước và số tệp
- **Nếu không áp dụng:** gửi liên tục tệp hàng GB làm đầy ổ đĩa, treo máy chủ (từ chối dịch vụ).
- **Áp dụng ở:** nộp bằng chứng tối đa 10 tệp × 50 MB → vượt thì HTTP 413; Caddy giới hạn thêm kích thước yêu cầu. Kênh nộp hồ sơ không cần đăng nhập nên **kiểm chữ ký mù trước** rồi mới mã hóa + ghi tệp xuống đĩa (trước 12/2026 làm ngược lại: người gửi chữ ký giả vẫn khiến máy chủ mã hóa, ghi hàng trăm MB). Không giới hạn được theo IP vì hệ thống cố ý không biết IP người tố giác — đánh đổi có chủ đích.
- **Mã nguồn:** `be/core/config.py`, `be/services/evidence.py` (`prepare_uploads` / `persist_uploads`), `be/api/v1/anonymous.py`, `deploy/Caddyfile`.
- **Kiểm chứng:** `test_oversized_evidence_is_rejected_with_413`, `test_too_many_evidence_files_is_rejected_with_413`, `test_evidence_is_not_encrypted_or_written_when_signature_is_invalid`.

### 6.4b. Giới hạn tần suất nội dung có tên
- **Nếu không áp dụng:** một tài khoản gửi liên tục hàng trăm bình luận / tin nhắn / bài → spam bảng tin, phình CSDL, tràn thông báo của người khác (red team gửi 25 bình luận liên tiếp đều được nhận).
- **Áp dụng ở:** mỗi người tối đa 5 bài, 10 bình luận, 30 tin nhắn mỗi phút → vượt thì HTTP 429. Nội dung ẩn danh không lưu người gửi nên dùng hạn mức theo ngày (mục 2.2).
- **Mã nguồn:** `be/services/quota.py` (`ensure_rate_limit`), `be/services/posts.py`, `be/services/chat.py`.
- **Kiểm chứng:** `test_named_comments_are_rate_limited`, `test_named_posts_are_rate_limited`.

### 6.5. Thông báo trên web theo mã cố định
- **Nếu không áp dụng:** trang hiển thị chữ lấy từ địa chỉ URL → kẻ xấu gửi link `.../admin/users?ok=Hãy gọi số 09xx để xác minh tài khoản`, thông báo lừa đảo hiện ngay trên trang quản trị thật.
- **Áp dụng ở:** toast sau thao tác thành công chỉ lấy chữ từ bảng cố định theo mã (`?ok=post_created`); mã lạ không hiện gì.
- **Mã nguồn:** `be/api/admin_web.py` (`NOTICES`), `frontend/templates/base.html`.
- **Kiểm chứng:** `test_notice_from_url_is_never_reflected`.

### 6.6. Nhật ký thao tác
- **Nếu không áp dụng:** Thanh tra, Quản trị viên lạm quyền (khóa tài khoản, đổi trạng thái hồ sơ, mở danh tính) mà không để lại dấu vết để truy trách nhiệm.
- **Áp dụng ở:** ghi ai làm gì, khi nào (tạo / khóa tài khoản, đổi trạng thái, phản hồi hồ sơ, phê duyệt mở danh tính...) — không ghi nội dung tin nhắn; Ban Giám đốc xem.
- **Mã nguồn:** `be/services/audit.py`.
- **Kiểm chứng:** `test_audit_log.py`.

### 6.7. Kiểm tra cấu hình trước khi chạy (`preflight --strict`)
- **Nếu không áp dụng:** triển khai thật mà quên đổi khóa JWT mặc định (ai cũng giả được token), quên tắt tài khoản demo, để tài liệu API `/docs` mở, tệp khóa ai cũng đọc được.
- **Áp dụng ở:** dịch vụ systemd chạy `preflight --strict` trước mỗi lần khởi động và **từ chối chạy** nếu còn mục chưa đạt.
- **Mã nguồn:** `backend/scripts/preflight.py`, `deploy/atbm.service`.
- **Kiểm chứng:** chạy `./dev.sh preflight`.

### 6.8. Gia cố tiến trình và quyền tệp khóa
- **Nếu không áp dụng:** một lỗ hổng trong ứng dụng cho kẻ tấn công quyền của tiến trình → nếu tiến trình chạy bằng root thì chiếm cả máy chủ; tệp khóa riêng đọc được bởi mọi người dùng trên máy.
- **Áp dụng ở:** systemd chạy bằng tài khoản riêng, `ProtectSystem=strict`, `NoNewPrivileges`, `UMask=0077`; tệp khóa quyền 600, thư mục khóa 700.
- **Mã nguồn:** `deploy/atbm.service`, `be/crypto/key_manager.py`.
- **Kiểm chứng:** `test_private_keys_are_owner_only`; `preflight.py`.

### 6.9. Không viết cứng bí mật
- **Nếu không áp dụng:** khóa, mật khẩu, CSDL lỡ đẩy lên GitHub → ai xem được repo là có.
- **Áp dụng ở:** `.env`, `keys/`, `app.db`, `uploads/` nằm trong `.gitignore`; mật khẩu trong bộ kiểm thử sinh ngẫu nhiên mỗi lần chạy; GitGuardian quét mỗi pull request.
- **Mã nguồn:** `.gitignore`, `backend/tests/credentials.py`.
- **Kiểm chứng:** kiểm tra GitGuardian trên mỗi PR.

---

## 7. Giới hạn đã biết (nói rõ khi bảo vệ)

| Giới hạn | Mối đe dọa còn lại | Giảm thiểu hiện có | Hướng phát triển |
|---|---|---|---|
| Siêu dữ liệu mạng | Mạng Wi-Fi công ty ghi lại *máy nào* kết nối máy chủ *lúc nào* — mật mã không che được | Khuyên nộp qua 4G (hướng dẫn sử dụng); cổng quản trị chỉ mạng nội bộ | Kênh ẩn danh qua Tor |
| Khóa trên cùng máy chủ | Người có toàn quyền máy chủ lấy được khóa Ban Thanh tra và các KEK (mô phỏng KMS bằng tệp) | Máy chủ đặt tại tổ chức, mã hóa ổ đĩa, SSH chỉ bằng khóa, quyền tệp 600 | HSM / KMS; mỗi Thanh tra giữ khóa riêng |
| Đổi CA gốc Let's Encrypt | Pin cũ không khớp → app mất kết nối | Pin tự hết hạn sau 1 năm; hướng dẫn build lại trong [deploy.md](deploy.md) mục 6 | Ghim thêm khóa riêng của máy chủ làm dự phòng |
| Tố giác chỉ lưu trên một máy | Đổi máy / gỡ app thì không theo dõi được hồ sơ cũ | Đánh đổi có chủ đích: không có bản sao nào ngoài điện thoại | Xuất mã khôi phục do người dùng tự giữ |
| Bản sao tin đã gửi trên máy | Ai mở được app trên máy đó đọc được cả tin người tố giác đã gửi (không chỉ tiêu đề) | Kho SQLCipher + Keystore; xóa nhanh dữ liệu khi bị ép mở máy | Khóa riêng mục "Hồ sơ" bằng vân tay / mã PIN |
| Lịch sử nhóm chat | Người mới được thêm vào nhóm đọc được tin nhắn trước khi họ vào (như Zalo, Slack) | Chỉ thành viên thêm người; rời nhóm là mất quyền đọc | Tùy chọn "ẩn lịch sử với thành viên mới" |
| Danh bạ nhân viên | Mọi nhân viên xem được họ tên, mã, phòng ban của nhau (cần để chọn người chat) | Không có số điện thoại, email, vai trò đặc quyền | Chỉ hiện người cùng phòng / tìm theo tên đầy đủ |
| Giới hạn tần suất theo người, không theo IP | Kênh nộp hồ sơ ẩn danh (không đăng nhập) không giới hạn được theo IP — chống ẩn danh | Kiểm chữ ký trước khi xử lý tệp; Caddy giới hạn kích thước; hạn mức chữ ký 5/tuần | Proof-of-work nhẹ trên app trước khi nộp |
