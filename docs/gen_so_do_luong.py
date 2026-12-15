#!/usr/bin/env python3
"""Sinh docs/so-do-luong-chuc-nang.html: sơ đồ luồng (swimlane) từng chức năng + bảng giải thích bước.

Bố cục dọc: mỗi làn (tác nhân) là một cột, mỗi bước một hàng (trên -> dưới); mũi tên chỉ nối bước
liền kề nên luôn là đường thẳng hoặc khuỷu vuông bo r=8 nằm trong khe giữa hai hàng, không cắt qua hộp nào.
"""
import html
import sys

OUT = sys.argv[1] if len(sys.argv) > 1 else "docs/so-do-luong-chuc-nang.html"

# ---- Skin (theo giao diện dự án: xanh #2547D0, chữ slate) ----
PAPER = "#f7f7f5"
INK = "#0f172a"
MUTED = "#475569"
SOFT = "#526077"
ACCENT = "#2547d0"
ACCENT_TINT = "rgba(37,71,208,0.08)"
RULE = "rgba(15,23,42,0.12)"
SANS = "'Be Vietnam Pro', system-ui, sans-serif"
MONO = "'IBM Plex Mono', ui-monospace, monospace"

COL_W = 208          # độ rộng một làn (cột)
NODE_W = 184
NODE_H = 76
ROW_GAP = 28
PITCH = NODE_H + ROW_GAP
LEFT = 16
HEAD_H = 52          # hàng tiêu đề làn
TOP = 16

TREAT = {
    "input": ("rgba(71,85,105,0.10)", SOFT),
    "backend": ("#ffffff", INK),
    "store": ("rgba(15,23,42,0.05)", MUTED),
    "focal": (ACCENT_TINT, ACCENT),
}
LEGEND = [("input", "Người dùng thao tác"), ("backend", "Hệ thống xử lý"),
          ("store", "Lưu trữ"), ("focal", "Bước bảo mật then chốt")]


def esc(s):
    return html.escape(s, quote=True)


def svg_for(slug, title, desc, lanes, steps):
    """Swimlane dọc: mỗi làn một cột, các bước đi từ trên xuống (một hàng một bước)."""
    n = len(steps)
    width = LEFT * 2 + len(lanes) * COL_W
    body_top = TOP + HEAD_H
    height = body_top + 16 + n * PITCH - ROW_GAP + 16 + TOP
    lane_idx = {name: i for i, name in enumerate(lanes)}

    def node_box(i):
        col = lane_idx[steps[i][0]]
        x = LEFT + col * COL_W + (COL_W - NODE_W) // 2
        y = body_top + 16 + i * PITCH
        return x, y

    out = []
    out.append(f'<svg viewBox="0 0 {width} {height}" xmlns="http://www.w3.org/2000/svg" role="img" '
               f'aria-labelledby="{slug}-title {slug}-desc" style="min-width:{width}px;max-width:{int(width * 1.4)}px">')
    out.append(f'<title id="{slug}-title">{esc(title)}</title>')
    out.append(f'<desc id="{slug}-desc">{esc(desc)}</desc>')
    out.append(f'<defs><marker id="{slug}-arrow" markerWidth="8" markerHeight="6" refX="7" refY="3" orient="auto">'
               f'<polygon points="0 0, 8 3, 0 6" fill="{MUTED}"/></marker>'
               f'<marker id="{slug}-arrow-accent" markerWidth="8" markerHeight="6" refX="7" refY="3" orient="auto">'
               f'<polygon points="0 0, 8 3, 0 6" fill="{ACCENT}"/></marker></defs>')
    out.append(f'<rect width="{width}" height="{height}" fill="{PAPER}"/>')

    bottom = height - TOP
    for i, name in enumerate(lanes):
        x = LEFT + i * COL_W
        if i % 2 == 1:
            out.append(f'<rect x="{x}" y="{TOP}" width="{COL_W}" height="{bottom - TOP}" fill="rgba(15,23,42,0.03)"/>')
        out.append(f'<line x1="{x}" y1="{TOP}" x2="{x}" y2="{bottom}" stroke="{RULE}" stroke-width="1"/>')
        words = name.split("\n")
        ty = TOP + HEAD_H // 2 - (len(words) - 1) * 8 + 4
        for k, w in enumerate(words):
            out.append(f'<text x="{x + COL_W // 2}" y="{ty + k * 16}" fill="{INK}" font-size="12" font-weight="600" '
                       f'font-family="{SANS}" text-anchor="middle">{esc(w)}</text>')
    xr = LEFT + len(lanes) * COL_W
    out.append(f'<line x1="{xr}" y1="{TOP}" x2="{xr}" y2="{bottom}" stroke="{RULE}" stroke-width="1"/>')
    out.append(f'<line x1="{LEFT}" y1="{TOP}" x2="{xr}" y2="{TOP}" stroke="{RULE}" stroke-width="1"/>')
    out.append(f'<line x1="{LEFT}" y1="{body_top}" x2="{xr}" y2="{body_top}" stroke="{INK}" stroke-opacity="0.35" stroke-width="1"/>')
    out.append(f'<line x1="{LEFT}" y1="{bottom}" x2="{xr}" y2="{bottom}" stroke="{RULE}" stroke-width="1"/>')

    # Mũi tên (vẽ trước hộp): đáy hộp i -> đỉnh hộp i+1, khuỷu vuông giữa khe hai hàng
    for i in range(n - 1):
        ax, ay = node_box(i)
        bx, by = node_box(i + 1)
        focal = steps[i + 1][3] == "focal"
        color = ACCENT if focal else MUTED
        marker = f"{slug}-arrow-accent" if focal else f"{slug}-arrow"
        sx, sy = ax + NODE_W // 2, ay + NODE_H
        ex, ey = bx + NODE_W // 2, by
        if sx == ex:
            out.append(f'<line x1="{sx}" y1="{sy}" x2="{ex}" y2="{ey - 2}" stroke="{color}" stroke-width="1.2" marker-end="url(#{marker})"/>')
        else:
            my = sy + ROW_GAP // 2
            r = 8
            d = 1 if ex > sx else -1
            path = (f"M {sx},{sy} V {my - r} Q {sx},{my} {sx + d * r},{my} "
                    f"H {ex - d * r} Q {ex},{my} {ex},{my + r} V {ey - 2}")
            out.append(f'<path d="{path}" fill="none" stroke="{color}" stroke-width="1.2" marker-end="url(#{marker})"/>')

    for i, (lane, name, sub, kind) in enumerate(steps):
        x, y = node_box(i)
        fill, stroke = TREAT[kind]
        out.append(f'<rect x="{x}" y="{y}" width="{NODE_W}" height="{NODE_H}" rx="6" fill="{PAPER}"/>')
        out.append(f'<rect x="{x}" y="{y}" width="{NODE_W}" height="{NODE_H}" rx="6" fill="{fill}" stroke="{stroke}" stroke-width="1"/>')
        out.append(f'<rect x="{x + 8}" y="{y + 8}" width="16" height="14" rx="2" fill="{ACCENT if kind == "focal" else INK}"/>')
        out.append(f'<text x="{x + 16}" y="{y + 18}" fill="#ffffff" font-size="9" font-weight="600" font-family="{MONO}" text-anchor="middle">{i + 1}</text>')
        lines = name.split("\n")
        base = y + 42 if len(lines) == 1 else y + 36
        for k, ln in enumerate(lines):
            out.append(f'<text x="{x + 8}" y="{base + k * 15}" fill="{INK}" font-size="12" font-weight="600" font-family="{SANS}">{esc(ln)}</text>')
        out.append(f'<text x="{x + 8}" y="{y + NODE_H - 8}" fill="{SOFT}" font-size="9" font-family="{MONO}">{esc(sub)}</text>')
    out.append('</svg>')
    return "\n".join(out)


FLOWS = []


def flow(slug, title, intro, lanes, steps, table):
    FLOWS.append(dict(slug=slug, title=title, intro=intro, lanes=lanes, steps=steps, table=table))


