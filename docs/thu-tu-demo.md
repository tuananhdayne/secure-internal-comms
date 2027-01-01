# Thứ Tự Demo Hệ Thống (Cheat Sheet Bảo Vệ Đồ Án)

> **Dự án:** Secure Internal Communications & Whistleblower Engine (ATBM — KMA)  
> **Thời lượng:** ~12–15 phút (cốt lõi) · ~20–25 phút (đầy đủ 100% tính năng)

---

## Tài khoản mẫu dùng khi demo

| Mã nhân viên | Mật khẩu | Vai trò | Môi trường |
|---|---|---|---|
| `NV001`, `NV002` | `employee123` | Nhân viên | App Android |
| `AD001` | `admin123` | Quản trị viên | Web `/admin` |
| `TT001` | `officer123` | Ban Thanh tra | Web `/admin` + App |
| `GD001` | `director123` | Ban Giám đốc | Web `/admin` + App |

---

## Bước 0: Chuẩn bị trước khi bấm giờ

1. **Terminal 1 (chạy máy chủ HTTPS cổng `8443`):**
   ```bash
   ./dev.sh run-https
   ```
2. **Terminal 2 (nếu cắm điện thoại thật qua USB):**
   ```bash
   ./dev.sh apk                     # build lại nếu vừa kéo code giao diện mới
   adb install -r dist/cong-noi-bo.apk
   adb reverse tcp:8443 tcp:8443    # chạy lại mỗi lần rút/cắm lại cáp
   ```
   - Trong App (màn Đăng nhập $\rightarrow$ **Cài đặt kết nối**): nhập `127.0.0.1` (cắm cáp) hoặc `10.0.2.2` (máy ảo) $\rightarrow$ **Kiểm tra** thấy báo `✓`.
   - Chuẩn bị sẵn **1 ảnh có GPS** trên điện thoại.
   - *(Nếu muốn trình diễn chặn chụp màn hình `FLAG_SECURE`, cài bản `dist/cong-noi-bo-demo-release.apk` build bằng `./dev.sh apk-demo 127.0.0.1`).*
3. **Trình duyệt trên laptop:**
   - Mở **1 cửa sổ thường** (để đăng nhập `AD001`, sau đó đổi sang `GD001`).
   - Mở **1 cửa sổ Ẩn danh** (để đăng nhập `TT001`).
   - *Lý do:* các tab trong cùng 1 cửa sổ dùng chung cookie `admin_token`, đăng nhập vai trò mới sẽ ghi đè phiên của tab trước.

---

## Bước 1: Chạy bộ kiểm thử bảo mật tự động (~2–3 phút)

Trên Terminal chạy:
```bash
./dev.sh test-security
```
Chỉ bảng **5/5 PASS** và thuyết minh nhanh:
1. Chống chữ ký mù giả mạo (chữ ký ngẫu nhiên hoặc khóa RSA lạ $\rightarrow$ HTTP 400).
2. Tách ranh giới CSDL Cụm 2 & chống tương quan thời gian (`blind_sign_quotas` không có timestamp, `created_bucket` làm tròn giờ chẵn).
3. Chống tráo đổi 1 byte bằng chứng / nội dung sau khi ký mù (HTTP 400).
4. Tẩy sạch metadata EXIF, tọa độ GPS, tên thiết bị khỏi ảnh.
5. Mô phỏng Panic PIN (`999999`) ghi đè ngẫu nhiên + xóa sạch kho dữ liệu.

---

## Bước 2: App `NV001` — Đăng nhập, Bảng tin & Nhắn tin ẩn danh (~3 phút)

1. Mở App $\rightarrow$ đăng nhập **`NV001` / `employee123`**.
2. **Tab Bảng tin:**
   - Chỉ **chữ chìm động (Dynamic Watermark)** ghi mã `NV001` + ngày giờ chạy chéo màn hình (truy vết nếu chụp lén bằng máy ngoài).
   - Mở bài **Đã ghim**, bấm **Tôi đã đọc** và viết 1 bình luận.
3. **Tab Trò chuyện:**
   - Vào (hoặc tạo) 1 nhóm có `NV001`, `GD001`, `TT001`.
   - Gửi 1 tin bình thường.
   - Bấm biểu tượng **mặt nạ** bật chế độ **ẩn danh**, chỉ dòng cảnh báo: *"tối đa 5 tin/ngày; chỉ khi tin vi phạm, Ban Giám đốc và Ban Thanh tra cùng đồng ý mới mở được tên"* $\rightarrow$ gửi 1 tin ẩn danh.
   - Nhấn giữ tin ẩn danh vừa gửi $\rightarrow$ chọn **Báo cáo** (để dùng cho Bước 7).

