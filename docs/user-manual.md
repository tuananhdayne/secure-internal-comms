# Hướng Dẫn Sử Dụng — Cổng Nội Bộ

> **Sản phẩm:** Cổng Nội Bộ — Bảng tin công ty, trò chuyện nội bộ & kênh tố giác an toàn
> **Đối tượng:** Nhân viên, Ban Giám đốc, Ban Thanh tra (ứng dụng Android + cổng web) và Quản trị viên (cổng web)
> **Phiên bản:** v1.2.0

Tài liệu này dành cho người dùng cuối. Sơ đồ luồng trực quan xem tại
[`so-do-luong-chuc-nang.html`](so-do-luong-chuc-nang.html), chi tiết kỹ thuật và cơ chế bảo mật xem tại
[`ky-thuat-atbm.md`](ky-thuat-atbm.md) và [`security-whitepaper.md`](security-whitepaper.md), cài đặt và vận hành xem tại
[`developer-guide.md`](developer-guide.md) và [`https-setup.md`](https-setup.md).

---

## MỤC LỤC
0. [Vai trò và quyền hạn](#0-vai-trò-và-quyền-hạn)
1. [Dành cho Nhân viên (ứng dụng Android)](#1-dành-cho-nhân-viên-ứng-dụng-android)
   - 1.1. Đăng nhập & đổi mật khẩu
   - 1.2. Bảng tin: đọc, đăng bài, đăng ẩn danh, gửi theo phòng ban
   - 1.3. Trò chuyện
   - 1.4. Gửi tố giác ẩn danh
   - 1.5. Theo dõi tố giác & trao đổi với Ban Thanh tra
   - 1.6. Xóa nhanh dữ liệu trên máy
2. [Dành cho Ban Thanh tra](#2-dành-cho-ban-thanh-tra)
3. [Dành cho Ban Giám đốc](#3-dành-cho-ban-giám-đốc)
4. [Dành cho Quản trị viên (cổng web)](#4-dành-cho-quản-trị-viên-cổng-web)
5. [Câu hỏi thường gặp](#5-câu-hỏi-thường-gặp)

---

## 0. VAI TRÒ VÀ QUYỀN HẠN

Hệ thống có 4 vai trò. Bảng dưới đây khớp với bảng phân quyền duy nhất của hệ thống
(`backend/app/core/permissions.py`, được kiểm thử từng ô trong `tests/blackbox/test_permissions.py`).

| Chức năng | Nhân viên | Ban Giám đốc | Ban Thanh tra | Quản trị viên |
|---|:---:|:---:|:---:|:---:|
| Dùng ứng dụng Android, đọc bảng tin, bình luận | ✅ | ✅ | ✅ | ❌ |
| Đăng bài lên bảng tin (kể cả ẩn danh), đính kèm tệp | ✅ | ✅ | ✅ | ✅ (trên web) |
| Gửi bài cho **mọi** phòng ban, ghim bài, yêu cầu xác nhận đã đọc | ❌ (chỉ phòng mình hoặc toàn công ty) | ✅ | ❌ (chỉ phòng mình hoặc toàn công ty) | ✅ |
| Trò chuyện riêng và nhóm | ✅ | ✅ | ✅ | ❌ |
| Gửi tố giác ẩn danh | ✅ | ✅ | ✅ | ❌ |
| Đồng ý mở danh tính bài/tin ẩn danh bị báo cáo (cần **cả hai** vai trò) | ❌ | ✅ | ✅ | ❌ |
| Đăng nhập cổng web | ❌ | ✅ | ✅ | ✅ |
| **Đọc nội dung tố giác**, đổi trạng thái, trao đổi với người gửi | ❌ | ❌ | ✅ | ❌ |
| Xem thống kê số lượng tố giác (không có nội dung) | ❌ | ✅ | ✅ | ❌ |
| Xem nhật ký thao tác của Thanh tra / Quản trị | ❌ | ✅ | ❌ | ❌ |
| Quản lý tài khoản (tạo, khóa/mở khóa, đổi phòng ban) | ❌ | ❌ | ❌ | ✅ |
| Quản lý bảng tin trên web (đăng, ghim, xóa mọi bài) | ❌ | ❌ | ❌ | ✅ |

**Vì sao phân quyền như vậy** (theo ISO 37002 và Chỉ thị EU 2019/1937 về bảo vệ người tố giác):
- **Tách bạch nhiệm vụ:** Quản trị viên vận hành hệ thống nhưng **không đọc được tố giác**, không gửi tố giác
  và không tự cấp quyền Thanh tra cho ai (kể cả chính mình).
- **Biết khi cần biết:** chỉ Ban Thanh tra xem và xử lý nội dung hồ sơ. Ban Giám đốc chỉ thấy con số thống kê.
- **Giám sát người giám sát:** Ban Giám đốc xem được nhật ký thao tác của Thanh tra và Quản trị.
- **Mở danh tính phải có hai người:** danh tính người đăng ẩn danh được mã hóa và chia làm hai phần; chỉ mở được
  khi **cả** Ban Giám đốc **và** Ban Thanh tra cùng đồng ý (có ghi lý do, ghi vào nhật ký). Riêng **tố giác**
  thì không ai mở được danh tính, vì hệ thống không hề lưu người gửi.
- **Vai trò đặc quyền** (Ban Thanh tra, Quản trị viên) chỉ được cấp bằng lệnh trên máy chủ
  (`scripts/manage_roles.py`). Trên web, Quản trị viên chỉ tạo được tài khoản Nhân viên hoặc Ban Giám đốc.

---

## 1. DÀNH CHO NHÂN VIÊN (ỨNG DỤNG ANDROID)

Ứng dụng có 4 tab ở cuối màn hình: **Bảng tin**, **Trò chuyện**, **Góp ý** (gửi tố giác) và **Hồ sơ**
(tố giác của tôi); bấm vào tab để chuyển thẳng giữa các mục. Tab **Trò chuyện** có số đỏ khi có tin nhắn
chưa đọc; tab **Hồ sơ** có chấm đỏ khi tố giác của bạn có phản hồi mới. Ban Giám đốc và Ban Thanh tra dùng cùng ứng dụng này, có thêm vài chức năng (mục 2, 3).

### 1.1. Đăng nhập & đổi mật khẩu
1. Mở ứng dụng **Cổng Nội Bộ**.
2. Nhập **Mã nhân viên** và **Mật khẩu** do công ty cấp, nhấn **Đăng nhập**.
3. **Lần đầu đăng nhập** bằng mật khẩu khởi tạo, ứng dụng bắt buộc đổi mật khẩu trước khi dùng tiếp.
   Nhấn **Hủy** sẽ đăng xuất.
4. Đổi mật khẩu bất cứ lúc nào: chạm vào **ảnh đại diện** ở góc trên tab Bảng tin → **Đổi mật khẩu**
   (cũng tại đây để **Đăng xuất**). Mật khẩu mới phải có ít nhất
   8 ký tự, có cả chữ và số, không chứa mã nhân viên và khác mật khẩu cũ.
   Sau khi đổi, mọi phiên đăng nhập khác của tài khoản (máy khác, trình duyệt khác) bị đăng xuất ngay.
5. Quên mật khẩu hoặc tài khoản bị khóa: liên hệ bộ phận Nhân sự / Quản trị viên.

> [!NOTE]
> Mục **Cài đặt kết nối** ở cuối màn hình đăng nhập chỉ có ở bản thử nghiệm và chỉ dùng khi bộ phận kỹ thuật
> hướng dẫn. Ứng dụng chỉ kết nối tới máy chủ qua `https://`.

> [!NOTE]
> Để bảo vệ thông tin, bản phát hành của ứng dụng **không cho phép chụp hoặc quay màn hình**.

### 1.2. Bảng tin
**Đọc bài**
- Hiển thị thông báo, chính sách và tin tức của công ty; bài quan trọng có nhãn **Đã ghim**.
- Bạn chỉ thấy bài gửi cho **toàn công ty** và bài gửi cho **phòng ban của bạn**.
- Bài dài được thu gọn, nhấn **Xem thêm** để đọc hết. Nhấn vào thẻ tệp để tải về.
- Mỗi bài hiện 2 bình luận mới nhất (**Xem tất cả** để xem hết); nhấn **Bình luận** để viết bình luận.
- Bài có nút **Tôi đã đọc**: nhấn để xác nhận bạn đã đọc thông báo quan trọng (hệ thống chỉ lưu ngày, không lưu giờ).
- Màn hình bảng tin có chữ chìm mờ ghi mã của bạn và thời gian xem — giúp phát hiện nếu tài liệu
  bị chụp lại bằng thiết bị khác.

**Đăng bài** (nhấn dòng *"Chia sẻ thông báo hoặc ý kiến…"* ở đầu tab Bảng tin)
1. Nhập **Tiêu đề** và nội dung.
2. **Người nhận:** không chọn = toàn công ty, hoặc chọn phòng ban của bạn.
3. **Đính kèm** (không bắt buộc): PDF, ảnh, tài liệu Office hoặc TXT, tối đa 10 MB mỗi tệp, tối đa 5 tệp.
4. Nhấn **Đăng bài**. Bài do bạn đăng có thể xóa (menu **⋮** trên bài); nút **Ai đã đọc?** cho biết ai đã xác nhận đọc.

**Đăng ẩn danh**
- Bật **Đăng ẩn danh** trước khi đăng: bài hiện tên *"Ẩn danh"*, người khác (kể cả Quản trị viên) không biết ai đăng.
- Bài ẩn danh luôn gửi cho toàn công ty và không đính kèm tệp được. Mỗi người tối đa **5 lượt ẩn danh mỗi ngày**
  (tính chung bài viết và tin nhắn nhóm).
- Nếu bài ẩn danh vi phạm và bị báo cáo, danh tính chỉ được mở khi **cả** Ban Giám đốc **và** Ban Thanh tra
  cùng đồng ý (xem mục 0).

**Báo cáo bài viết:** nhấn **⋮** trên bài vi phạm → **Báo cáo bài viết** để gửi tới bộ phận kiểm duyệt.

### 1.3. Trò chuyện
- **Biết có tin mới:** tab **Trò chuyện** hiện số tin chưa đọc; trong danh sách, cuộc trò chuyện có tin mới
  được in đậm kèm số tin, xem trước tin cuối và luôn nằm trên cùng. Mở cuộc trò chuyện là coi như đã đọc.
- Ô **Tìm** và bộ lọc **Tất cả / Chưa đọc / Nhóm** ở đầu danh sách.
- Nút **Tin nhắn mới**: chọn một đồng nghiệp để trò chuyện riêng, hoặc chọn nhiều người (đặt tên nhóm) để lập nhóm.
- Gửi tin nhắn bằng nút gửi; nút **kẹp giấy** để gửi tệp.
- Trong **nhóm**, nhấn biểu tượng **mặt nạ** cạnh ô nhập để gửi tin **ẩn danh** (trò chuyện riêng thì không).
  Tin ẩn danh của bạn hiện màu xám với nhãn *"Bạn · ẩn danh"* (chỉ trong lần mở này; ứng dụng không lưu
  lại tin nào là của bạn để nếu máy bị kiểm tra cũng không lộ).
- Đang đọc tin cũ mà có tin mới đến: ứng dụng không tự cuộn đi mà hiện nút **"N tin mới"** để bạn bấm xuống.
- Chạm vào tên nhóm ở đầu màn hình để xem **thành viên**. Mọi thành viên đều thêm được người (biểu tượng
  thêm người); chỉ người lập nhóm được xóa thành viên và **ẩn tin** vi phạm. Thành viên có thể **Rời nhóm**.
- **Nhấn giữ** một tin để **Sao chép**, **Báo cáo** (chọn lý do có sẵn hoặc tự ghi, tối thiểu 5 ký tự)
  hoặc **Ẩn** (người lập nhóm).

### 1.4. Gửi tố giác ẩn danh
Mở tab **Góp ý** ở cuối màn hình. Quy trình gồm 3 bước:

1. **Nội dung**
   - Chọn vấn đề: *Tham nhũng tài chính*, *Quấy rối công sở*, *Vi phạm an toàn thông tin*,
     *Gian lận đấu thầu* hoặc *Khác*.
   - Nhập **Tiêu đề ngắn gọn** và **Mô tả chi tiết** (sự việc gì, khi nào, ở đâu, ai liên quan).
   - Có thể đính kèm **Ảnh/Video**, **Ghi âm** hoặc **Tài liệu** (không bắt buộc; tối đa **10 tệp**, mỗi tệp tối đa **50 MB**).
     Riêng các tệp tài liệu (PDF, Word…) hệ thống không tự xóa thông tin tác giả bên trong, nên hãy kiểm tra kỹ trước khi đính kèm.
2. **Xem lại** — kiểm tra lại nội dung trước khi gửi; nhấn **Sửa lại** nếu cần.
3. **Gửi đi** — nhấn **Gửi tố giác**. Sau vài giây xác nhận, ứng dụng chuyển sang mục **Hồ sơ**
   (màn **Tố giác của tôi**), hồ sơ hiện trạng thái **Đang chờ gửi**. Hồ sơ tự gửi đi sau khoảng
   20–60 giây (thời điểm gửi được làm lệch ngẫu nhiên để bảo vệ danh tính); trong lúc chờ bạn có thể
   dùng ứng dụng bình thường, không cần ở lại màn hình. Gửi xong trạng thái đổi thành **Đã gửi**.
   Nếu mất kết nối hoặc ứng dụng bị tắt hẳn trong lúc chờ, hồ sơ hiện **Chưa gửi được** — hãy gửi lại.

**Thông tin của bạn được bảo vệ thế nào?**
- Không ai biết bạn là người gửi — kể cả Ban Thanh tra và Quản trị viên.
- Nội dung được khóa ngay trên điện thoại, chỉ Ban Thanh tra mở được.
- Vị trí, thông tin thiết bị và tên tệp gốc của ảnh, video, ghi âm được tự động xóa trước khi gửi.

> [!TIP]
> **Lời khuyên để giữ kín danh tính tốt nhất**
> - **Tắt Wi-Fi công ty, dùng 4G/5G của chính bạn** (hoặc Wi-Fi ở nhà) khi gửi tố giác và khi xem phản hồi.
>   Hệ thống không lưu bạn là ai, nhưng mạng Wi-Fi của công ty có thể ghi lại *điện thoại nào* kết nối
>   *lúc nào*.
> - Không cần dùng VPN của công ty để gửi tố giác — ứng dụng gửi được từ bất kỳ mạng nào.
> - Ứng dụng tự chờ một khoảng ngẫu nhiên (vài chục giây) trước khi gửi. Hãy giữ ứng dụng mở cho tới khi
>   thấy thông báo gửi thành công.
> - Không chụp màn hình tố giác hay kể với đồng nghiệp rằng bạn vừa gửi.

> [!NOTE]
> Mỗi nhân viên được gửi tối đa **5 tố giác mỗi tuần**.

### 1.5. Theo dõi tố giác & trao đổi với Ban Thanh tra
- Mở tab **Hồ sơ** ở cuối màn hình (phải đăng nhập).
- Mỗi tài khoản chỉ thấy **tố giác của chính mình**: trên máy dùng chung, người khác đăng nhập bằng tài khoản
  của họ sẽ không thấy tố giác của bạn. Máy chủ và Ban Thanh tra vẫn **không biết** tố giác nào của tài khoản nào.
- Mỗi tố giác có một **mã ngắn** (ví dụ `#984047`) — Ban Thanh tra nhìn thấy cùng mã này.
- Trạng thái: (**Đang chờ gửi** →) **Đã gửi** → **Chờ tiếp nhận** → **Đang xử lý** → **Đã xử lý xong** / **Không chấp nhận**. **Chưa gửi được**: hồ sơ không tới được máy chủ, cần gửi lại.
  Nhấn **Làm mới** để cập nhật.
- Khi Ban Thanh tra phản hồi hoặc đổi trạng thái, tố giác hiện nhãn **"Có cập nhật mới"**.
- Lần đầu vào bảng tin, ứng dụng hỏi **quyền gửi thông báo** — hãy chọn **Cho phép** để biết khi Ban
  Thanh tra phản hồi. Trên bảng tin cũng có dòng nhắc chung "Có N cập nhật mới trong mục Hồ sơ".
- Ngoài ứng dụng, điện thoại chỉ hiện thông báo chung **"Cổng Nội Bộ — Bạn có thông báo mới"**:
  không có mã tố giác, không nhắc tới Ban Thanh tra và **không hiện trên màn hình khóa**, để người khác
  nhìn vào điện thoại cũng không biết bạn đã gửi tố giác.
- Nhấn vào tố giác để xem lại **nội dung bạn đã gửi**, đọc phản hồi của Ban Thanh tra và gửi thêm thông tin.
  Các tin nhắn **do bạn gửi** cũng được lưu (mã hóa) ngay trong kho SQLCipher trên chính điện thoại để bạn đọc lại
  được toàn bộ cuộc trao đổi (những tin gửi từ phiên bản cũ chưa có bản lưu trên máy sẽ hiện thông báo thay thế);
  danh tính của bạn vẫn được giữ kín hoàn toàn trên máy chủ.

> [!IMPORTANT]
> Tố giác chỉ được lưu trên **chính điện thoại đã gửi**, trong kho riêng của tài khoản đã gửi. Nếu gỡ ứng dụng
> hoặc đổi máy, bạn sẽ không theo dõi được các tố giác cũ. Nên gửi tố giác từ **điện thoại cá nhân**.

### 1.6. Xóa nhanh dữ liệu trên máy
Dùng khi bạn cần xóa ngay mọi dấu vết tố giác của mình trên điện thoại (ví dụ: bị ép buộc mở máy).
1. Trong tab **Hồ sơ** (Tố giác của tôi), nhấn **⋮** ở góc trên → **Xóa nhanh dữ liệu**.
2. Nhập **mã khẩn cấp**. Mã mặc định là `999999` — **hãy đổi ngay** bằng **⋮** → **Đặt mã khẩn cấp**:
   nhập mã hiện tại (`999999` nếu chưa từng đổi), rồi nhập mã mới 6–8 chữ số mà chỉ bạn biết. Mỗi tài khoản có mã khẩn cấp riêng.
3. Nhấn **Xóa dữ liệu**. Toàn bộ hồ sơ tố giác và lịch sử tin nhắn đã gửi lưu trong kho của tài khoản bạn trên máy
   bị ghi đè và xóa vĩnh viễn, ứng dụng quay về màn hình đăng nhập, các thông báo đang hiện cũng được gỡ.
   Tố giác của tài khoản khác trên cùng máy không bị ảnh hưởng. Thao tác **không thể khôi phục**.

> [!NOTE]
> Hồ sơ trên máy chủ **vẫn còn** để Ban Thanh tra xử lý; chỉ dấu vết trên điện thoại bị xóa.

---

## 2. DÀNH CHO BAN THANH TRA

Ban Thanh tra dùng **ứng dụng Android** như nhân viên (mục 1) và **cổng web** để xử lý tố giác.

### 2.1. Đăng nhập cổng web
Mở trình duyệt tới địa chỉ cổng quản trị do bộ phận kỹ thuật cung cấp
(ví dụ `https://<tên-miền-công-ty>/admin`), đăng nhập bằng tài khoản Cán bộ Thanh tra.
Đổi mật khẩu cổng web tại mục **Đổi mật khẩu**.

> [!NOTE]
> Cổng web **chỉ mở được khi máy tính đang ở trong mạng nội bộ công ty** (hoặc đã kết nối VPN của công ty).
> Từ mạng bên ngoài, địa chỉ này báo "Not Found" — đây là chủ ý để bảo vệ hồ sơ tố giác.

### 2.2. Xem và xử lý hồ sơ (web)
- Trang **Hồ sơ tố giác** hiển thị số liệu tổng hợp và danh sách hồ sơ. Lọc theo trạng thái
  hoặc tìm theo mã hồ sơ / chuyên mục.
- **Thời gian gửi** được làm tròn theo giờ để bảo vệ người gửi.
- Nhấn **Xem & xử lý** để mở hồ sơ:
  - **Nội dung tố giác**: tiêu đề và mô tả chi tiết.
  - **Bằng chứng đính kèm**: xem trực tiếp video/ghi âm, nhấn vào **ảnh bằng chứng** để phóng to ngay trong khung xem
    (đóng bằng nút **`X`**, phím **`Esc`** hoặc bấm ra vùng nền tối bên ngoài), hoặc nhấn **Tải** / **Tải xuống**.
  - **Trạng thái xử lý**: chọn trạng thái mới (*Chờ thụ lý*, *Đang điều tra*, *Đã xử lý xong*, *Không chấp nhận*)
    rồi nhấn **Cập nhật** — người gửi sẽ nhận thông báo.
  - **Trao đổi với người gửi**: nhập phản hồi hoặc đề nghị bổ sung thông tin rồi nhấn **Gửi**.
    Chỉ người gửi hồ sơ đó đọc được tin nhắn; tin trả lời hiện là **"Người gửi (ẩn danh)"**.
- Mọi thao tác xem hồ sơ, đổi trạng thái, phản hồi đều được ghi vào nhật ký để Ban Giám đốc giám sát.

### 2.3. Kiểm duyệt nội dung ẩn danh (ứng dụng)
- Tab **Trò chuyện** → **Kiểm duyệt**: danh sách bài viết và tin nhắn ẩn danh bị báo cáo.
- Nhấn **đồng ý mở danh tính** (kèm lý do) nếu nội dung vi phạm nghiêm trọng. Danh tính chỉ hiện khi
  Ban Giám đốc cũng đồng ý; mỗi lần đồng ý đều ghi vào nhật ký.

---

## 3. DÀNH CHO BAN GIÁM ĐỐC

Ban Giám đốc dùng **ứng dụng Android** như nhân viên (mục 1) và **cổng web** để giám sát.
Ban Giám đốc **không đọc được nội dung tố giác**.

### 3.1. Trên ứng dụng
- **Đăng thông báo cho mọi phòng ban**, **ghim** bài quan trọng và bật **Yêu cầu xác nhận đã đọc**; nút
  **Ai đã đọc?** cho biết ai đã đọc / chưa đọc.
- **Kiểm duyệt:** tab **Trò chuyện** → **Kiểm duyệt**, đồng ý mở danh tính nội dung ẩn danh bị báo cáo
  (cần cả Ban Thanh tra đồng ý — mục 2.3).

### 3.2. Trên cổng web
Đăng nhập như mục 2.1 bằng tài khoản Ban Giám đốc.
- **Thống kê tố giác:** số hồ sơ theo trạng thái và chuyên mục — **không có nội dung**, không có mã hồ sơ.
- **Nhật ký thao tác:** ai (Thanh tra / Quản trị) đã làm gì, lúc nào — xem hồ sơ, đổi trạng thái, phản hồi,
  tạo/khóa tài khoản, đổi phòng ban, đồng ý mở danh tính.

---

## 4. DÀNH CHO QUẢN TRỊ VIÊN (CỔNG WEB)

Quản trị viên **chỉ dùng cổng web**, không dùng ứng dụng Android.

### 4.1. Đăng nhập
Như mục 2.1, dùng tài khoản Quản trị viên. Trang **Tổng quan** có các **Thao tác nhanh**.

### 4.2. Nhân sự
- Xem danh sách nhân viên, phòng ban, vai trò và trạng thái tài khoản.
- **Thêm nhân viên**: nhập mã nhân viên, họ tên, phòng ban (chọn có sẵn hoặc nhập phòng mới), vai trò
  (**Nhân viên** hoặc **Ban Giám đốc**), mật khẩu khởi tạo (tối thiểu 8 ký tự). Người dùng mới sẽ bị bắt đổi
  mật khẩu ở lần đăng nhập đầu.
- **Đổi phòng ban**: có hiệu lực ngay — nhân viên không còn thấy bài của phòng cũ.
- **Khóa / Mở khóa**: tạm ngưng quyền truy cập khi nhân viên nghỉ việc hoặc mất thiết bị (hệ thống hỏi
  xác nhận trước khi khóa).
- **Đặt lại mật khẩu** (nhân viên quên mật khẩu): ở cột Thao tác, mở **Đặt lại mật khẩu**, nhập mật khẩu tạm
  (≥ 8 ký tự) rồi nhấn **Đặt lại** và đưa trực tiếp cho nhân viên. Nhân viên phải đổi mật khẩu ở lần đăng nhập
  kế tiếp; mật khẩu tạm hết hạn sau 72 giờ; mọi phiên đang đăng nhập bị đăng xuất. Tài khoản Ban Thanh tra /
  Quản trị viên chỉ đặt lại được trên máy chủ.

> [!NOTE]
> Quyền **Ban Thanh tra** và **Quản trị viên** không cấp được trên web — chỉ bộ phận kỹ thuật cấp bằng lệnh
> trên máy chủ. Mọi thao tác quản lý tài khoản đều được ghi vào nhật ký mà Ban Giám đốc xem được.

### 4.3. Bảng tin (Truyền thông)
- Nhập **Tiêu đề**, **Nội dung**, chọn phòng ban nhận (để trống = toàn công ty), đính kèm tối đa 5 tệp
  (mỗi tệp 10 MB), chọn **Ghim lên đầu** hoặc **Đăng ẩn danh** nếu cần, rồi nhấn đăng.
- Xóa bài vi phạm hoặc bài cũ bằng nút **Xóa** (kể cả bài ẩn danh).

> [!IMPORTANT]
> Quản trị viên **không xem được nội dung hồ sơ tố giác**, không xem được thống kê tố giác và không biết ai
> đăng bài ẩn danh.

---

## 5. CÂU HỎI THƯỜNG GẶP

| Câu hỏi | Trả lời |
|---|---|
| Công ty có biết tôi là người gửi tố giác không? | Không. Hệ thống chỉ biết có một nhân viên hợp lệ đã gửi, không lưu thông tin cho biết đó là ai. |
| Ứng dụng báo "Không thể kết nối tới máy chủ" | Kiểm tra mạng Wi-Fi / 4G rồi thử lại. Nếu vẫn lỗi, liên hệ bộ phận kỹ thuật. |
| Ứng dụng báo "đã dùng hết số lượt gửi tố giác trong tuần" | Mỗi tuần được gửi tối đa 5 tố giác; vui lòng gửi lại vào tuần sau. |
| Đăng bài ẩn danh thì có ai biết là tôi không? | Không, trừ khi bài bị báo cáo vi phạm **và** cả Ban Giám đốc lẫn Ban Thanh tra cùng đồng ý mở danh tính. Quản trị viên không bao giờ biết. |
| Người khác dùng chung điện thoại có thấy tố giác của tôi không? | Không. Mỗi tài khoản có kho riêng trên máy; phải đăng nhập đúng tài khoản mới xem được. |
| Tôi đổi điện thoại, có xem lại tố giác cũ được không? | Không — tố giác chỉ lưu trên máy đã gửi để bảo vệ bạn. |
| Gửi tố giác bằng Wi-Fi công ty có an toàn không? | Nội dung vẫn được mã hóa và hệ thống không biết bạn là ai, nhưng mạng công ty có thể ghi lại điện thoại nào kết nối lúc nào. Nên dùng 4G/5G cá nhân hoặc Wi-Fi ở nhà. |
| Mở cổng web ở nhà thì báo "Not Found" | Cổng web chỉ dùng được trong mạng nội bộ công ty hoặc qua VPN của công ty. |
| Trình duyệt cảnh báo chứng chỉ khi mở cổng web | Liên hệ bộ phận kỹ thuật để cài chứng chỉ của công ty (xem `https-setup.md`). |