# ===================== 1. ĐĂNG NHẬP =====================
flow("dang-nhap", "Đăng nhập và phiên làm việc",
     "Nhân viên, Ban Thanh tra, Ban Giám đốc đăng nhập ứng dụng bằng mã nhân viên và mật khẩu. "
     "Mọi yêu cầu sau đó mang JWT; máy chủ kiểm lại phiên và quyền ở từng API.",
     ["Người dùng", "Ứng dụng", "Máy chủ", "CSDL định danh"],
     [("Người dùng", "Nhập mã nhân viên\nvà mật khẩu", "LoginScreen", "input"),
      ("Ứng dụng", "Gửi qua HTTPS", "TLS + ghim chứng chỉ", "backend"),
      ("Máy chủ", "Chặn đoán\nmật khẩu", "login_throttle · 429", "backend"),
      ("CSDL định danh", "Đọc tài khoản", "users.password_hash", "store"),
      ("Máy chủ", "So mật khẩu\nthời gian hằng", "bcrypt + hash giả", "focal"),
      ("Máy chủ", "Kiểm khóa, quyền,\nmật khẩu tạm", "is_active · 72h", "backend"),
      ("Máy chủ", "Cấp JWT", "sub · role · ver", "backend"),
      ("Ứng dụng", "Giữ JWT trong RAM,\nbắt đổi nếu MK tạm", "RAM · must_change_password", "store"),
      ("Máy chủ", "Mọi API: kiểm JWT,\nphiên và quyền", "require_permission", "backend")],
     [("Người dùng", "Nhập mã nhân viên và mật khẩu.", "Ô mật khẩu ẩn ký tự; bản phát hành chặn chụp màn hình.", "—"),
      ("Ứng dụng", "Gửi <code>POST /api/v1/auth/login</code>.", "Chỉ HTTPS; bản phát hành ghim chứng chỉ máy chủ nên proxy chặn giữa không đọc được.", "Mất mạng → báo “Mất kết nối máy chủ”."),
      ("Máy chủ", "Kiểm số lần sai gần đây của mã nhân viên.", "Chống dò mật khẩu: sai nhiều lần bị tạm khóa, trả 429 kèm thời gian chờ.", "429 + Retry-After."),
      ("CSDL", "Tìm tài khoản theo mã nhân viên (<code>app.db</code> · Cụm 1).", "Chỉ lưu băm bcrypt, không lưu mật khẩu rõ.", "Không có tài khoản → vẫn đi tiếp bước 5 với hash giả."),
      ("Máy chủ", "So mật khẩu bằng bcrypt.", "Mã không tồn tại vẫn so với một hash giả → thời gian trả lời như nhau, không dò được mã nhân viên nào có thật.", "Sai → “Mã nhân viên hoặc mật khẩu không chính xác”."),
      ("Máy chủ", "Kiểm tài khoản bị khóa, vai trò có được dùng app, mật khẩu tạm còn hạn 72 giờ.", "Quản trị viên chỉ dùng cổng web; mật khẩu tạm hết hạn phải xin cấp lại.", "403 với lời nhắn liên hệ Quản trị viên."),
      ("Máy chủ", "Ký JWT chứa id, vai trò, <code>ver</code> = token_version.", "Đổi mật khẩu / bị khóa làm tăng token_version → mọi JWT cũ mất hiệu lực ngay.", "—"),
      ("Ứng dụng", "Giữ JWT trong <strong>RAM</strong> (không ghi xuống đĩa); nếu là mật khẩu tạm thì chuyển thẳng tới màn đổi mật khẩu.", "Đóng hẳn app hoặc đăng xuất là xóa phiên; mật khẩu tạm buộc đổi trước khi dùng.", "Bấm Hủy → đăng xuất."),
      ("Máy chủ", "Mỗi API kiểm chữ ký JWT, hạn, <code>ver</code>, cờ phải đổi mật khẩu và quyền của vai trò.", "Phân quyền RBAC + kiểm theo đối tượng (vd. chỉ thành viên mới đọc được nhóm).", "401 → app về màn đăng nhập; 403/404 → báo không có quyền.")])

# ===================== 2. BẢNG TIN =====================
flow("bang-tin", "Đăng bài và đọc bảng tin",
     "Bài viết có thể gửi toàn công ty hoặc một số phòng ban, kèm tệp, yêu cầu xác nhận đã đọc; "
     "nhân viên được đăng ẩn danh trong hạn mức.",
     ["Nhân viên", "Ứng dụng", "Máy chủ", "CSDL định danh"],
     [("Nhân viên", "Soạn bài, chọn\nngười nhận", "phòng ban · ẩn danh", "input"),
      ("Ứng dụng", "Gửi bài kèm JWT", "POST /posts", "backend"),
      ("Máy chủ", "Kiểm quyền và\ngiới hạn tần suất", "POST_CREATE · 5/phút", "backend"),
      ("Máy chủ", "Bài ẩn danh: trừ\nlượt, niêm phong tên", "5/ngày · 2 phần khóa", "focal"),
      ("CSDL định danh", "Lưu bài (app.db)", "posts · audience", "store"),
      ("Ứng dụng", "Tải tệp đính kèm", "uploads/docs/*.bin", "store"),
      ("Máy chủ", "Lọc bài theo\nphòng ban người xem", "GET /posts", "backend"),
      ("Ứng dụng", "Hiển thị có\nchữ chìm động", "mã NV + thời gian", "input")],
     [("Nhân viên", "Nhấn “Chia sẻ thông báo hoặc ý kiến…”, nhập tiêu đề, nội dung, chọn phòng ban (trống = toàn công ty), tệp, tùy chọn ẩn danh.", "Bài ẩn danh không cho kèm tệp (tệp có thể lộ người gửi).", "—"),
      ("Ứng dụng", "Gửi bài với JWT trong header.", "HTTPS + JWT.", "Lỗi mạng → báo, giữ nguyên nội dung đang soạn."),
      ("Máy chủ", "Kiểm quyền đăng bài; quyền ghim / yêu cầu xác nhận chỉ cho Ban Giám đốc, Quản trị; tối đa 5 bài thường mỗi phút.", "Chống spam bằng đếm theo người, nguyên tử trong CSDL.", "429 “gửi quá nhanh”."),
      ("Máy chủ", "Nếu ẩn danh: trừ 1 lượt (tối đa 5/ngày, chung với tin nhắn nhóm) và mã hóa danh tính tách 2 phần (Ban Giám đốc / Ban Thanh tra).", "Không ai một mình mở được tên người đăng; quota chỉ lưu ngày, không lưu giờ.", "Hết lượt → 429."),
      ("CSDL", "Lưu bài, danh sách phòng ban nhận, phần danh tính đã niêm phong vào <code>app.db</code> (Cụm 1).", "Bài ẩn danh không có author_id rõ.", "—"),
      ("Ứng dụng", "Tải từng tệp lên bài vừa tạo; server mã hóa AES-256-GCM và ghi ra ổ đĩa <code>uploads/docs/&lt;uid&gt;.bin</code>.", "Máy chủ kiểm đuôi + nội dung thật (≤ 10 MB), tẩy EXIF ảnh trước khi mã hóa ghi đĩa.", "Tệp sai loại → đăng bài vẫn thành công, báo số tệp lỗi."),
      ("Máy chủ", "Trả bài toàn công ty + bài gửi phòng ban của người xem; kèm bình luận, trạng thái đã đọc.", "Kiểm theo đối tượng: không xem được bài của phòng khác.", "—"),
      ("Ứng dụng", "Hiển thị thẻ bài, “Xem thêm”, bình luận, “Tôi đã đọc”, “Ai đã đọc?”.", "Chữ chìm ghi mã nhân viên + thời gian để truy ra ảnh chụp bằng máy khác.", "—")])