---

## Bước 3: App `NV001` — Gửi tố giác ẩn danh (~2 phút)

1. Mở tab **Góp ý** $\rightarrow$ chọn chuyên mục (vd: *Tham nhũng tài chính*), nhập tiêu đề + mô tả, đính kèm ảnh có GPS (chỉ dòng thông báo tự động xóa vị trí, thiết bị, tên tệp) $\rightarrow$ **Tiếp tục** $\rightarrow$ **Xem lại** $\rightarrow$ **Gửi tố giác**.
2. **Sau vài giây xác nhận, app chuyển sang tab Hồ sơ, hồ sơ hiện *Đang chờ gửi*; 20–60 giây sau tự gửi ngầm** (có thể chuyển tab khác trong lúc chờ). Thuyết minh:
   - App tẩy EXIF/GPS $\rightarrow$ mã hóa nội dung bằng ECIES (chỉ Thanh tra mở được) $\rightarrow$ sinh `case_token` ngẫu nhiên 128-bit và cặp khóa ECDSA riêng của hồ sơ.
   - Xin **Chữ ký mù RSA (RFC 9474)** ở kênh có JWT (trừ 1/5 lượt/tuần, không lưu giờ) $\rightarrow$ bóc mù $\rightarrow$ chờ ngẫu nhiên 20–60 giây rồi mới gửi qua **kết nối TCP/TLS riêng không mang JWT**.
3. Gửi xong, trạng thái trong tab **Hồ sơ** (*Tố giác của tôi*) tự đổi thành *`Mã #xxxxxx — Đã gửi`* và app báo ngắn "Hồ sơ đã được gửi".

---

## Bước 4: Web Quản trị viên `AD001` — Tách bạch nhiệm vụ (~2 phút)

1. Ở **cửa sổ trình duyệt thường**, đăng nhập **`AD001` / `admin123`**.
2. Chỉ thanh menu bên trái: chỉ có **Tổng quan, Nhân sự, Bảng tin** — **không có Hồ sơ tố giác**.
   - *Chốt ý:* Quản trị viên vận hành hệ thống nhưng không đọc được tố giác và không tự cấp được quyền Thanh tra (chỉ cấp qua CLI trên máy chủ).
3. *(Nếu demo đủ)*: vào **Nhân sự** tạo thử tài khoản hoặc bấm **Đặt lại mật khẩu** để giới thiệu cơ chế mật khẩu tạm có hạn 72 giờ, bắt buộc đổi ở lần đăng nhập đầu.

---

## Bước 5: Web Ban Thanh tra `TT001` — Giải mã, xem ảnh & phản hồi (~3 phút)

1. Ở **cửa sổ Ẩn danh**, đăng nhập **`TT001` / `officer123`**.
2. Mở **Hồ sơ tố giác**: chỉ cột **Thời gian gửi** đã làm tròn theo giờ chẵn (`HH:00`), không có tên hay IP người gửi.
3. Bấm **Xem & xử lý**:
   - Nội dung tự giải mã bằng khóa riêng ECC của Ban Thanh tra.
   - Bấm vào **ảnh bằng chứng** để phóng to trong **lightbox** $\rightarrow$ đóng bằng nút **`X`** hoặc phím **`Esc`**.
   - Đổi trạng thái thành **Đang điều tra** $\rightarrow$ bấm **Cập nhật**.
   - Nhập phản hồi (vd: *"Ban Thanh tra đã tiếp nhận, đề nghị cung cấp thêm thời gian cụ thể."*) $\rightarrow$ **Gửi**.

---

## Bước 6: App `NV001` — Thông báo trung tính, Chat 2 chiều & Tách kho (~3 phút)

1. Trên App, bấm **Làm mới** ở tab **Hồ sơ** (hoặc kéo thanh thông báo nếu có):
   - Chỉ hiện thông báo trung tính **"Cổng Nội Bộ — Bạn có thông báo mới"**, không lộ mã hồ sơ và ẩn trên màn hình khóa (`VISIBILITY_SECRET`).
