#!/usr/bin/env bash
# ATBM — lệnh phát triển thường dùng. Chạy `./dev.sh` (hoặc `bash dev.sh help`) để xem danh sách.
# Yêu cầu: Python 3.11+. Mọi lệnh Python chạy trong backend/.venv.
set -euo pipefail

ROOT="$(cd "$(dirname "$0")" && pwd)"
BACKEND="$ROOT/backend"
VENV="$BACKEND/.venv"
PY="$VENV/bin/python"
PORT="${PORT:-8000}"

need_venv() { [ -x "$PY" ] || { echo "Chưa có môi trường ảo -> chạy: ./dev.sh setup"; exit 1; }; }

cmd="${1:-help}"; shift || true
case "$cmd" in
  setup)          # Tạo venv + cài thư viện + nạp dữ liệu mẫu
    [ -d "$VENV" ] || python3 -m venv "$VENV"
    "$PY" -m pip install -q -r "$BACKEND/requirements.txt"
    cd "$BACKEND" && "$PY" -m app.db.seed ;;
  run)            # Chạy backend HTTP (http://127.0.0.1:8000, tự reload khi sửa code)
    need_venv; cd "$BACKEND" && exec "$PY" -m uvicorn app.main:app --reload --port "$PORT" --no-access-log ;;
  run-debug)      # Như `run` nhưng LOG_LEVEL=DEBUG
    need_venv; cd "$BACKEND" && LOG_LEVEL=DEBUG exec "$PY" -m uvicorn app.main:app --reload --port "$PORT" --no-access-log ;;
  preflight)      # Kiểm tra cấu hình trước khi chạy thật (khóa JWT, demo, CORS, mật khẩu mẫu...)
    need_venv; cd "$BACKEND" && "$PY" scripts/preflight.py "$@" ;;
  certs)          # Cấp chứng chỉ TLS dev, giữ CA nếu đã có (thêm IP: ./dev.sh certs 192.168.1.15; CA mới: --new-ca)
    need_venv; cd "$BACKEND" && "$PY" scripts/gen_dev_certs.py "$@" ;;
  run-https)      # Chạy backend HTTPS (https://0.0.0.0:8443; emulator: https://10.0.2.2:8443)
    need_venv
    [ -f "$BACKEND/certs/server.crt" ] || { echo "Chưa có chứng chỉ -> chạy: ./dev.sh certs"; exit 1; }
    cd "$BACKEND" && exec "$PY" run_https.py ;;
  lan)            # Thử trong mạng Wi-Fi chung: cấp lại chứng chỉ có IP máy này (giữ CA) + chạy HTTPS
    need_venv
    # Các IPv4 trong mạng LAN của máy (bỏ docker/bridge); ưu tiên IP Wi-Fi để in ra
    mapfile -t IPS < <(ip -4 -o addr show scope global | awk '$2 !~ /^(docker|br-|veth|virbr)/ {split($4,a,"/"); print a[1]}')
    [ "${#IPS[@]}" -gt 0 ] || { echo "Không tìm thấy IP mạng LAN — máy đã kết nối Wi-Fi chưa?"; exit 1; }
    LAN_IP="${1:-$(ip -4 -o addr show scope global | awk '$2 ~ /^wl/ {split($4,a,"/"); print a[1]; exit}')}"
    LAN_IP="${LAN_IP:-${IPS[0]}}"
    MISSING=0
    for ip in "${IPS[@]}" "$LAN_IP"; do
      "$PY" - "$BACKEND/certs/server.crt" "$ip" <<'PYEOF' || MISSING=1
import ipaddress, sys
from cryptography import x509
try:
    cert = x509.load_pem_x509_certificate(open(sys.argv[1], "rb").read())
    ips = cert.extensions.get_extension_for_class(x509.SubjectAlternativeName).value.get_values_for_type(x509.IPAddress)
except Exception:
    sys.exit(1)