# ===================== 3. TRÒ CHUYỆN =====================
flow("tro-chuyen", "Trò chuyện và báo tin nhắn mới",
     "Tin nhắn riêng và nhóm được mã hóa khi lưu; người nhận biết có tin mới nhờ số tin chưa đọc "
     "trên tab Trò chuyện và trong danh sách.",
     ["Người gửi", "Máy chủ", "CSDL định danh", "Người nhận"],
     [("Người gửi", "Nhập tin\n(thường / ẩn danh)", "ChatScreen", "input"),
      ("Máy chủ", "Kiểm thành viên\nvà tần suất", "30 tin/phút", "backend"),
      ("Máy chủ", "Mã hóa phong bì\ntin nhắn", "DEK · AES-256-GCM", "focal"),
      ("CSDL định danh", "Lưu bản mã (app.db)", "ẩn danh: không sender_id", "store"),
      ("Máy chủ", "Dời mốc đã đọc\ncủa người gửi", "last_read_message_id", "backend"),
      ("Người nhận", "Hỏi số tin\nchưa đọc mỗi 10 giây", "GET /chat/unread-count", "input"),
      ("Người nhận", "Thấy huy hiệu,\ncuộc trò chuyện in đậm", "unread_count · preview", "input"),
      ("Máy chủ", "Mở trò chuyện: giải\nmã, đánh dấu đã đọc", "GET …/messages", "backend")],
     [("Người gửi", "Gõ tin, bấm gửi; trong nhóm có thể bật mặt nạ để gửi ẩn danh.", "Tin ẩn danh của mình chỉ được nhớ trong bộ nhớ (không ghi ra máy).", "—"),
      ("Máy chủ", "Kiểm người gửi là thành viên cuộc trò chuyện; tin thường tối đa 30/phút; tin ẩn danh trừ hạn mức 5/ngày.", "Kiểm theo đối tượng: người ngoài nhóm nhận 404.", "429 → “gửi quá nhanh” / “hết lượt ẩn danh”."),
      ("Máy chủ", "Mỗi tin một khóa DEK ngẫu nhiên; nội dung mã hóa AES-256-GCM, DEK được bọc bằng khóa chính; ràng buộc mã cuộc trò chuyện + mã tin.", "Lộ tệp CSDL không đọc được tin; tráo bản mã sang cuộc khác thì giải mã thất bại.", "—"),
      ("CSDL", "Lưu bản mã. Tin ẩn danh không lưu người gửi; danh tính niêm phong 2 phần.", "Quản trị viên CSDL không biết ai gửi tin ẩn danh.", "—"),
      ("Máy chủ", "Mốc đã đọc của người gửi dời lên tin vừa gửi (tin của mình không tính là mới).", "Mốc chỉ tăng, không lùi.", "—"),
      ("Người nhận", "App hỏi tổng số tin chưa đọc mỗi 10 giây; danh sách trò chuyện tự tải lại mỗi 5 giây.", "Có JWT, chỉ đếm các cuộc người đó là thành viên.", "Mất mạng → giữ số cũ, thử lại."),
      ("Người nhận", "Tab Trò chuyện có số đỏ; cuộc trò chuyện có tin mới in đậm, có số, xem trước tin cuối, lên đầu danh sách.", "Xem trước tin ẩn danh chỉ hiện “Ẩn danh: …”.", "—"),
      ("Máy chủ", "Mở cuộc trò chuyện: giải mã tin, dời mốc đã đọc lên tin mới nhất → số chưa đọc về 0.", "Người mới vào nhóm bắt đầu từ mốc hiện tại, không bị báo cả lịch sử.", "Đang đọc tin cũ → hiện nút “N tin mới” thay vì tự cuộn.")])

# ===================== 4. GỬI TỐ GIÁC =====================
flow("gui-to-giac", "Gửi tố giác ẩn danh (chữ ký mù)",
     "Máy chủ xác nhận người gửi là nhân viên thật (để chống spam) nhưng không thể nối hồ sơ với người gửi: "
     "hai cụm máy chủ tách biệt, chữ ký mù, thời gian làm tròn.",
     ["Ứng dụng\nngười tố giác", "Máy chủ\nđịnh danh (JWT)", "Máy chủ ẩn danh\n(không JWT)", "CSDL ẩn danh"],
     [("Ứng dụng\nngười tố giác", "Soạn, làm sạch\nsiêu dữ liệu tệp", "EXIF · GPS · tên tệp", "input"),
      ("Ứng dụng\nngười tố giác", "Mã hóa gửi riêng\nBan Thanh tra", "ECIES P-256", "backend"),
      ("Ứng dụng\nngười tố giác", "Sinh mã hồ sơ,\nlàm mù thông điệp", "case_token · blind", "backend"),
      ("Máy chủ\nđịnh danh (JWT)", "Trừ lượt trong\ntuần rồi ký mù", "RSABSSA · 5/tuần", "focal"),
      ("Ứng dụng\nngười tố giác", "Gỡ mù, chờ\nngẫu nhiên", "20–60 giây", "backend"),
      ("Máy chủ ẩn danh\n(không JWT)", "Kiểm chữ ký,\nmã hóa tệp", "s^e mod N = H(m)", "focal"),
      ("CSDL ẩn danh", "Lưu DB Cụm 2 &\ntệp .enc trên đĩa", "app.db · uploads/*.enc", "store"),
      ("Ứng dụng\nngười tố giác", "Lưu máy khách:\nkho mã hóa riêng", "SQLCipher · Keystore", "store")],
     [("Ứng dụng", "Chọn loại vấn đề, tiêu đề, mô tả, bằng chứng; xem lại ở bước 2.", "Xóa EXIF/GPS/thiết bị trong ảnh, video, ghi âm và đổi tên tệp trước khi gửi; xóa bản tạm ở <code>cacheDir</code> sau khi gửi.", "Tệp không đọc được → báo, không gửi."),
      ("Ứng dụng", "Mã hóa tiêu đề + mô tả bằng ECIES (P-256, HKDF-SHA256, AES-256-GCM) với khóa công khai Ban Thanh tra.", "Chỉ Ban Thanh tra giải mã được; máy chủ chỉ thấy bản mã.", "—"),
      ("Ứng dụng", "Sinh <code>case_token</code> ngẫu nhiên + cặp khóa ECDSA của hồ sơ; băm thông điệp (loại, bản mã, mã hồ sơ, khóa công khai, SHA-256 từng tệp) và làm mù.", "Máy chủ ký không nhìn thấy nội dung thật.", "—"),
      ("Máy chủ định danh", "Kiểm JWT, trừ 1 lượt xin chữ ký trong tuần (tối đa 5 lượt/tuần, nguyên tử), ký lên bản đã làm mù.", "Biết “NV001 xin 1 chữ ký tuần này” (bảng <code>blind_sign_quotas</code> chỉ lưu <code>YYYYWW</code>, không timestamp) nên không biết dùng cho hồ sơ nào.", "Hết lượt → 429; không trừ lượt nếu ký lỗi."),
      ("Ứng dụng", "Gỡ mù thành chữ ký hợp lệ; chờ ngẫu nhiên 20–60 giây (đếm ngược trên màn hình) rồi mới gửi qua kết nối TCP/TLS riêng.", "Thời điểm xin chữ ký và thời điểm nộp hồ sơ không khớp nhau → không đối chiếu được.", "Đang gửi: chặn Back, ẩn thanh điều hướng."),
      ("Máy chủ ẩn danh", "Nhận hồ sơ KHÔNG kèm JWT; kiểm mã hồ sơ đủ mạnh, trường không chứa “|”; dựng lại thông điệp và kiểm chữ ký mù.", "Nếu sai chữ ký thì xóa ngay tệp vừa ghi (<code>discard</code>); không ghi log IP/User-Agent.", "Sai chữ ký → 400, không lưu gì."),
      ("CSDL & Ổ đĩa (Server)", "Lưu bản mã hồ sơ và tham chiếu vào <strong>Cụm 2 trong <code>app.db</code></strong> (<code>created_bucket</code> làm tròn giờ); tệp bằng chứng được mã hóa AES-256-GCM + bọc ECIES thành <code>uploads/evidences/&lt;uuid&gt;.enc</code> trên ổ đĩa.", "Cụm 2 tách biệt với Cụm 1, không có cột nào trỏ về nhân viên; không phục vụ tĩnh thư mục uploads.", "—"),
      ("Kho máy khách (Client)", "Lưu <code>case_token</code>, khóa riêng hồ sơ, tiêu đề gốc vào kho <strong>SQLCipher</strong> riêng của tài khoản trên điện thoại (<code>vault_&lt;ownerId&gt;.db</code>).", "Khóa mở kho bọc bằng Android Keystore; chặn cloud-backup/chuyển máy; xóa nhanh được (sơ đồ 9).", "—")])

