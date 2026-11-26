# Triển khai máy chủ đặt tại tổ chức (on-premise)

Mô hình: **Caddy** (HTTPS, chứng chỉ Let's Encrypt tự động) → **uvicorn** chạy nội bộ `127.0.0.1:8000`
(systemd), trên một máy chủ đặt **trong mạng của tổ chức** — không thuê VPS, khóa riêng của Ban Thanh tra
không rời hạ tầng của tổ chức. Không dùng dịch vụ tunnel công cộng (ngrok, Cloudflare Tunnel…): bên thứ ba
sẽ giải mã TLS và thấy IP người tố giác. Tệp mẫu nằm trong `deploy/`.

## 0. Mô hình lai: phần nào mở ra Internet, phần nào chỉ trong mạng nội bộ

| Thành phần | Truy cập từ | Lý do |
|---|---|---|
| API cho app: `/api/v1/auth/login`, `/auth/me`, `/posts`, `/compliance/*`, `/anonymous/*`, `/health` | **Internet** (4G, mạng nhà) và mạng nội bộ | Người tố giác nên nộp qua **4G cá nhân**: Wi-Fi tổ chức ghi MAC / DHCP / tài khoản 802.1X, bộ phận quản trị mạng có thể ghép thiết bị với thời điểm nộp — chữ ký mù không chống được kiểu liên kết này. |
| Web quản trị `/admin`, API Ban Thanh tra `/api/v1/officer/*` (giải mã hồ sơ), mọi đường dẫn khác | **Chỉ mạng nội bộ / VPN** — từ ngoài trả 404 | Phần nhạy cảm nhất, chỉ người nội bộ cần dùng; giảm bề mặt tấn công từ Internet. |

Luật chặn nằm trong `deploy/Caddyfile` (khối `@blocked`). Thêm route mới cho app ⇒ thêm vào danh sách trắng ở đó.

## 1. Chuẩn bị
- Một máy (máy chủ hoặc PC chạy liên tục) Ubuntu 22.04/24.04, tối thiểu 2 nhân / 2 GB RAM, **đặt IP LAN tĩnh**
  (ví dụ `192.168.10.5`), mã hóa ổ đĩa (LUKS) khi cài, đặt trong phòng có khóa.
- **IP công khai** của đường mạng tổ chức (hỏi nhà mạng; nếu đang bị CGNAT, yêu cầu cấp IP công khai —
  tĩnh hoặc động). IP động thì dùng DDNS (tính năng sẵn trên router hoặc `ddclient`).
- **Router**: chuyển tiếp cổng (port forward) **80 và 443** về `192.168.10.5`. Không chuyển tiếp 22, 8000, 8443.
- **Tên miền**, ví dụ `api.ten-mien-cua-ban.vn`, bản ghi DNS **A** trỏ về IP công khai.
- Khuyến nghị **DNS nội bộ** (split DNS): trong LAN, tên miền trên phân giải thẳng về `192.168.10.5`,
  để máy trong văn phòng không phải đi vòng qua router (hairpin NAT).
- Tường lửa trên máy chủ:
  ```bash
  sudo ufw default deny incoming
  sudo ufw allow 80,443/tcp
  sudo ufw allow from 192.168.10.0/24 to any port 22 proto tcp   # SSH chỉ từ LAN
  sudo ufw enable
  ```
- SSH chỉ bằng khóa: trong `/etc/ssh/sshd_config` đặt `PasswordAuthentication no`, `PermitRootLogin no`.
- Thu hẹp danh sách `not remote_ip` trong `deploy/Caddyfile` về đúng dải LAN (+ dải VPN nếu có, xem mục 8).

> **Cảnh báo SNAT:** một số router khi port forward sẽ đổi IP nguồn của kết nối từ Internet thành IP LAN
> của router. Khi đó Caddy thấy mọi truy cập là "nội bộ" và **không chặn được `/admin`**. Luôn làm bước
> kiểm tra ở mục 5 bằng điện thoại dùng 4G.

## 2. Cài mã nguồn
```bash
sudo adduser --system --group --home /opt/atbm atbm
sudo git clone https://github.com/<tai-khoan>/secure-internal-comms.git /opt/atbm
cd /opt/atbm/backend
sudo -u atbm python3 -m venv .venv && sudo -u atbm .venv/bin/pip install -r requirements.txt
sudo -u atbm cp .env.example .env && sudo chmod 600 .env
```
Sửa `/opt/atbm/backend/.env`:
| Biến | Giá trị |
|---|---|
| `JWT_SECRET_KEY` | kết quả của `python3 -c "import secrets; print(secrets.token_urlsafe(48))"` |
| `CORS_ORIGINS` | `https://api.ten-mien-cua-ban.vn` |
| `SHOW_DEMO_ACCOUNTS` / `ENABLE_API_DOCS` | `false` |
| `LOG_FILE` | `./logs/app.log` |

## 3. Khởi tạo dữ liệu và tài khoản
```bash
cd /opt/atbm/backend
sudo -u atbm .venv/bin/python -m app.db.seed          # khóa Ban Thanh tra + bảng + tài khoản mẫu
sudo chmod 600 app.db                                 # chỉ tài khoản atbm đọc được CSDL
# Tài khoản đặc quyền chỉ cấp trên máy chủ (mật khẩu được hỏi kín):
sudo -u atbm .venv/bin/python scripts/manage_roles.py create TT100 "Họ Tên" "Ban Thanh tra" COMPLIANCE_OFFICER
sudo -u atbm .venv/bin/python scripts/manage_roles.py create AD100 "Họ Tên" "Phòng CNTT" SYSTEM_ADMIN
# Khóa hoặc đổi mật khẩu các tài khoản mẫu:
for u in AD001 TT001 GD001 NV001 NV002; do sudo -u atbm .venv/bin/python scripts/manage_roles.py lock $u; done
```
Nhân viên và Ban Giám đốc do Quản trị viên tạo trên cổng web.

## 4. Kiểm tra cấu hình
```bash
sudo -u atbm .venv/bin/python scripts/preflight.py      # mọi mục phải ĐẠT
```
Kiểm tra: khóa JWT riêng, ẩn tài khoản demo, tắt `/docs`, CORS, quyền thư mục khóa (700), quyền `.env` và
`app.db` (600), không còn tài khoản mẫu dùng mật khẩu mặc định. Dịch vụ systemd chạy `preflight --strict` trước mỗi lần khởi động và
**từ chối chạy** nếu còn mục chưa đạt.

## 5. Chạy dịch vụ
```bash
sudo cp /opt/atbm/deploy/atbm.service /etc/systemd/system/
sudo systemctl daemon-reload && sudo systemctl enable --now atbm
sudo apt install -y caddy
sudo cp /opt/atbm/deploy/Caddyfile /etc/caddy/Caddyfile     # sửa tên miền + email
sudo systemctl reload caddy
```
Kiểm tra (bắt buộc cả hai phía):

| Từ | Lệnh | Kết quả đúng |
|---|---|---|
| Máy trong LAN | `curl https://api.ten-mien-cua-ban.vn/health` | `{"status":"ok",...}` |
| Máy trong LAN | mở `https://api.ten-mien-cua-ban.vn/admin` | trang đăng nhập quản trị |
| Điện thoại **tắt Wi-Fi, dùng 4G** | mở `https://api.ten-mien-cua-ban.vn/health` | `{"status":"ok",...}` |
| Điện thoại **tắt Wi-Fi, dùng 4G** | mở `https://api.ten-mien-cua-ban.vn/admin` | **404 Not Found** (nếu thấy trang đăng nhập → router đang SNAT, xem cảnh báo ở mục 1) |

## 6. Build app Android trỏ về máy chủ
```bash
cd android
./gradlew assembleRelease -Patbm.serverUrl=https://api.ten-mien-cua-ban.vn/
```
App tin chứng chỉ Let's Encrypt qua kho CA hệ thống, không cần nhúng CA nội bộ.
(Ký APK bản phát hành bằng keystore riêng — không commit keystore vào git.)

**Ghim chứng chỉ (certificate pinning)** — bản release tự sinh `network_security_config.xml` có `<pin-set>`
cho tên miền trong `atbm.serverUrl`, ghim khóa công khai của 2 CA gốc Let's Encrypt (ISRG Root X1, X2).
CA khác — kể cả CA do MDM của tổ chức cài vào điện thoại — không chặn đọc được lưu lượng tố giác.

| Tham số build | Mặc định | Ý nghĩa |
|---|---|---|
| `-Patbm.pins=<b64>,<b64>` | ISRG Root X1 + X2 | SPKI SHA-256, tối thiểu 2 pin (chính + dự phòng) |
| `-Patbm.pinExpiry=YYYY-MM-DD` | ngày build + 1 năm | Quá hạn thì app **tự bỏ ghim** (vẫn kiểm tra chứng chỉ bình thường) thay vì mất kết nối |

Không ghim khi `atbm.serverUrl` là địa chỉ IP hoặc địa chỉ dev (10.0.2.2, localhost).

Kiểm tra sau khi triển khai — chứng chỉ cuối chuỗi phải do **ISRG Root X1** hoặc **ISRG Root X2** cấp:
```bash
echo | openssl s_client -connect api.ten-mien-cua-ban.vn:443 -servername api.ten-mien-cua-ban.vn -showcerts 2>/dev/null | grep "i:"
```
> Let's Encrypt có kế hoạch đưa CA gốc mới vào sử dụng. Khi họ thông báo đổi chuỗi mặc định, build lại app
> với `-Patbm.pins=` có thêm pin của CA gốc mới **trước** thời điểm đổi, và phát hành bản cập nhật. Tính pin
> từ file PEM của CA: `openssl x509 -in ca.pem -pubkey -noout | openssl pkey -pubin -outform der | openssl dgst -sha256 -binary | base64`

## 7. Vận hành
- **Sao lưu** hằng ngày: `backend/app.db`, `backend/uploads/evidences/` (đã mã hóa) và **`backend/keys/`**
  (mất thư mục khóa = không giải mã được hồ sơ cũ). Lưu bản sao lưu khóa ở nơi tách biệt, mã hóa.
- **Log**: `backend/logs/app.log` (xoay vòng, không chứa IP). Nhật ký thao tác: trang **Nhật ký thao tác** (Ban Giám đốc).
- **Cập nhật**: `git pull` → `pip install -r requirements.txt` → `sudo systemctl restart atbm`.
- **Bảo mật**: khóa riêng của Ban Thanh tra nằm trên máy chủ — chỉ cấp quyền SSH cho người thật sự cần.
- **Mất điện / mất mạng**: máy chủ tại chỗ phụ thuộc điện và đường truyền của tổ chức — nên có UPS;
  khi IP công khai đổi, kiểm tra DDNS đã cập nhật.

## 8. (Tùy chọn) Quản trị từ xa qua VPN
Ban Thanh tra cần làm việc ngoài văn phòng thì vào mạng nội bộ qua **WireGuard** (chạy trên router hoặc
trên chính máy chủ, mở thêm cổng UDP 51820). Thêm dải VPN, ví dụ `10.8.0.0/24`, vào `not remote_ip` trong
`deploy/Caddyfile`. **Không** dùng VPN cho người tố giác: VPN gắn với tài khoản cụ thể nên làm mất ẩn danh.

## Không có IP công khai?
Khi đó chỉ chạy được trong mạng nội bộ (máy chủ chứng chỉ CA nội bộ, `gen_dev_certs.py <IP-LAN>`).
Bản release hiện chỉ tin CA hệ thống nên cần thêm một biến thể build tin CA nội bộ. Lưu ý ẩn danh khi đó
chỉ được đảm bảo **với máy chủ**, không đảm bảo **với người quản trị mạng** — phải ghi rõ trong tài liệu bảo mật.