sys.exit(0 if ipaddress.ip_address(sys.argv[2]) in ips else 1)
PYEOF
    done
    if [ "$MISSING" = 1 ]; then
      echo "==> Cấp lại chứng chỉ server cho: ${IPS[*]} (dùng lại CA — không cần cài lại APK)"
      (cd "$BACKEND" && "$PY" scripts/gen_dev_certs.py "${IPS[@]}" "$LAN_IP")
    fi
    echo
    echo "=================================================================="
    echo "==> Nhập địa chỉ này vào app (Đăng nhập → Cài đặt kết nối): $LAN_IP"
    echo "=================================================================="
    echo "    Web quản trị: https://$LAN_IP:8443/admin  (trình duyệt cảnh báo CA nội bộ — bình thường)"
    echo "    Điện thoại phải cùng Wi-Fi. Không kết nối được: sudo ufw allow 8443/tcp"
    [ -f "$ROOT/dist/cong-noi-bo.apk" ] || echo "    Chưa có APK -> chạy một lần: ./dev.sh apk  rồi cài dist/cong-noi-bo.apk"
    echo
    cd "$BACKEND" && exec "$PY" run_https.py ;;
  apk)            # Build APK debug một lần (dùng cho cả máy ảo và điện thoại thật)
    echo "==> Build APK debug..."
    (cd "$ROOT/android" && ./gradlew -q assembleDebug)
    mkdir -p "$ROOT/dist" && cp "$ROOT/android/app/build/outputs/apk/debug/app-debug.apk" "$ROOT/dist/cong-noi-bo.apk"
    echo "==> APK: dist/cong-noi-bo.apk"
    echo "    Cài: adb install -r dist/cong-noi-bo.apk  (hoặc gửi file sang điện thoại rồi mở để cài)"
    echo "    Chỉ cần cài lại khi sửa code app hoặc sau khi sinh CA mới (./dev.sh certs --new-ca)." ;;
  apk-demo)       # APK bản phát hành để DEMO (chặn chụp màn hình): ./dev.sh apk-demo [127.0.0.1 | 10.0.2.2 | IP LAN]
    HOST="${1:-127.0.0.1}"
    BT="$(ls -d "${ANDROID_HOME:-$HOME/Android/Sdk}"/build-tools/*/ 2>/dev/null | sort -V | tail -1)"
    [ -x "${BT}apksigner" ] || { echo "Không tìm thấy apksigner trong Android SDK build-tools"; exit 1; }
    [ -f "$HOME/.android/debug.keystore" ] || { echo "Chưa có ~/.android/debug.keystore -> chạy ./dev.sh apk một lần trước"; exit 1; }
    echo "==> Build bản phát hành, máy chủ cố định https://$HOST:8443/ ..."
    (cd "$ROOT/android" && ./gradlew -q assembleRelease -Patbm.serverUrl="https://$HOST:8443/")
    mkdir -p "$ROOT/dist"
    OUT="$ROOT/dist/cong-noi-bo-demo-release.apk"
    "${BT}zipalign" -f -p 4 "$ROOT/android/app/build/outputs/apk/release/app-release-unsigned.apk" "$OUT.tmp"
    # Ký bằng khóa debug của máy này: CHỈ để demo, cài đè được lên bản debug. Bản giao thật ký bằng keystore riêng (docs/deploy.md).
    "${BT}apksigner" sign --ks "$HOME/.android/debug.keystore" --ks-pass pass:android --key-pass pass:android \
      --ks-key-alias androiddebugkey --out "$OUT" "$OUT.tmp"
    rm -f "$OUT.tmp" "$OUT.idsig"
    echo "==> APK: dist/cong-noi-bo-demo-release.apk  (máy chủ: $HOST — không sửa được trong app)"
    echo "    Cài: adb install -r dist/cong-noi-bo-demo-release.apk"
    echo "    127.0.0.1 = điện thoại cắm cáp (cần adb reverse tcp:8443 tcp:8443); 10.0.2.2 = máy ảo; IP LAN = cùng Wi-Fi." ;;
  seed)           # Nạp dữ liệu mẫu (chỉ thêm tài khoản/bài viết còn thiếu)
    need_venv; cd "$BACKEND" && "$PY" -m app.db.seed ;;
  test)           # Toàn bộ pytest (CSDL tạm, không đụng app.db). Thêm tham số pytest tùy ý.
    need_venv; cd "$BACKEND" && "$PY" -m pytest -q "$@" ;;
  test-fast)      # pytest dừng ở lỗi đầu tiên, in chi tiết
    need_venv; cd "$BACKEND" && "$PY" -m pytest -x -vv --tb=short "$@" ;;
  test-security)  # 5 kịch bản bảo mật cốt lõi (không cần server; dùng CSDL tạm, không đụng app.db)
    need_venv; cd "$BACKEND" && "$PY" run_security_tests.py ;;
  reset-db)       # XÓA app.db + tệp bằng chứng rồi nạp lại dữ liệu mẫu (hỏi xác nhận)
    need_venv
    read -r -p "Xóa toàn bộ dữ liệu trong backend/app.db và backend/uploads/evidences? [y/N] " ans
    if [ "$ans" = "y" ]; then
      rm -f "$BACKEND"/app.db "$BACKEND"/app.db-wal "$BACKEND"/app.db-shm
      find "$BACKEND/uploads/evidences" -type f -delete 2>/dev/null || true
      cd "$BACKEND" && "$PY" -m app.db.seed
    else echo "Đã hủy."; fi ;;
  flatten-kotlin) # Rút gọn thư mục Kotlin (bỏ com/atbm/app khỏi đường dẫn, giữ package)
    bash "$ROOT/scripts/flatten_kotlin_layout.sh" ;;
  clean)          # Xóa cache Python / pytest
    find "$BACKEND" -name __pycache__ -type d -prune -exec rm -rf {} +
    rm -rf "$BACKEND/.pytest_cache" "$ROOT/.pytest_cache" ;;
  help|-h|--help)
    echo "Cách dùng: ./dev.sh <lệnh> [tham số]"; echo
    awk '/^  [a-z|-]+\)[ \t]+#/ { name=$1; sub(/\)$/, "", name); sub(/^[^#]*# /, ""); printf "  \033[36m%-16s\033[0m %s\n", name, $0 }' "$0" ;;
  *)
    echo "Lệnh không hợp lệ: $cmd"; "$0" help; exit 1 ;;
esac