# ===================== 5. THEO DÕI HỒ SƠ =====================
flow("theo-doi-ho-so", "Theo dõi hồ sơ và trao đổi mã hóa đầu cuối",
     "Người tố giác xem tiến độ và trao đổi với Ban Thanh tra chỉ bằng mã hồ sơ cất trong máy; "
     "mọi tin đều được mã hóa và ký.",
     ["Ứng dụng\nngười tố giác", "Máy chủ ẩn danh", "Ban Thanh tra"],
     [("Ứng dụng\nngười tố giác", "Hỏi trạng thái\nbằng mã hồ sơ", "không JWT", "input"),
      ("Máy chủ ẩn danh", "Trả trạng thái và\ntin (ẩn trường nội bộ)", "GET /cases/{token}", "backend"),
      ("Ứng dụng\nngười tố giác", "So với kho, báo\nthông báo trung tính", "VISIBILITY_SECRET", "backend"),
      ("Ứng dụng\nngười tố giác", "Kiểm chữ ký phản\nhồi rồi giải mã", "ECDSA · ECIES", "focal"),
      ("Ứng dụng\nngười tố giác", "Trả lời: mã hóa\nvà ký bằng khóa hồ sơ", "ECIES + ECDSA", "input"),
      ("Máy chủ ẩn danh", "Kiểm chủ hồ sơ,\nchống gửi lại", "409 nếu trùng bản mã", "focal"),
      ("Ban Thanh tra", "Đọc trên cổng web\nnội bộ", "giải mã bằng khóa TT", "input")],
     [("Ứng dụng", "Khi mở app / tab Hồ sơ / bấm làm mới: hỏi trạng thái từng hồ sơ trong kho.", "Không gửi JWT, không gửi mã máy → máy chủ không biết ai đang hỏi.", "Mất mạng → giữ trạng thái cũ."),
      ("Máy chủ ẩn danh", "Trả trạng thái, tin nhắn, bằng chứng của hồ sơ.", "Ẩn bản sao nội bộ của Thanh tra; không ghi log mã hồ sơ.", "Sai mã → 404 chung chung."),
      ("Ứng dụng", "So số tin, trạng thái với kho; có phản hồi mới → bật chấm đỏ tab Hồ sơ và một thông báo trung tính.", "Thông báo không có mã hồ sơ, không nhắc “tố giác”, không hiện trên màn hình khóa.", "—"),
      ("Ứng dụng", "Kiểm chữ ký số của Ban Thanh tra trên phản hồi rồi mới giải mã và hiện.", "Kẻ ghi được vào CSDL cũng không giả danh Thanh tra được.", "Chữ ký sai → không hiện tin."),
      ("Ứng dụng", "Mã hóa tin trả lời (ECIES tới khóa Thanh tra) và ký bằng khóa riêng ECDSA của hồ sơ; đồng thời lưu bản gốc vào bảng <code>vault_sent_messages</code> trong kho SQLCipher trên điện thoại để người gửi đọc lại.", "Chỉ người giữ khóa riêng hồ sơ (người tố giác) mới gửi được tin; bản sao chỉ nằm trong kho mã hóa trên máy (bị xóa khi kích hoạt Panic PIN).", "—"),
      ("Máy chủ ẩn danh", "Kiểm chữ ký với khóa công khai đã lưu lúc nộp; từ chối nếu bản mã đã có (gói tin cũ gửi lại).", "So bản mã chứ không so chữ ký (chữ ký ECDSA có thể biến đổi mà vẫn hợp lệ).", "Sai chữ ký → 400; trùng → 409."),
      ("Ban Thanh tra", "Thấy tin mới trong chi tiết hồ sơ trên cổng web.", "Giải mã phía máy chủ nội bộ bằng khóa riêng của Ban Thanh tra.", "—")])

# ===================== 6. THANH TRA XỬ LÝ =====================
flow("thanh-tra-xu-ly", "Ban Thanh tra xử lý hồ sơ trên cổng web",
     "Cổng web quản trị chỉ mở trong mạng nội bộ. Ban Thanh tra giải mã, xem bằng chứng, đổi trạng thái "
     "và gửi phản hồi đã ký.",
     ["Ban Thanh tra\n(trình duyệt)", "Caddy\n(cổng vào)", "Máy chủ", "CSDL"],
     [("Ban Thanh tra\n(trình duyệt)", "Mở /admin,\nđăng nhập", "mạng nội bộ", "input"),
      ("Caddy\n(cổng vào)", "Chặn /admin từ\nInternet", "remote_ip nội bộ", "focal"),
      ("Máy chủ", "Phiên cookie và\nquyền xem hồ sơ", "HttpOnly · CASE_VIEW", "backend"),
      ("Máy chủ", "Giải mã hồ sơ\nbằng khóa Thanh tra", "ECIES · khóa EC", "focal"),
      ("Ban Thanh tra\n(trình duyệt)", "Xem bằng chứng,\nđổi trạng thái", "lightbox · status", "input"),
      ("Máy chủ", "Mã hóa và ký\nphản hồi", "ECIES + ECDSA", "backend"),
      ("CSDL", "Lưu phản hồi và\nnhật ký kiểm toán", "audit_logs", "store")],
     [("Ban Thanh tra", "Mở cổng web quản trị, đăng nhập bằng mã nhân viên.", "Đăng nhập web cũng dùng so mật khẩu thời gian hằng và chặn đoán mật khẩu.", "—"),
      ("Caddy", "Reverse proxy chỉ cho đường dẫn /admin và API cán bộ đi qua nếu đến từ mạng nội bộ.", "Kẻ tấn công từ Internet không chạm được trang quản trị.", "Ngoài mạng nội bộ → 403/404."),
      ("Máy chủ", "Phiên cookie HttpOnly, SameSite; kiểm vai trò có quyền xem hồ sơ (Ban Thanh tra).", "Ban Giám đốc / Quản trị không đọc được nội dung hồ sơ.", "Hết phiên → về trang đăng nhập."),
      ("Máy chủ", "Bấm xem: giải mã tiêu đề, mô tả, tin nhắn bằng khóa riêng EC của Ban Thanh tra.", "Khóa riêng chỉ nằm ở máy chủ nội bộ; trang không lưu bản rõ vào bộ nhớ đệm.", "—"),
      ("Ban Thanh tra", "Xem ảnh bằng chứng trong khung lớn, tải về; chuyển trạng thái (đang xử lý, đã xác minh, đóng).", "Mọi thao tác ghi nhật ký kiểm toán.", "—"),
      ("Máy chủ", "Phản hồi được mã hóa tới khóa hồ sơ và ký bằng khóa Ban Thanh tra.", "App người tố giác kiểm chữ ký trước khi hiện (sơ đồ 5).", "—"),
      ("CSDL", "Lưu phản hồi; ghi ai, làm gì, lúc nào vào nhật ký kiểm toán.", "Có dấu vết để hậu kiểm việc xử lý hồ sơ.", "—")])