2. Mở hồ sơ vừa gửi:
   - Thấy trạng thái chuyển **Đang xử lý**, đọc được tin phản hồi của Ban Thanh tra (đã kiểm chữ ký ECDSA chống giả danh Thanh tra).
   - Nhắn trả lời lại $\rightarrow$ chứng minh app **hiển thị lại được cả tin bạn đã gửi** (lưu mã hóa ngay trong SQLCipher trên điện thoại).
3. Quay lại Web `TT001` tải lại hồ sơ $\rightarrow$ thấy tin trả lời hiện là **"Người gửi (ẩn danh)"**.
4. **Chứng minh tách kho theo tài khoản:** Đăng xuất `NV001`, đăng nhập **`NV002` / `employee123`** $\rightarrow$ mở tab **Hồ sơ** thấy trống trơn (trên cùng điện thoại, người khác không thấy tố giác của bạn).

---

## Bước 7: Ban Giám đốc `GD001` — Giám sát & Mở danh tính 2 bên (~3 phút)

1. **Trên Web** (cửa sổ thường: đăng xuất `AD001`, đăng nhập **`GD001` / `director123`**):
   - **Thống kê tố giác:** chỉ thấy số lượng theo trạng thái và chuyên mục — **không có nội dung**.
   - **Nhật ký thao tác:** hiện đầy đủ log `TT001` vừa mở hồ sơ, đổi trạng thái, phản hồi và `AD001` thao tác nhân sự.
2. **Trên App** *(nếu demo phần Kiểm duyệt mở danh tính)*:
   - Đăng nhập **`GD001` / `director123`** $\rightarrow$ **Trò chuyện $\rightarrow$ Kiểm duyệt** $\rightarrow$ đồng ý mở danh tính tin nhắn ẩn danh ở Bước 2 (*hệ thống báo mới có 1/2 phê duyệt, chưa mở được tên*).
   - Đăng nhập **`TT001` / `officer123`** $\rightarrow$ **Kiểm duyệt** $\rightarrow$ đồng ý lần 2 $\rightarrow$ ghép đủ 2 mảnh khóa, hiện đúng tên `NV001` của tin nhắn vi phạm đó.

---

## Bước 8: Kết thúc — Xóa khẩn cấp Panic PIN (~1–2 phút)

1. Đăng nhập lại **`NV001` / `employee123`** trên App $\rightarrow$ vào tab **Hồ sơ** (*Tố giác của tôi*).
2. Bấm menu **`⋮`** ở góc trên $\rightarrow$ chỉ nhanh mục **Đặt mã khẩn cấp**, sau đó chọn **Xóa nhanh dữ liệu**.
3. Nhập mã mặc định **`999999`** $\rightarrow$ bấm **Xóa dữ liệu**.
4. App hủy khóa trong Android Keystore, ghi đè ngẫu nhiên + xóa sạch kho SQLCipher (cả hồ sơ lẫn tin nhắn đã gửi), gỡ thông báo và đẩy về màn hình **Đăng nhập** không dấu vết.
5. Đăng nhập lại `NV001` $\rightarrow$ *Tố giác của tôi* trống hoàn toàn; quay lại Web `TT001` tải lại trang $\rightarrow$ **hồ sơ trên server vẫn còn nguyên** để Ban Thanh tra tiếp tục xử lý.

---

## Gợi ý rút gọn nếu chỉ có 12–15 phút
- Giữ nguyên: **Bước 1 $\rightarrow$ Bước 2 (lướt Bảng tin) $\rightarrow$ Bước 3 $\rightarrow$ Bước 4 (chỉ menu không có tố giác) $\rightarrow$ Bước 5 $\rightarrow$ Bước 6 $\rightarrow$ Bước 8**.
- Phần **Bước 7**: chỉ mở Web `GD001` xem nhanh Thống kê & Nhật ký (bỏ qua thao tác duyệt 2 lần trên App nếu thiếu giờ).

## Xử lý nhanh sự cố lúc demo
- **App báo mất kết nối:** chạy lại `adb reverse tcp:8443 tcp:8443` và kiểm tra `./dev.sh run-https` còn chạy không.
- **Hết lượt gửi tố giác (`429`):** đổi sang tài khoản `NV002`.
- **Khóa đăng nhập 15 phút (sai 5 lần):** dùng tài khoản khác hoặc reset trong DB test.
- **Web báo chứng chỉ không an toàn:** chọn *Nâng cao $\rightarrow$ Tiếp tục* (bình thường với CA nội bộ khi dev).