# ===================== 7. MỞ DANH TÍNH =====================
flow("mo-danh-tinh", "Mở danh tính nội dung ẩn danh bị báo cáo",
     "Bài viết hoặc tin nhắn ẩn danh chỉ được mở tên khi bị báo cáo VÀ cả Ban Giám đốc lẫn Ban Thanh tra "
     "cùng đồng ý — không một ai mở được một mình.",
     ["Nhân viên", "Máy chủ", "Ban Giám đốc", "Ban Thanh tra"],
     [("Nhân viên", "Báo cáo nội dung\nẩn danh vi phạm", "lý do ≥ 5 ký tự", "input"),
      ("Máy chủ", "Ghi báo cáo,\nđưa vào kiểm duyệt", "message_reports", "backend"),
      ("Ban Giám đốc", "Xem xét, đồng ý\nkèm lý do", "IDENTITY_APPROVE", "input"),
      ("Máy chủ", "Ghi phê duyệt 1/2\nvà nhật ký", "unmask_approvals", "backend"),
      ("Ban Thanh tra", "Xem xét, đồng ý\nkèm lý do", "IDENTITY_APPROVE", "input"),
      ("Máy chủ", "Đủ 2 vai trò: ghép\nkhóa, giải mã tên", "2 phần khóa", "focal"),
      ("Ban Giám đốc", "Thấy người gửi\ncủa đúng nội dung đó", "chỉ nội dung bị báo cáo", "input")],
     [("Nhân viên", "Nhấn giữ tin (hoặc ⋮ trên bài) → Báo cáo, chọn lý do gợi ý hoặc tự ghi.", "Người bị báo cáo không biết ai báo cáo.", "Báo cáo trùng → báo đã báo cáo rồi."),
      ("Máy chủ", "Lưu báo cáo; nội dung xuất hiện trong mục Kiểm duyệt của Ban Giám đốc và Ban Thanh tra.", "Chỉ nội dung ẩn danh đã bị báo cáo mới được xin mở danh tính.", "—"),
      ("Ban Giám đốc", "Mở Kiểm duyệt, đọc nội dung, bấm đồng ý mở danh tính kèm lý do.", "Lý do bắt buộc để hậu kiểm.", "—"),
      ("Máy chủ", "Ghi phê duyệt theo vai trò (mỗi vai trò một lần) + nhật ký kiểm toán.", "Một vai trò không phê duyệt 2 lần được (ràng buộc duy nhất).", "Trùng → 409."),
      ("Ban Thanh tra", "Làm tương tự, độc lập với Ban Giám đốc.", "Hai bên kiểm soát lẫn nhau.", "—"),
      ("Máy chủ", "Khi có đủ phê duyệt của cả hai vai trò: ghép 2 phần khóa (một phần do mỗi bên giữ) để giải mã danh tính người gửi.", "Danh tính mã hóa sẵn lúc gửi; thiếu một bên thì không có đủ khóa.", "Chưa đủ → chỉ hiện “đã có 1/2 phê duyệt”."),
      ("Ban Giám đốc / Thanh tra", "Thấy tên, mã nhân viên người gửi của đúng nội dung bị báo cáo.", "Các nội dung ẩn danh khác của cùng người vẫn ẩn.", "—")])

# ===================== 8. QUẢN TRỊ TÀI KHOẢN =====================
flow("quan-tri", "Quản trị tài khoản và mật khẩu tạm",
     "Quản trị viên tạo tài khoản và đặt lại mật khẩu trên cổng web nội bộ; mật khẩu tạm ngẫu nhiên, "
     "có hạn, buộc đổi ở lần đăng nhập đầu.",
     ["Quản trị viên", "Máy chủ", "CSDL định danh", "Nhân viên"],
     [("Quản trị viên", "Tạo tài khoản / đặt\nlại mật khẩu", "/admin/users", "input"),
      ("Máy chủ", "Kiểm quyền và\nvai trò được gán", "USER_MANAGE", "backend"),
      ("Máy chủ", "Sinh mật khẩu tạm\nngẫu nhiên, hạn 72 giờ", "secrets · bcrypt", "focal"),
      ("CSDL định danh", "Lưu băm, thu hồi\nphiên cũ, nhật ký", "token_version + 1", "store"),
      ("Quản trị viên", "Trao mật khẩu tạm\ntrực tiếp", "hiện một lần", "input"),
      ("Nhân viên", "Đăng nhập, bị buộc\nđổi mật khẩu", "must_change_password", "input"),
      ("Máy chủ", "Kiểm mật khẩu mới,\nthu hồi phiên khác", "≥ 8 · chữ + số", "backend")],
     [("Quản trị viên", "Trang Người dùng: tạo tài khoản (mã, tên, phòng ban, vai trò) hoặc “Đặt lại mật khẩu”; khóa / mở khóa có hộp xác nhận.", "Chỉ truy cập được từ mạng nội bộ (Caddy).", "—"),
      ("Máy chủ", "Kiểm quyền quản lý người dùng; chỉ gán được các vai trò cho phép qua web.", "Không tự nâng mình thành vai trò khác ngoài danh sách.", "403."),
      ("Máy chủ", "Sinh mật khẩu tạm ngẫu nhiên, hạn 72 giờ, đánh dấu phải đổi.", "Không dùng mật khẩu mặc định chung; hết hạn thì vô dụng.", "—"),
      ("CSDL", "Lưu băm bcrypt; tăng token_version để mọi phiên cũ bị đăng xuất; ghi nhật ký “Đặt lại mật khẩu”.", "Người đang giữ phiên cũ (nếu bị lộ) mất quyền ngay.", "—"),
      ("Quản trị viên", "Mật khẩu tạm hiện một lần trên màn hình để trao trực tiếp cho nhân viên.", "Không gửi qua kênh khác, không lưu lại.", "—"),
      ("Nhân viên", "Đăng nhập bằng mật khẩu tạm → app chuyển thẳng tới màn đổi mật khẩu.", "Quản trị viên biết mật khẩu tạm nhưng không biết mật khẩu thật sau đó.", "Quá 72 giờ → phải xin cấp lại."),
      ("Máy chủ", "Kiểm mật khẩu mới ≥ 8 ký tự, có chữ và số, không chứa mã nhân viên, khác mật khẩu cũ; tăng token_version.", "Mọi thiết bị khác đăng nhập tài khoản này bị đăng xuất.", "Không đạt → báo lý do cụ thể.")])

# ===================== 9. XÓA NHANH =====================
flow("xoa-nhanh", "Xóa nhanh dữ liệu tố giác trên máy",
     "Khi bị ép mở máy, người tố giác xóa mọi dấu vết tố giác của tài khoản mình bằng mã khẩn cấp; "
     "dữ liệu bị hủy bằng cách xóa khóa (crypto-shredding).",
     ["Nhân viên", "Ứng dụng", "Kho khóa\n(Keystore)", "Kho SQLCipher"],
     [("Nhân viên", "Hồ sơ → ⋮ → Xóa\nnhanh, nhập mã", "6–8 chữ số", "input"),
      ("Ứng dụng", "Kiểm mã khẩn cấp", "PBKDF2-SHA256", "backend"),
      ("Kho khóa\n(Keystore)", "Xóa khóa mở kho\ncủa tài khoản", "crypto-shredding", "focal"),
      ("Kho SQLCipher", "Ghi đè ngẫu nhiên\nvà xóa tệp kho", "shred · AES-256", "store"),
      ("Ứng dụng", "Gỡ thông báo,\nxóa phiên", "cancelAll · VaultOwner", "backend"),
      ("Ứng dụng", "Về màn đăng nhập,\nkhông để lại dấu", "không toast", "input")],
     [("Nhân viên", "Vào tab Hồ sơ → ⋮ → Xóa nhanh dữ liệu, nhập mã khẩn cấp (mặc định 999999, nên đổi ngay qua ⋮ → Đặt mã khẩn cấp).", "Mỗi tài khoản một mã riêng.", "Mã sai → báo sai, không xóa."),
      ("Ứng dụng", "Băm mã nhập vào bằng PBKDF2-HMAC-SHA256 + salt, so với băm đã lưu.", "Không lưu mã rõ; so sánh thời gian hằng.", "—"),
      ("Kho khóa", "Xóa bản bọc của khóa mở kho (khóa này được bọc bởi khóa AES trong Android Keystore).", "Không còn khóa → kho không thể giải mã, kể cả khi ai đó đã sao chép tệp trước đó.", "—"),
      ("Kho SQLCipher", "Ghi đè byte ngẫu nhiên (<code>shred</code>) rồi xóa tệp <code>vault_&lt;ownerId&gt;.db</code> cùng <code>-journal/-wal/-shm</code> (cả hồ sơ lẫn tin nhắn đã gửi); kho của tài khoản khác trên cùng máy không bị ảnh hưởng.", "Bản sao còn sót (nếu có) chỉ là dữ liệu ngẫu nhiên không có khóa giải mã.", "—"),
      ("Ứng dụng", "Gỡ mọi thông báo đang hiện, xóa phiên đăng nhập.", "Không còn thông báo gợi ý đã có tố giác.", "—"),
      ("Ứng dụng", "Quay về màn đăng nhập như vừa mở app; không hiện thông báo “đã xóa”.", "Người ép buộc không thấy dấu hiệu vừa có dữ liệu bị xóa.", "—")])


CSS = """
*,*::before,*::after{box-sizing:border-box;margin:0;padding:0}
:root{--paper:%s;--ink:%s;--muted:%s;--accent:%s;--rule:rgba(15,23,42,.12);
--sans:'Be Vietnam Pro',system-ui,sans-serif;--serif:'Noto Serif',Georgia,serif;--mono:'IBM Plex Mono',ui-monospace,monospace}
body{font-family:var(--sans);background:var(--paper);color:var(--ink);line-height:1.55;padding:3rem 1.5rem}
.page{max-width:1880px;margin:0 auto}
.eyebrow{font-family:var(--mono);font-size:.72rem;font-weight:500;letter-spacing:.14em;text-transform:uppercase;color:var(--muted);margin-bottom:.5rem}
h1{font-family:var(--serif);font-weight:400;font-size:clamp(1.7rem,2.6vw + .8rem,2.4rem);line-height:1.15;letter-spacing:-.01em;margin-bottom:.8rem}
.lead{max-width:760px;color:var(--muted);margin-bottom:1.6rem}
nav.toc{display:grid;grid-template-columns:repeat(auto-fill,minmax(250px,1fr));gap:.4rem 1.5rem;margin-bottom:3rem;padding:1rem 0;border-top:1px solid var(--rule);border-bottom:1px solid var(--rule)}
nav.toc a{color:var(--ink);text-decoration:none;font-size:.95rem}
nav.toc a span{font-family:var(--mono);color:var(--accent);margin-right:.5rem}
nav.toc a:hover{color:var(--accent)}
section{margin-bottom:4rem;scroll-margin-top:1rem}
h2{font-family:var(--serif);font-weight:400;font-size:1.6rem;line-height:1.2;margin-bottom:.4rem}
h2 small{font-family:var(--mono);font-size:.8rem;color:var(--accent);margin-right:.6rem;vertical-align:middle}
section > p{max-width:780px;color:var(--muted);margin-bottom:1rem}
.flow{display:block}
.figure{overflow-x:auto;border:1px solid var(--rule);border-radius:8px;background:var(--paper);margin-bottom:1.2rem;align-self:start}
.figure svg{display:block;margin:0 auto;width:100%%}
ol.steps{list-style:none;counter-reset:none}
ol.steps li{display:grid;grid-template-columns:2rem 1fr;gap:0 .6rem;padding:.75rem 0;border-bottom:1px solid var(--rule)}
ol.steps li:first-child{border-top:1px solid var(--ink)}
.num{font-family:var(--mono);font-weight:600;color:#fff;background:var(--ink);border-radius:3px;font-size:.75rem;height:1.35rem;display:flex;align-items:center;justify-content:center;margin-top:.15rem}
.num.focal{background:var(--accent)}
.who{font-weight:600;font-size:.82rem;color:var(--muted);text-transform:none;margin-bottom:.1rem}
.what{font-size:.95rem}
.meta{display:grid;grid-template-columns:5.2rem 1fr;gap:.15rem .5rem;margin-top:.35rem;font-size:.86rem;color:var(--muted)}
.meta b{font-family:var(--mono);font-size:.68rem;font-weight:500;letter-spacing:.08em;text-transform:uppercase;padding-top:.2rem}
.meta b.sec{color:var(--accent)}
.legend{display:flex;flex-wrap:wrap;gap:.4rem 1.6rem;margin:-.6rem 0 1.6rem;font-size:.88rem;color:var(--muted)}
.legend span{display:inline-flex;align-items:center;gap:.5rem}
.legend i{display:inline-block;width:20px;height:12px;border-radius:2px;border:1px solid}
@media (min-width:1400px){.flow{display:grid;grid-template-columns:minmax(868px,1.25fr) minmax(0,1fr);gap:2.5rem}
.figure{position:sticky;top:1rem;margin-bottom:0;max-height:calc(100vh - 2rem);overflow:auto}}
code{font-family:var(--mono);font-size:.85em;background:rgba(37,71,208,.07);padding:0 .25em;border-radius:3px}
.storage-table-wrap{overflow-x:auto;background:#fff;border:1px solid var(--rule);border-radius:8px;margin-bottom:1.5rem}
table.storage-table{width:100%%;border-collapse:collapse;font-size:.9rem;min-width:760px}
table.storage-table th{text-align:left;font-family:var(--mono);font-size:.72rem;text-transform:uppercase;letter-spacing:.06em;color:var(--muted);background:rgba(15,23,42,.03);padding:.75rem 1rem;border-bottom:1px solid var(--ink)}
table.storage-table td{padding:.75rem 1rem;border-bottom:1px solid var(--rule);vertical-align:top;color:var(--ink)}
table.storage-table tr:last-child td{border-bottom:none}
table.storage-table td:first-child{font-weight:600;white-space:nowrap}
.tag{display:inline-block;font-family:var(--mono);font-size:.7rem;font-weight:600;padding:.1rem .45rem;border-radius:4px;margin-right:.25rem;vertical-align:middle}
.tag-srv{background:rgba(37,71,208,.1);color:var(--accent)}
.tag-cli{background:rgba(15,159,110,.12);color:#0b6b4a}
.tag-both{background:rgba(194,122,10,.14);color:#8a5300}
.storage-map{display:grid;grid-template-columns:repeat(auto-fit,minmax(340px,1fr));gap:1.25rem;margin-bottom:3rem}
.storage-card{background:#fff;border:1px solid var(--rule);border-radius:8px;padding:1.15rem 1.35rem}
.storage-card h3{font-size:1.02rem;font-weight:600;margin-bottom:.7rem;display:flex;align-items:center;gap:.5rem}
.storage-card h3 small{font-family:var(--mono);font-size:.7rem;color:var(--accent);text-transform:uppercase;letter-spacing:.08em}
.storage-card ul{list-style:none}
.storage-card li{padding:.48rem 0;border-top:1px solid var(--rule);font-size:.9rem;color:var(--ink)}
.storage-card li span{display:block;font-size:.82rem;color:var(--muted);margin-top:.15rem}
footer{color:var(--muted);font-size:.85rem;border-top:1px solid var(--rule);padding-top:1rem}
@media print{body{padding:0}section{break-inside:avoid-page}.figure{position:static;max-height:none}.figure{border:none}}
""" % (PAPER, INK, MUTED, ACCENT)

parts = []
parts.append("<!DOCTYPE html>\n<html lang=\"vi\">\n<head>\n<meta charset=\"UTF-8\">\n"
             "<meta name=\"viewport\" content=\"width=device-width, initial-scale=1.0\">\n"
             "<title>Sơ đồ luồng chức năng · Cổng Nội Bộ</title>\n"
             "<link href=\"https://fonts.googleapis.com/css2?family=Be+Vietnam+Pro:wght@400;500;600&family=IBM+Plex+Mono:wght@400;500;600&family=Noto+Serif:ital@0;1&display=swap\" rel=\"stylesheet\">\n"
             f"<style>{CSS}</style>\n</head>\n<body>\n<div class=\"page\">\n")
parts.append('<p class="eyebrow">Swimlane · Cổng Nội Bộ (ATBM)</p>\n<h1>Sơ đồ luồng từng chức năng</h1>\n'
             '<p class="lead">Mỗi sơ đồ đọc từ trên xuống; mỗi cột là một tác nhân (người hoặc thành phần hệ thống), số trong ô là thứ tự bước. '
             'Ô viền xanh là bước bảo mật then chốt của luồng. Danh sách bên cạnh giải thích từng bước: việc xảy ra, '
             'kỹ thuật an toàn được dùng và điều xảy ra khi có lỗi. Chi tiết kỹ thuật: <code>docs/ky-thuat-atbm.md</code>.</p>\n')
parts.append('<div class="legend">' + ''.join(
    f'<span><i style="background:{TREAT[k][0]};border-color:{TREAT[k][1]}"></i>{esc(t)}</span>' for k, t in LEGEND) + '</div>\n')
parts.append('<nav class="toc"><a href="#noi-luu-du-lieu"><span>00</span>Dữ liệu lưu ở đâu? (Client vs Server)</a>' + "".join(
    f'<a href="#{f["slug"]}"><span>{i + 1:02d}</span>{esc(f["title"])}</a>' for i, f in enumerate(FLOWS)) + '</nav>\n')
parts.append('''<section id="noi-luu-du-lieu">
<h2><small>00</small>Dữ liệu lưu ở đâu? (Theo từng loại dữ liệu &amp; Client / Server)</h2>
<p>Bảng dưới đây trả lời nhanh từng loại dữ liệu (tài khoản, bài viết, chat, tố giác, tệp đính kèm…) đang được lưu ở phía nào, trong bảng/tệp nào và ở dạng chữ rõ, hàm băm hay bản mã.</p>
<div class="storage-table-wrap">
  <table class="storage-table">
    <thead>
      <tr>
        <th>Loại dữ liệu</th>
        <th>Lưu ở phía nào</th>
        <th>Bảng / Tệp lưu trữ</th>
        <th>Lưu dưới dạng gì</th>
      </tr>
    </thead>
    <tbody>
      <tr>
        <td>Tài khoản &amp; Mật khẩu</td>
        <td><span class="tag tag-srv">Server</span> Cụm 1</td>
        <td><code>backend/app.db</code> → <code>users</code>, <code>login_attempts</code></td>
        <td>Mã NV, họ tên, phòng ban, vai trò dạng chữ rõ; mật khẩu là <strong>băm <code>bcrypt</code></strong> (không lưu mật khẩu gốc). <code>login_attempts</code> chỉ giữ bộ đếm nhập sai.</td>
      </tr>
      <tr>
        <td>Phiên đăng nhập (JWT / Cookie)</td>
        <td><span class="tag tag-cli">Client</span></td>
        <td>App Android: <strong>RAM</strong><br>Web Admin: Cookie <code>admin_token</code></td>
        <td>Token <strong>JWT ký <code>HS256</code></strong> (chứa <code>sub</code>, <code>role</code>, <code>ver</code>). App Android chỉ giữ trên RAM (tắt hẳn app là mất); Web dùng cookie <code>HttpOnly</code>, <code>SameSite=Lax</code>.</td>
      </tr>
      <tr>
        <td>Bài viết &amp; Bình luận</td>
        <td><span class="tag tag-srv">Server</span> Cụm 1</td>
        <td><code>backend/app.db</code> → <code>posts</code>, <code>comments</code>, <code>post_audiences</code>, <code>post_acknowledgements</code>, <code>anonymous_posts</code>, <code>post_reports</code></td>
        <td>Tiêu đề, nội dung, bình luận dạng văn bản UTF-8. Nếu <strong>đăng ẩn danh</strong>: bỏ <code>author_id</code> (<code>NULL</code>), còn <code>user_id</code> tác giả được <strong>mã hóa AES-256-GCM chia 2 mảnh khóa</strong> (<code>board_share</code>, <code>compliance_share</code>).</td>
      </tr>
      <tr>
        <td>Tệp đính kèm (Bảng tin / Chat)</td>
        <td><span class="tag tag-srv">Server</span> Cụm 1 + Ổ đĩa</td>
        <td>Metadata: <code>app.db</code> → <code>attachments</code><br>Nội dung: <code>backend/uploads/docs/&lt;uid&gt;.bin</code></td>
        <td><strong>Mã hóa phong bì AES-256-GCM</strong> (mỗi tệp một <code>DEK</code> ngẫu nhiên bọc bằng <code>chat_content_kek</code> kèm AAD); ảnh đã tẩy EXIF/GPS.</td>
      </tr>
      <tr>
        <td>Tin nhắn Chat nội bộ (riêng / nhóm)</td>
        <td><span class="tag tag-srv">Server</span> Cụm 1</td>
        <td><code>backend/app.db</code> → <code>conversations</code>, <code>conversation_members</code>, <code>chat_messages</code>, <code>message_reports</code>, <code>unmask_approvals</code></td>
        <td>Nội dung <strong>luôn là bản mã AES-256-GCM</strong> (<code>DEK</code> riêng bọc bằng <code>chat_content_kek</code> + AAD). Tin ẩn danh bỏ <code>sender_id</code> (<code>NULL</code>) và niêm phong tên tác giả <strong>chia 2 mảnh khóa</strong>.</td>
      </tr>
      <tr>
        <td>Hồ sơ tố giác ẩn danh</td>
        <td><span class="tag tag-both">Server &amp; Client</span></td>
        <td><strong>Server (Cụm 2):</strong> <code>app.db</code> → <code>whistle_cases</code> (không <code>user_id</code>/IP)<br><strong>Client:</strong> <code>vault_&lt;ownerId&gt;.db</code> → <code>vault_cases</code></td>
        <td><strong>Server:</strong> tiêu đề &amp; mô tả là <strong>bản mã ECIES</strong> (<code>P-256 + HKDF + AES-256-GCM</code>), kèm <code>case_token</code>, <code>case_public_key</code>, chữ ký mù, <code>created_bucket</code> làm tròn giờ.<br><strong>Client:</strong> tệp <strong>SQLCipher AES-256</strong> lưu <code>case_token</code>, <code>case_private_key_hex</code>, tiêu đề, trạng thái.</td>
      </tr>
      <tr>
        <td>Bằng chứng tố giác (Ảnh / Video / File)</td>
        <td><span class="tag tag-srv">Server</span> Cụm 2 + Ổ đĩa</td>
        <td>Tham chiếu: <code>app.db</code> → <code>case_evidences</code><br>Nội dung: <code>backend/uploads/evidences/&lt;uuid&gt;.enc</code></td>
        <td>Định dạng <code>ATBMEV1</code>: nội dung &amp; tên tệp gốc <strong>mã hóa AES-256-GCM</strong> bằng <code>File_Key</code> ngẫu nhiên, <code>File_Key</code> <strong>bọc ECIES</strong> tới khóa Thanh tra; kèm mã băm SHA-256. Tệp tạm <code>cacheDir</code> trên máy xóa ngay sau khi gửi.</td>
      </tr>
      <tr>
        <td>Chat E2EE trong hồ sơ tố giác</td>
        <td><span class="tag tag-both">Server &amp; Client</span></td>
        <td><strong>Server (Cụm 2):</strong> <code>app.db</code> → <code>case_messages</code><br><strong>Client:</strong> <code>vault_&lt;ownerId&gt;.db</code> → <code>vault_sent_messages</code></td>
        <td><strong>Server:</strong> bản mã <strong>ECIES</strong> + chữ ký <strong>ECDSA</strong>; tin Thanh tra có thêm <code>officer_copy</code> mã hóa cho Thanh tra đọc lại.<br><strong>Client:</strong> bản gốc tin do người tố giác gửi lưu trong <strong>SQLCipher AES-256</strong> để đọc lại (mất khi Panic PIN).</td>
      </tr>
      <tr>
        <td>Hạn mức (Quota)</td>
        <td><span class="tag tag-srv">Server</span> Cụm 1</td>
        <td><code>backend/app.db</code> → <code>blind_sign_quotas</code>, <code>anonymous_post_quotas</code></td>
        <td>Chỉ lưu số lượt nguyên theo tuần (<code>YYYYWW</code>, tối đa 5) hoặc ngày (<code>YYYY-MM-DD</code>, tối đa 5) — <strong>không lưu giờ phút</strong>.</td>
      </tr>
      <tr>
        <td>Khóa mật mã &amp; Mã khẩn cấp</td>
        <td><span class="tag tag-both">Server &amp; Client</span></td>
        <td><strong>Server:</strong> <code>backend/keys/</code> (<code>chmod 700/600</code>)<br><strong>Client:</strong> <code>Android Keystore</code> + <code>SharedPreferences</code></td>
        <td><strong>Server:</strong> khóa RSA-2048, ECC P-256, các khóa KEK và <code>jwt_secret.key</code>.<br><strong>Client:</strong> Keystore giữ khóa phần cứng (<code>atbm_vault_kek</code>, <code>atbm_vault_owner_hmac</code>); <code>SharedPreferences</code> giữ passphrase đã bọc và <strong>băm <code>PBKDF2-HMAC-SHA256</code></strong> (120.000 vòng) của mã khẩn cấp.</td>
      </tr>
      <tr>
        <td>Nhật ký (Audit &amp; Log kỹ thuật)</td>
        <td><span class="tag tag-srv">Server</span> Cụm 1 + File</td>
        <td><code>app.db</code> → <code>audit_logs</code><br>File: <code>backend/logs/app.log</code></td>
        <td><code>audit_logs</code>: thao tác đặc quyền (Thanh tra/Admin/Giám đốc), không IP, không thao tác nhân viên thường.<br><code>app.log</code>: access log định danh (không IP), bỏ qua route <code>/api/v1/anonymous/*</code>.</td>
      </tr>
    </tbody>
  </table>
</div>
<div class="storage-map">
  <div class="storage-card">
    <h3><small>Client</small>Ứng dụng Android (trên điện thoại)</h3>
    <ul>
      <li><strong>RAM (bộ nhớ phiên)</strong><span>Giữ <code>JWT</code>, vai trò, mã nhân viên qua trạng thái phiên — không ghi ra tệp, mất khi đăng xuất hoặc đóng hẳn app.</span></li>
      <li><strong>Kho <code>SQLCipher</code> (<code>vault_&lt;ownerId&gt;.db</code>)</strong><span>Mã hóa AES-256 ở tầng đĩa, tách riêng từng tài khoản (<code>ownerId = HMAC-SHA256(mã NV)</code>). Lưu bảng <code>vault_cases</code> (<code>case_token</code>, khóa riêng hồ sơ, tiêu đề, trạng thái) và <code>vault_sent_messages</code> (tin nhắn đã gửi để đọc lại). Bị ghi đè + xóa sạch khi dùng Panic PIN.</span></li>
      <li><strong><code>Android Keystore</code> (phần cứng)</strong><span>Giữ khóa AES-256-GCM bọc mật khẩu kho (<code>atbm_vault_kek</code>) và khóa HMAC tạo <code>ownerId</code> (<code>atbm_vault_owner_hmac</code>).</span></li>
      <li><strong><code>SharedPreferences</code> (chế độ riêng tư)</strong><span>Lưu khóa kho đã bọc (<code>atbm_vault_key</code>), băm PBKDF2-HMAC-SHA256 120.000 vòng + salt của mã khẩn cấp (<code>atbm_emergency</code>) và URL server ở bản debug (<code>atbm_connection</code>).</span></li>
      <li><strong>Thư mục tạm (<code>cacheDir</code>)</strong><span>Chứa bản tệp đã tẩy metadata trong lúc gửi lên server; xóa ngay sau khi gửi và dọn lại khi mở app.</span></li>
    </ul>
  </div>
  <div class="storage-card">
    <h3><small>Server</small>Máy chủ Backend (FastAPI)</h3>
    <ul>
      <li><strong>SQLite (<code>backend/app.db</code>, WAL) · Cụm 1 (Định danh)</strong><span>Lưu <code>users</code> (băm bcrypt), <code>blind_sign_quotas</code> (chỉ đếm lượt theo tuần <code>YYYYWW</code>, không timestamp), <code>posts</code>, <code>comments</code>, <code>anonymous_posts</code> (danh tính niêm phong 2 phần), <code>chat_messages</code> (mã hóa DEK/KEK), <code>audit_logs</code>, <code>login_attempts</code>.</span></li>
      <li><strong>SQLite (<code>backend/app.db</code>, WAL) · Cụm 2 (Ẩn danh)</strong><span>Tách ranh giới hoàn toàn với Cụm 1 (không khóa ngoại, không <code>user_id</code>/<code>IP</code>). Lưu <code>whistle_cases</code> (bản mã ECIES, <code>case_token</code>, <code>case_public_key</code>, chữ ký mù, <code>created_bucket</code> làm tròn giờ), <code>case_evidences</code> (tham chiếu + SHA-256), <code>case_messages</code>.</span></li>
      <li><strong>Ổ đĩa tệp mã hóa (<code>backend/uploads/</code>)</strong><span><code>evidences/&lt;uuid&gt;.enc</code> (bằng chứng tố giác mã hóa AES-256-GCM + <code>File_Key</code> bọc ECIES) và <code>docs/&lt;uid&gt;.bin</code> (tệp bài viết/chat mã hóa AES-256-GCM). Không phục vụ tĩnh.</span></li>
      <li><strong>Thư mục khóa (<code>backend/keys/</code>, chmod 700/600)</strong><span>Khóa RSA-2048 ký mù, khóa ECC P-256 Thanh tra, các khóa KEK nội bộ và <code>jwt_secret.key</code>.</span></li>
      <li><strong>Log hệ thống (<code>backend/logs/app.log</code>)</strong><span>Ghi access log luồng định danh (không IP); bỏ qua access log luồng <code>/api/v1/anonymous/*</code> (chỉ ghi lỗi 5xx đã che <code>case_token</code>).</span></li>
    </ul>
  </div>
</div>
</section>
''')
for i, f in enumerate(FLOWS):
    desc = f'Sơ đồ làn: {f["title"].lower()}, gồm ' + "; ".join(
        s[1].replace("\n", " ") for s in f["steps"]) + "."
    parts.append(f'<section id="{f["slug"]}">\n<h2><small>{i + 1:02d}</small>{esc(f["title"])}</h2>\n<p>{esc(f["intro"])}</p>\n')
    parts.append('<div class="flow"><div class="figure">' + svg_for(f["slug"], f["title"], desc, f["lanes"], f["steps"]) + '</div>\n')
    items = []
    for k, (who, what, sec, err) in enumerate(f["table"]):
        cls = " focal" if f["steps"][k][3] == "focal" else ""
        err_html = "" if err == "—" else f'<b>Khi lỗi</b><span>{err}</span>'
        items.append(f'<li><span class="num{cls}">{k + 1}</span><div><div class="who">{esc(who)}</div>'
                     f'<div class="what">{what}</div><div class="meta"><b class="sec">Bảo mật</b><span>{sec}</span>{err_html}</div></div></li>')
    parts.append('<ol class="steps">' + "".join(items) + '</ol></div>\n</section>\n')
    assert len(f["table"]) == len(f["steps"]), f["slug"]
parts.append('<footer>Sinh từ mã nguồn dự án (backend FastAPI, ứng dụng Android, cổng web). '
             'Khi luồng thay đổi, cập nhật kịch bản sinh và chạy lại.</footer>\n</div>\n</body>\n</html>\n')
open(OUT, "w").write("".join(parts))
print("wrote", OUT, len(FLOWS), "flows")
