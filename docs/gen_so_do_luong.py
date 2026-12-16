#!/usr/bin/env python3
"""Sinh docs/so-do-luong-chuc-nang.html: sơ đồ luồng (swimlane) từng chức năng + giải thích chi tiết dễ hiểu.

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
          ("store", "Lưu trữ dữ liệu"), ("focal", "Bước bảo mật then chốt")]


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
flow("dang-nhap", "Đăng nhập và giữ phiên làm việc",
     "Nhân viên, Ban Giám đốc và Ban Thanh tra đăng nhập ứng dụng Android bằng mã nhân viên và mật khẩu (còn Quản trị viên bị chặn đăng nhập app, chỉ dùng cổng web). "
     "Sau khi đăng nhập thành công, máy chủ phát cho ứng dụng một thẻ phiên (JWT) có hạn 15 phút để mang theo ở các chức năng nội bộ.",
     ["Người dùng", "Ứng dụng", "Máy chủ", "CSDL định danh"],
     [("Người dùng", "Nhập mã nhân viên\nvà mật khẩu", "LoginScreen", "input"),
      ("Ứng dụng", "Gửi qua kênh mã hóa\nHTTPS + ghim chứng chỉ", "TLS · Certificate Pin", "backend"),
      ("Máy chủ", "Kiểm tra số lần\nđăng nhập sai gần đây", "Chống dò · 5 lần/15p", "backend"),
      ("CSDL định danh", "Tìm tài khoản theo\nmã nhân viên", "users.password_hash", "store"),
      ("Máy chủ", "Đối chiếu mật khẩu\nbằng hàm băm bcrypt", "Thời gian bằng nhau", "focal"),
      ("Máy chủ", "Kiểm tra khóa, quyền\nvà hạn mật khẩu tạm", "is_active · hạn 72h", "backend"),
      ("Máy chủ", "Cấp thẻ phiên JWT\ncó hiệu lực 15 phút", "HS256 · token_version", "backend"),
      ("Ứng dụng", "Giữ JWT trên RAM;\nđổi mật khẩu nếu cần", "Không ghi xuống đĩa", "store"),
      ("Máy chủ", "Mọi API sau đó kiểm tra\nthẻ JWT và quyền hạn", "require_permission", "backend")],
     [("Người dùng", "Mở ứng dụng, nhập Mã nhân viên và Mật khẩu do công ty cấp rồi bấm Đăng nhập.",
       "Ô mật khẩu tự ẩn ký tự; ứng dụng tắt tính năng tự điền (Autofill) để hệ điều hành không đọc trộm ô nhập; bản phát hành bật FLAG_SECURE chặn chụp hoặc quay màn hình.",
       "—"),
      ("Ứng dụng", "Gửi yêu cầu đăng nhập tới địa chỉ <code>POST /api/v1/auth/login</code>.",
       "Bắt buộc dùng HTTPS (cấm hoàn toàn HTTP thường). Bản phát hành còn ghim chứng chỉ (Certificate Pinning) để dù điện thoại có bị cài chứng chỉ giả hay proxy chặn giữa như Burp/mitmproxy cũng không nghe lén được mật khẩu.",
       "Nếu mất mạng hoặc sai địa chỉ máy chủ → báo “Không thể kết nối tới máy chủ”."),
      ("Máy chủ", "Kiểm tra trong bảng <code>login_attempts</code> xem mã nhân viên này có vừa nhập sai nhiều lần không.",
       "Chống dò mật khẩu (Brute-force): nếu một tài khoản bị nhập sai quá 5 lần trong 15 phút, máy chủ tạm khóa đăng nhập tài khoản đó 15 phút (đếm theo mã nhân viên, không ghi IP). Chỉ lưu khi sai, đăng nhập đúng sẽ xóa dòng đếm để không tạo dấu vết giờ đăng nhập.",
       "Đang bị khóa → trả mã lỗi HTTP 429 kèm thông báo đợi vài phút."),
      ("CSDL định danh", "Truy vấn thông tin tài khoản trong bảng <code>users</code> của tệp <code>backend/app.db</code>.",
       "Mật khẩu trong CSDL không bao giờ lưu chữ rõ mà chỉ lưu chuỗi băm <code>bcrypt</code> (mỗi người một muối ngẫu nhiên). Nếu ai đó đánh cắp tệp CSDL cũng không dịch ngược ra được mật khẩu.",
       "Nếu mã nhân viên không tồn tại → vẫn đi tiếp bước 5 bằng một chuỗi băm giả."),
      ("Máy chủ", "So khớp mật khẩu người dùng nhập với chuỗi băm <code>bcrypt</code>.",
       "Dù mã nhân viên không có thật, máy chủ vẫn chạy phép băm <code>bcrypt</code> với một chuỗi giả để thời gian phản hồi luôn giống hệt nhau. Nhờ vậy kẻ tấn công không thể đo tốc độ trả lời nhanh/chậm để dò xem mã nhân viên nào có tồn tại trong công ty.",
       "Sai mã nhân viên hoặc sai mật khẩu → tăng bộ đếm lỗi và báo chung chung “Mã nhân viên hoặc mật khẩu không đúng”."),
      ("Máy chủ", "Kiểm tra 3 điều kiện: tài khoản còn mở (<code>is_active</code>), vai trò có quyền dùng app (<code>APP_ACCESS</code>), và nếu đang dùng mật khẩu tạm thì đã quá 72 giờ chưa.",
       "Quản trị viên (<code>SYSTEM_ADMIN</code>) bị chặn không cho đăng nhập App Android để tách bạch nhiệm vụ. Mật khẩu tạm quá 72 giờ chưa đổi sẽ hết hiệu lực hoàn toàn.",
       "Bị khóa hoặc là Quản trị viên → trả lỗi 403; quá 72 giờ → yêu cầu liên hệ Quản trị viên cấp lại mật khẩu tạm."),
      ("Máy chủ", "Tạo thẻ phiên <strong>JWT</strong> chứa mã người dùng (<code>sub</code>), vai trò (<code>role</code>), phiên bản thẻ (<code>ver = token_version</code>) và hạn dùng <strong>15 phút</strong>, rồi ký bằng khóa bí mật trên máy chủ.",
       "Không dùng Refresh Token để giảm rủi ro lộ phiên lâu dài. Bất cứ khi nào đổi mật khẩu hoặc bị đặt lại mật khẩu, <code>token_version</code> tăng lên 1 làm toàn bộ thẻ JWT cũ vô hiệu ngay lập tức dù chưa hết 15 phút.",
       "—"),
      ("Ứng dụng", "Giữ thẻ JWT trong <strong>bộ nhớ RAM</strong> của phiên đang mở (không ghi xuống tệp trên ổ đĩa). Nếu cờ <code>must_change_password = true</code> thì ép chuyển thẳng sang màn hình Đổi mật khẩu.",
       "Khi người dùng đăng xuất hoặc vuốt tắt hẳn ứng dụng, thẻ JWT trong RAM biến mất sạch. Người mới hoặc người vừa được đặt lại mật khẩu phải tự đặt mật khẩu mới (≥ 8 ký tự, có chữ và số, không chứa mã nhân viên) để Quản trị viên không biết mật khẩu thật của họ.",
       "Ở màn hình bắt buộc đổi mật khẩu, nếu bấm Hủy → ứng dụng tự động đăng xuất."),
      ("Máy chủ", "Mỗi lần ứng dụng gọi các chức năng nội bộ (Bảng tin, Chat, Xin chữ ký mù), máy chủ đều kiểm tra lại chữ ký JWT, thời hạn 15 phút, <code>token_version</code>, trạng thái tài khoản và quyền hạn trong <code>permissions.py</code>.",
       "Phân quyền chặt theo từng hành động (RBAC) và kiểm tra theo từng đối tượng (ví dụ chỉ thành viên trong nhóm mới đọc được tin nhắn nhóm đó).",
       "Hết hạn 15 phút hoặc đổi mật khẩu ở nơi khác → trả 401 để app quay về màn đăng nhập; không đủ quyền → trả 403/404.")])

# ===================== 2. BẢNG TIN =====================
flow("bang-tin", "Đăng bài và đọc bảng tin nội bộ",
     "Nhân viên, Ban Giám đốc, Ban Thanh tra (trên App) và Quản trị viên (trên Web) có thể đăng thông báo cho toàn công ty hoặc chỉ riêng một vài phòng ban. "
     "Nhân viên có thể chọn đăng ẩn danh trong hạn mức 5 lượt/ngày để chia sẻ ý kiến nhạy cảm.",
     ["Nhân viên", "Ứng dụng", "Máy chủ", "CSDL & Ổ đĩa"],
     [("Nhân viên", "Soạn tiêu đề, nội dung\nvà chọn người nhận", "Phòng ban · Ẩn danh", "input"),
      ("Ứng dụng", "Gửi nội dung bài viết\nkèm thẻ JWT", "POST /posts", "backend"),
      ("Máy chủ", "Kiểm quyền và chống\nđăng bài liên tục", "Tối đa 5 bài / phút", "backend"),
      ("Máy chủ", "Nếu ẩn danh: trừ lượt,\nniêm phong tên 2 khóa", "5 lượt/ngày · chia đôi", "focal"),
      ("CSDL & Ổ đĩa", "Lưu bài viết vào\nCụm 1 (app.db)", "posts · anonymous_posts", "store"),
      ("Ứng dụng", "Tải tệp đính kèm\n(nếu bài không ẩn danh)", "Lưu uploads/docs/*.bin", "store"),
      ("Máy chủ", "Lọc danh sách bài theo\nphòng ban người xem", "GET /posts", "backend"),
      ("Ứng dụng", "Hiển thị kèm chữ chìm\nmang mã người xem", "Dynamic Watermark", "input")],
     [("Nhân viên", "Chạm vào ô “Chia sẻ thông báo hoặc ý kiến…” ở đầu Bảng tin, nhập tiêu đề, nội dung, chọn phòng ban nhận (để trống = gửi toàn công ty), đính kèm tệp hoặc bật công tắc “Đăng ẩn danh”.",
       "Nếu chọn <strong>Đăng ẩn danh</strong>, giao diện tự khóa không cho đính kèm tệp và luôn gửi toàn công ty — vì tệp đính kèm (PDF, ảnh, Word) có thể chứa tên tác giả hoặc thông tin máy làm lộ người đăng.",
       "—"),
      ("Ứng dụng", "Gửi dữ liệu bài viết qua HTTPS kèm thẻ phiên JWT trong header.",
       "Kết nối mã hóa TLS hai đầu, không gửi kèm thông tin thừa.",
       "Mất mạng → báo lỗi và giữ nguyên nội dung đang soạn để không bị mất chữ."),
      ("Máy chủ", "Kiểm tra quyền đăng bài: chỉ Ban Giám đốc và Quản trị viên mới được phép <em>Ghim bài</em>, chọn <em>nhiều phòng ban bất kỳ</em>, hoặc bật <em>Yêu cầu xác nhận đã đọc</em>. Đồng thời kiểm tra tốc độ đăng bài thường.",
       "Chống spam: mỗi người chỉ được đăng tối đa 5 bài thường trong vòng 60 giây và bình luận tối đa 10 lần trong 60 giây.",
       "Đăng quá nhanh → trả lỗi 429 (“Bạn đang thao tác quá nhanh”); sai quyền ghim/phòng ban → trả 403."),
      ("Máy chủ", "Nếu là bài <strong>Đăng ẩn danh</strong>: trừ 1 lượt vào hạn mức <strong>5 lượt ẩn danh/ngày</strong> (dùng chung cho cả bài viết và tin nhắn nhóm) bằng lệnh trừ nguyên tử trong CSDL; đồng thời mã hóa danh tính người đăng bằng khóa chia làm 2 phần.",
       "Bảng đếm <code>anonymous_post_quotas</code> chỉ lưu ngày (<code>YYYY-MM-DD</code>), không lưu giờ phút. Danh tính được mã hóa bằng khóa tổng hợp từ 2 mảnh (1 mảnh bọc bằng khóa của Ban Giám đốc, 1 mảnh bọc bằng khóa của Ban Thanh tra) nên không ai tự mở một mình được.",
       "Hết 5 lượt ẩn danh trong ngày → trả lỗi 429."),
      ("CSDL & Ổ đĩa", "Lưu bài viết vào bảng <code>posts</code>, phòng ban nhận vào <code>post_audiences</code>, và nếu ẩn danh thì bỏ trống <code>author_id</code> (để <code>NULL</code>), cất hai mảnh danh tính vào bảng <code>anonymous_posts</code> trong <code>app.db</code>.",
       "Ngay cả Quản trị viên mở thẳng CSDL <code>app.db</code> xem bảng <code>posts</code> cũng thấy cột <code>author_id</code> trống trơn, không biết bài ẩn danh đó do ai viết.",
       "—"),
      ("Ứng dụng", "Nếu có đính kèm tệp (tối đa 5 tệp, mỗi tệp ≤ 10 MB), ứng dụng tải từng tệp lên máy chủ.",
       "Máy chủ kiểm tra cả phần mở rộng lẫn chữ ký đầu tệp (magic bytes, chỉ nhận PDF, PNG, JPG, DOCX, XLSX, PPTX, TXT), tự động tẩy EXIF/GPS nếu là ảnh, rồi mã hóa từng tệp bằng khóa riêng AES-256-GCM trước khi ghi xuống ổ đĩa <code>backend/uploads/docs/&lt;uid&gt;.bin</code>.",
       "Tệp sai loại hoặc quá 10 MB → bài viết vẫn được giữ, ứng dụng báo số tệp bị từ chối."),
      ("Máy chủ", "Khi nhân viên mở Bảng tin, máy chủ chỉ trả về các bài gửi cho toàn công ty hoặc đúng phòng ban của nhân viên đó, kèm bình luận và trạng thái đã đọc.",
       "Kiểm tra quyền đọc theo đối tượng: nhân viên phòng này không bao giờ đọc lén được thông báo nội bộ của phòng ban khác.",
       "—"),
      ("Ứng dụng", "Hiển thị thẻ bài, nút “Tôi đã đọc” (nếu có yêu cầu), bình luận, và phủ lớp chữ chìm mờ chạy chéo toàn màn hình.",
       "Lớp chữ chìm (Dynamic Watermark) ghi rõ <em>Họ tên/Mã nhân viên đang xem + ngày giờ thực tế</em>. Nếu có người dùng điện thoại khác chụp lén màn hình để tuồn tài liệu nội bộ ra ngoài, nhìn bức ảnh là truy vết được ngay ai đã làm lộ.",
       "—")])

# ===================== 3. TRÒ CHUYỆN =====================
flow("tro-chuyen", "Trò chuyện nội bộ và báo tin nhắn mới",
     "Nhân viên, Ban Giám đốc và Ban Thanh tra có thể nhắn tin riêng 1-1 hoặc lập nhóm trò chuyện. "
     "Toàn bộ nội dung tin nhắn trên máy chủ đều được mã hóa; riêng trong nhóm, thành viên có thể bật chế độ ẩn danh để góp ý thẳng thắn.",
     ["Người gửi", "Máy chủ", "CSDL định danh", "Người nhận"],
     [("Người gửi", "Nhập tin nhắn\n(thường hoặc ẩn danh)", "ChatScreen", "input"),
      ("Máy chủ", "Kiểm tra thành viên\nvà tốc độ gửi tin", "30 tin/phút · 5 ẩn danh", "backend"),
      ("Máy chủ", "Mã hóa nội dung tin\nbằng khóa riêng (DEK)", "AES-256-GCM + AAD", "focal"),
      ("CSDL định danh", "Lưu bản mã vào\nbảng chat_messages", "Ẩn danh: không sender_id", "store"),
      ("Máy chủ", "Cập nhật mốc đã đọc\ncho người gửi", "last_read_message_id", "backend"),
      ("Người nhận", "Ứng dụng hỏi số tin\nchưa đọc mỗi 10 giây", "GET /chat/unread-count", "input"),
      ("Người nhận", "Hiện số đỏ trên tab và\nin đậm nhóm có tin mới", "unread_count · preview", "input"),
      ("Máy chủ", "Mở phòng chat: giải mã\nvà đánh dấu đã đọc", "GET …/messages", "backend")],
     [("Người gửi", "Chọn đồng nghiệp để nhắn riêng hoặc lập nhóm, gõ tin nhắn và bấm gửi. Trong phòng chat nhóm, có thể bấm biểu tượng mặt nạ để chuyển sang chế độ nhắn ẩn danh.",
       "Khi nhắn ẩn danh trong nhóm, máy chủ không lưu người gửi và ứng dụng cũng chỉ giữ nhãn “Bạn · ẩn danh” tạm trên màn hình đang mở (thoát ra vào lại sẽ chỉ hiện “Ẩn danh”) để lỡ có người cầm máy kiểm tra cũng không biết tin ẩn danh nào là của bạn.",
       "—"),
      ("Máy chủ", "Kiểm tra người gửi có đúng là thành viên của cuộc trò chuyện đó không. Tin thường giới hạn tối đa 30 tin/phút; tin ẩn danh chỉ cho phép trong nhóm (không cho trong chat 1-1) và trừ vào hạn mức 5 lượt ẩn danh/ngày.",
       "Nếu người ngoài không thuộc nhóm cố tình gọi API đọc hoặc gửi tin vào ID nhóm này, máy chủ trả về lỗi 404 (“Không tìm thấy”) để không lộ cả việc nhóm đó có tồn tại hay không.",
       "Gửi quá nhanh hoặc hết 5 lượt ẩn danh/ngày → trả lỗi 429."),
      ("Máy chủ", "Thực hiện <strong>mã hóa phong bì (Envelope Encryption)</strong>: sinh một khóa ngẫu nhiên <code>DEK</code> riêng cho đúng tin nhắn này để mã hóa nội dung bằng <code>AES-256-GCM</code>, rồi dùng khóa chính (<code>chat_content_kek</code> nằm ở <code>backend/keys/</code>) bọc <code>DEK</code> lại. Bản mã được gắn kèm nhãn ràng buộc (<code>AAD</code>) chứa ID cuộc trò chuyện và mã tin nhắn.",
       "Nếu ai đó lấy trộm được file CSDL <code>app.db</code> cũng chỉ thấy các chuỗi byte mã hóa vô nghĩa. Nhờ có nhãn <code>AAD</code>, nếu kẻ xấu copy bản mã của tin nhắn ở nhóm này dán sang nhóm khác thì quá trình giải mã sẽ báo lỗi và từ chối ngay.",
       "—"),
      ("CSDL định danh", "Lưu bản mã vào bảng <code>chat_messages</code>. Nếu là tin ẩn danh: cột <code>sender_id</code> để trống (<code>NULL</code>), và mã hóa ID người gửi chia làm 2 mảnh (Ban Giám đốc + Ban Thanh tra) giống hệt bài viết ẩn danh.",
       "Quản trị viên CSDL xem bảng tin nhắn không thể biết ai viết tin ẩn danh, và cũng không đọc được nội dung bất kỳ tin nhắn nào vì đều là bản mã.",
       "—"),
      ("Máy chủ", "Đẩy mốc <code>last_read_message_id</code> của chính người gửi lên bằng ID tin nhắn vừa tạo.",
       "Giúp hệ thống không báo nhầm tin do chính mình vừa gửi là “tin nhắn chưa đọc”.",
       "—"),
      ("Người nhận", "Khi ứng dụng đang mở, cứ 10 giây tự hỏi tổng số tin chưa đọc (và màn danh sách trò chuyện tự làm mới mỗi 5 giây).",
       "Yêu cầu gửi kèm JWT nên máy chủ chỉ đếm tin trong các cuộc trò chuyện mà người dùng này thực sự là thành viên.",
       "Mất mạng tạm thời → giữ nguyên số đếm cũ và tự thử lại ở chu kỳ sau."),
      ("Người nhận", "Tab Trò chuyện ở đáy màn hình hiện huy hiệu số đỏ; cuộc trò chuyện có tin mới tự đẩy lên đầu danh sách, chữ in đậm kèm số lượng tin chưa đọc và dòng xem trước.",
       "Nếu tin mới nhất là tin ẩn danh, dòng xem trước chỉ ghi “Ẩn danh: …” để không lộ thông tin nhạy cảm.",
       "—"),
      ("Máy chủ", "Khi người nhận bấm mở phòng chat, máy chủ kiểm tra quyền thành viên, dùng khóa chính mở <code>DEK</code> rồi giải mã nội dung tin nhắn trả về cho ứng dụng, đồng thời dời mốc đã đọc lên tin mới nhất.",
       "Người mới được thêm vào nhóm chỉ bắt đầu tính tin mới từ thời điểm vào nhóm, không bị báo cả lịch sử tin cũ trước đó là chưa đọc.",
       "Nếu người dùng đang cuộn lên đọc tin cũ khi có tin mới tới, màn hình không tự giật xuống mà hiện nút “N tin mới”.")])

# ===================== 4. GỬI TỐ GIÁC =====================
flow("gui-to-giac", "Gửi tố giác ẩn danh (Chữ ký mù RSA)",
     "Đây là luồng bảo mật cốt lõi nhất: hệ thống cần xác minh chắc chắn người gửi là nhân viên công ty (để ngăn người ngoài phá hoại và chống spam tối đa 5 đơn/tuần), "
     "nhưng đảm bảo kể cả Quản trị viên máy chủ lẫn Ban Thanh tra đều không thể biết lá đơn đó do ai gửi.",
     ["Ứng dụng\nngười tố giác", "Máy chủ\nđịnh danh (JWT)", "Máy chủ ẩn danh\n(không JWT)", "CSDL & Ổ đĩa\n(Cụm 2)"],
     [("Ứng dụng\nngười tố giác", "Tẩy sạch vị trí, tên máy\ntrong ảnh/video/ghi âm", "Metadata Sanitizer", "input"),
      ("Ứng dụng\nngười tố giác", "Khóa nội dung bằng khóa\ncông khai Ban Thanh tra", "ECIES P-256 + AES-GCM", "focal"),
      ("Ứng dụng\nngười tố giác", "Sinh mã hồ sơ + làm mù\ngói tin bằng số bí mật r", "case_token · Blind", "backend"),
      ("Máy chủ\nđịnh danh (JWT)", "Kiểm JWT, trừ 1/5 lượt\ntuần và ký lên bản mù", "RSABSSA · 5 lượt/tuần", "focal"),
      ("Ứng dụng\nngười tố giác", "Bóc lớp mù r và chờ\nngẫu nhiên 20–60 giây", "Chống canh đồng hồ", "focal"),
      ("Máy chủ ẩn danh\n(không JWT)", "Nhận đơn (không JWT),\nkiểm chữ ký & bọc tệp", "RSASSA-PSS · .enc", "focal"),
      ("CSDL & Ổ đĩa\n(Cụm 2)", "Lưu đơn (giờ làm tròn)\nvà tệp .enc trên đĩa", "app.db · uploads/*.enc", "store"),
      ("Ứng dụng\nngười tố giác", "Cất mã hồ sơ & chìa riêng\nvào kho SQLCipher", "Mã hóa AES-256 trên máy", "store")],
     [("Ứng dụng", "Ở tab Góp ý (3 bước), người dùng chọn chuyên mục, nhập tiêu đề, mô tả và đính kèm bằng chứng (tối đa 10 tệp × 50 MB). Trước khi làm gì tiếp, ứng dụng tự động xóa sạch dữ liệu ẩn.",
       "Ảnh chụp được giải mã thành điểm ảnh thô rồi nén lại thành ảnh JPEG mới để xóa sạch <strong>EXIF, tọa độ GPS, tên máy</strong>. Video/ghi âm được đóng gói lại sang MP4 mới và xóa thời điểm quay, tên thiết bị (<code>Mp4Scrubber</code>). Mọi tên tệp gốc đổi thành tên trung tính <code>tep_1.jpg</code>... Nếu tệp ảnh/video bị hỏng không tẩy sạch được, ứng dụng dừng luôn không gửi bản gốc.",
       "Tệp không làm sạch được → báo lỗi rõ tên tệp để người dùng bỏ chọn; tệp tài liệu (PDF/Office) không tự tẩy được sẽ hiện cảnh báo trước."),
      ("Ứng dụng", "Ứng dụng lấy khóa công khai ECC của Ban Thanh tra rồi khóa chặt toàn bộ tiêu đề và mô tả đơn ngay trên điện thoại bằng thuật toán lai <strong>ECIES</strong> (ECDH P-256 + HKDF-SHA256 + AES-256-GCM).",
       "Nhờ khóa ngay trên điện thoại, phần chữ của đơn tố giác trở thành bản mã trước khi rời khỏi máy. Cả đường truyền mạng lẫn Quản trị viên mở CSDL đều không đọc được nội dung; chỉ Ban Thanh tra giữ chìa khóa riêng mới giải mã được.",
       "—"),
      ("Ứng dụng", "Sinh ngẫu nhiên một mã hồ sơ bí mật <code>case_token</code> (128-bit, dạng <code>CASE-32 ký tự hex</code> — không đoán được) và một cặp khóa riêng của hồ sơ (ECC P-256). Sau đó gom chuyên mục + bản mã tiêu đề/mô tả + mã hồ sơ + khóa công khai hồ sơ + mã băm SHA-256 của từng tệp bằng chứng thành thông điệp duy nhất <code>msg</code>, đệm theo chuẩn <code>EMSA-PSS</code> (SHA-384) và nhân giấu bằng một số ngẫu nhiên bí mật <code>r</code> (<strong>Làm mù</strong>).",
       "Số <code>r</code> chỉ giữ tạm trên RAM điện thoại, không gửi cho ai. Máy chủ ở bước tiếp theo chỉ nhìn thấy một con số ngụy trang ngẫu nhiên, hoàn toàn không đọc được thông điệp <code>msg</code> hay mã hồ sơ bên trong. Đồng thời mã băm SHA-256 của từng tệp bằng chứng đã bị khóa chặt vào thông điệp ký.",
       "—"),
      ("Máy chủ định danh", "Ứng dụng gửi con số đã làm mù lên <code>POST /api/v1/compliance/blind-sign</code> <strong>kèm thẻ JWT</strong>. Máy chủ kiểm tra nhân viên hợp lệ, trừ 1 lượt trong bảng <code>blind_sign_quotas</code> (tối đa <strong>5 lượt/tuần</strong>), rồi dùng khóa bí mật RSA-2048 ký lên con số bị làm mù đó và trả về.",
       "Lệnh trừ lượt chạy nguyên tử nên gửi nhiều yêu cầu cùng lúc cũng không vượt quá 5 lượt/tuần. Quan trọng nhất: bảng <code>blind_sign_quotas</code> <strong>tuyệt đối không có cột giờ phút</strong> (chỉ lưu mã tuần <code>YYYYWW</code> và số lần đếm), nên sau này không thể đối chiếu giờ xin chữ ký với giờ nộp đơn.",
       "Hết 5 lượt tuần này → trả 429; nếu quá trình ký gặp lỗi → hoàn trả lại lượt, không trừ oan."),
      ("Ứng dụng", "Ứng dụng dùng số <code>r</code> nhân nghịch đảo để <strong>Bóc mù</strong>, thu về chữ ký RSA-PSS thật sự hợp lệ cho thông điệp <code>msg</code> (tự kiểm tra khớp trước khi dùng). Sau đó màn hình đếm ngược chờ ngẫu nhiên từ <strong>20 đến 60 giây</strong> trước khi chuyển sang bước nộp.",
       "<strong>Chống tấn công tương quan thời gian:</strong> Nếu nộp ngay sau khi xin chữ ký (cách 0,2 giây), người ngồi canh mạng trực tiếp có thể nhìn đồng hồ đoán ra ai vừa gửi đơn nào. Chờ ngẫu nhiên 20–60 giây làm xáo trộn thứ tự, đồng thời bước nộp sau đó mở hẳn một kết nối TCP và phiên TLS riêng biệt (<code>anonymousApi</code>), không đi chung đường ống với request mang JWT.",
       "Trong lúc đếm ngược, ứng dụng khóa nút Back và ẩn thanh tab để người dùng không bấm thoát làm mất lượt."),
      ("Máy chủ ẩn danh", "Nhận hồ sơ tại <code>POST /api/v1/anonymous/cases</code> <strong>HOÀN TOÀN KHÔNG KÈM JWT</strong>. Máy chủ kiểm tra mã hồ sơ đủ mạnh, tự tính lại SHA-256 của các tệp nhận được, dựng lại thông điệp <code>msg</code> và kiểm tra chữ ký mù <code>RSASSA-PSS</code>.",
       "Chỉ cần 1 ký tự nội dung hoặc <strong>1 byte</strong> trong ảnh bằng chứng bị tráo đổi sau khi xin chữ ký mù, thông điệp dựng lại sẽ lệch và chữ ký lập tức sai → máy chủ từ chối và xóa ngay tệp tạm vừa lưu. Middleware trên máy chủ cũng xóa sạch mọi header chứa IP và không ghi access log cho đường dẫn ẩn danh.",
       "Sai chữ ký hoặc dữ liệu bị sửa → xóa tệp tạm (<code>discard</code>) và trả HTTP 400."),
      ("CSDL & Ổ đĩa (Cụm 2)", "Lưu bản mã hồ sơ vào cụm bảng ẩn danh (<code>whistle_cases</code>, <code>case_evidences</code> trong <code>app.db</code>) với thời điểm gửi bị <strong>làm tròn xuống đầu giờ chẵn</strong> (<code>created_bucket</code>, bỏ phút và giây). Các tệp bằng chứng được mã hóa bằng <code>File_Key</code> ngẫu nhiên (AES-256-GCM), <code>File_Key</code> bọc bằng ECIES tới khóa Thanh tra rồi ghi thành tệp <code>uploads/evidences/&lt;uuid&gt;.enc</code>.",
       "Các bảng Cụm 2 hoàn toàn không có cột <code>user_id</code>, tên nhân viên hay IP, và không có khóa ngoại nối về Cụm 1. Trên ổ đĩa chỉ có các tệp <code>.enc</code> đã mã hóa cả ruột lẫn tên tệp gốc, không phục vụ tĩnh qua URL.",
       "—"),
      ("Ứng dụng", "Lưu <code>case_token</code>, khóa riêng của hồ sơ, tiêu đề và chuyên mục vào tệp kho <strong>SQLCipher</strong> riêng của tài khoản đang đăng nhập (<code>vault_&lt;ownerId&gt;.db</code>) trên điện thoại; xóa sạch các tệp tạm trong <code>cacheDir</code>.",
       "Kho SQLCipher mã hóa toàn bộ tệp ở tầng đĩa bằng AES-256. Tên tệp kho dùng <code>HMAC-SHA256(mã NV)</code> và chìa khóa mở kho được bọc bằng phần cứng <strong>Android Keystore</strong>; chặn sao lưu đám mây (Cloud Backup) và chặn chuyển dữ liệu sang máy khác.",
       "—")])

# ===================== 5. THEO DÕI HỒ SƠ =====================
flow("theo-doi-ho-so", "Theo dõi hồ sơ & Chat mã hóa 2 chiều",
     "Sau khi nộp đơn, người tố giác có thể theo dõi tiến độ xử lý và nhắn tin qua lại với Ban Thanh tra chỉ bằng mã hồ sơ cất trong máy. "
     "Không dùng thông báo đẩy FCM của Google (vì FCM gắn với thiết bị/tài khoản có thể làm lộ danh tính).",
     ["Ứng dụng\nngười tố giác", "Máy chủ ẩn danh", "Kho SQLCipher\n(trên điện thoại)", "Ban Thanh tra"],
     [("Ứng dụng\nngười tố giác", "Hỏi trạng thái hồ sơ\nbằng mã case_token", "Không JWT · Không IP", "input"),
      ("Máy chủ ẩn danh", "Trả trạng thái và các\ntin nhắn đã mã hóa", "GET /cases/{token}", "backend"),
      ("Ứng dụng\nngười tố giác", "So với kho; báo thông\nbáo trung tính nếu có mới", "VISIBILITY_SECRET", "backend"),
      ("Ứng dụng\nngười tố giác", "Kiểm chữ ký Thanh tra\nrồi mới giải mã tin", "Chống giả danh Thanh tra", "focal"),
      ("Ứng dụng\nngười tố giác", "Nhắn lại: khóa ECIES,\nký ECDSA, lưu bản đọc lại", "Khóa riêng hồ sơ", "focal"),
      ("Kho SQLCipher\n(trên điện thoại)", "Lưu bản gốc tin mình gửi\nvào vault_sent_messages", "AES-256 · xóa cùng PIN", "store"),
      ("Máy chủ ẩn danh", "Kiểm chữ ký chủ hồ sơ\nvà chống gửi lại tin cũ", "Trùng bản mã → 409", "focal"),
      ("Ban Thanh tra", "Đọc tin trả lời trên\ncổng web nội bộ", "Giải mã bằng khóa TT", "input")],
     [("Ứng dụng", "Khi mở tab Hồ sơ hoặc bấm Làm mới, ứng dụng lấy các <code>case_token</code> từ kho trên máy và gọi API tra cứu trạng thái.",
       "Yêu cầu đi qua kết nối ẩn danh <strong>không gửi JWT, không gửi mã máy, không dùng FCM</strong> nên máy chủ chỉ biết có ai đó đang hỏi tiến độ của mã hồ sơ này, không biết là nhân viên nào.",
       "Mất mạng → giữ nguyên trạng thái đã lưu trong kho cục bộ."),
      ("Máy chủ ẩn danh", "Trả về trạng thái hồ sơ hiện tại và danh sách tin nhắn E2EE của hồ sơ đó.",
       "Ẩn trường nội bộ của Thanh tra (<code>officer_copy</code>) và không trả danh sách đường dẫn tệp bằng chứng; đường dẫn log không ghi <code>case_token</code>.",
       "Sai mã hồ sơ → trả về lỗi 404 chung chung."),
      ("Ứng dụng", "So sánh trạng thái và số lượng tin nhắn với lần xem trước trong kho; nếu Ban Thanh tra vừa đổi trạng thái hoặc nhắn tin mới, bật chấm đỏ ở tab <strong>Hồ sơ</strong> và hiện thông báo hệ thống trung tính.",
       "Thông báo ngoài màn hình chỉ ghi cố định: <em>“Cổng Nội Bộ — Bạn có thông báo mới. Mở ứng dụng để xem.”</em> — <strong>không ghi mã hồ sơ</strong>, không nhắc chữ “tố giác/Thanh tra”, đặt chế độ <code>VISIBILITY_SECRET</code> (ẩn hoàn toàn trên màn hình khóa) để người đứng cạnh không phát hiện.",
       "—"),
      ("Ứng dụng", "Khi mở chi tiết hồ sơ, với mỗi tin nhắn ghi người gửi là Ban Thanh tra, ứng dụng dùng khóa công khai ECC của Ban Thanh tra để <strong>kiểm tra chữ ký số ECDSA</strong> (<code>ATBM-OFFICER-MSG-v1</code> gắn với đúng <code>case_token</code>) trước khi giải mã bằng khóa riêng của hồ sơ.",
       "Chống giả danh Ban Thanh tra: nếu kẻ xấu xâm nhập được CSDL và tự chèn một tin nhắn giả mạo kiểu <em>“Tôi là Thanh tra, hãy cung cấp họ tên”</em>, chữ ký sẽ sai và ứng dụng <strong>ẩn ngay tin nhắn giả đó</strong>.",
       "Chữ ký không hợp lệ → ẩn nội dung tin và hiện cảnh báo an toàn."),
      ("Ứng dụng", "Khi người tố giác nhắn bổ sung thông tin: ứng dụng mã hóa tin bằng <strong>ECIES</strong> tới khóa công khai của Ban Thanh tra (nên chỉ Thanh tra đọc được), rồi dùng <strong>khóa riêng của hồ sơ</strong> ký ECDSA lên bản mã để chứng minh mình là chủ lá đơn.",
       "Vì bản tin gửi lên đã khóa bằng ổ khóa công khai của Thanh tra, ngay cả chính người gửi cũng không giải mã ngược lại bản mã trên server được — nên cần thêm bước 6 để đọc lại tin của chính mình.",
       "Lỗi mạng → giữ nguyên nội dung ô nhập và báo thử lại."),
      ("Kho SQLCipher", "Sau khi máy chủ xác nhận đã nhận tin nhắn, ứng dụng lưu nội dung tin bạn vừa gửi gắn với bản mã của nó vào bảng <code>vault_sent_messages</code> ngay trong kho SQLCipher trên điện thoại.",
       "Giúp bạn xem lại trọn vẹn cuộc trao đổi 2 chiều trong mục <em>Tố giác của tôi</em>, trong khi máy chủ không lưu bản rõ nào và dữ liệu này vẫn bị xóa sạch tức thì nếu kích hoạt Mã khẩn cấp (sơ đồ 9).",
       "—"),
      ("Máy chủ ẩn danh", "Kiểm tra chữ ký ECDSA bằng <code>case_public_key</code> đã lưu lúc nộp hồ sơ, đồng thời kiểm tra xem bản mã này đã từng tồn tại trong hồ sơ chưa.",
       "Chống gửi lại (Anti-Replay): máy chủ so trùng trên <strong>bản mã ECIES</strong> chứ không so trên chữ ký (vì chữ ký ECDSA có thể biến đổi toán học mà vẫn hợp lệ). Nhờ mỗi tin nhắn đều có khóa tạm và IV ngẫu nhiên, trùng bản mã chắc chắn là gói tin cũ bị gửi lại.",
       "Sai chữ ký chủ hồ sơ → lỗi 400; phát hiện gửi lại gói tin cũ → từ chối với lỗi 409."),
      ("Ban Thanh tra", "Mở lại hồ sơ trên cổng web nội bộ sẽ thấy ngay tin nhắn trả lời hiện dưới tên “Người gửi (ẩn danh)”, tự động giải mã bằng khóa riêng của Ban Thanh tra.",
       "Hai bên trao đổi nhiều lượt mà danh tính người gửi vẫn giữ kín tuyệt đối.",
       "—")])

# ===================== 6. THANH TRA XỬ LÝ =====================
flow("thanh-tra-xu-ly", "Ban Thanh tra xử lý hồ sơ trên cổng web",
     "Cổng quản trị web (/admin) được cấu hình chỉ cho phép truy cập từ mạng nội bộ hoặc VPN của công ty. "
     "Tại đây chỉ riêng Ban Thanh tra có quyền giải mã nội dung hồ sơ, xem ảnh/tệp bằng chứng, cập nhật trạng thái và nhắn tin phản hồi.",
     ["Ban Thanh tra\n(trình duyệt)", "Caddy\n(cổng bảo vệ)", "Máy chủ", "CSDL & Ổ đĩa"],
     [("Ban Thanh tra\n(trình duyệt)", "Mở trang /admin\nvà đăng nhập", "Mạng nội bộ / VPN", "input"),
      ("Caddy\n(cổng bảo vệ)", "Kiểm tra IP nguồn,\nchặn truy cập từ Internet", "Ngoài nội bộ → 404", "focal"),
      ("Máy chủ", "Xác thực cookie phiên\nvà quyền Thanh tra", "HttpOnly · CASE_MANAGE", "backend"),
      ("Máy chủ", "Giải mã nội dung hồ sơ\nvà tệp bằng chứng .enc", "Khóa riêng ECC Thanh tra", "focal"),
      ("Ban Thanh tra\n(trình duyệt)", "Xem ảnh trong Lightbox,\nđổi trạng thái, phản hồi", "Nút X / Esc · Tải xuống", "input"),
      ("Máy chủ", "Mã hóa ECIES + ký ECDSA\ntin nhắn phản hồi", "Kèm officer_copy đọc lại", "backend"),
      ("CSDL & Ổ đĩa", "Lưu phản hồi và ghi\nnhật ký thao tác", "audit_logs (Cụm 1)", "store")],
     [("Ban Thanh tra", "Mở trình duyệt vào cổng <code>/admin</code>, đăng nhập bằng mã Cán bộ Thanh tra (<code>TT001</code>).",
       "Trang đăng nhập web cũng áp dụng chống dò mật khẩu (khóa 15 phút nếu sai 5 lần) và so mật khẩu <code>bcrypt</code> thời gian hằng.",
       "—"),
      ("Caddy", "Reverse proxy đứng chắn ở cổng vào kiểm tra địa chỉ IP của máy đang truy cập.",
       "Trong mô hình triển khai thực tế (<code>deploy/Caddyfile</code>), chỉ các API phục vụ app Android mới mở ra Internet (để nhân viên nộp tố giác từ 4G/mạng nhà), còn toàn bộ cổng web <code>/admin</code> và API cán bộ <code>/api/v1/officer</code> <strong>chỉ mở cho dải IP nội bộ/VPN</strong>. Kẻ tấn công ngoài Internet truy cập vào sẽ nhận 404 như trang không tồn tại.",
       "Truy cập từ ngoài mạng công ty → trả 404."),
      ("Máy chủ", "Xác thực phiên qua cookie <code>admin_token</code> (chứa JWT) và kiểm tra quyền <code>Perm.CASE_MANAGE</code>.",
       "Cookie đặt cờ <code>HttpOnly</code> (mã độc JS không đọc được), <code>SameSite=Lax</code> (chống giả mạo yêu cầu CSRF) và <code>Secure</code> khi chạy HTTPS. Ban Giám đốc và Quản trị viên không có quyền <code>CASE_MANAGE</code> nên bị chặn nếu cố gọi URL giải mã hồ sơ.",
       "Hết hạn phiên 15 phút hoặc thiếu quyền → đẩy về trang đăng nhập hoặc trả lỗi 403."),
      ("Máy chủ", "Khi Thanh tra bấm “Xem & xử lý”, máy chủ dùng khóa riêng ECC của Ban Thanh tra giải mã tiêu đề, mô tả, lịch sử tin nhắn và giải mã tệp bằng chứng <code>.enc</code> khi bấm xem/tải.",
       "Các phản hồi tải tệp bằng chứng luôn gắn header bảo mật <code>Content-Security-Policy: sandbox</code> và <code>X-Content-Type-Options: nosniff</code> để kể cả người tố giác có cố tình gửi lên tệp HTML/SVG chứa mã độc, trình duyệt của Thanh tra cũng không chạy được script.",
       "Nếu bản mã bị hỏng/can thiệp (sai thẻ xác thực GCM) → báo an toàn “Không đọc được nội dung hồ sơ”."),
      ("Ban Thanh tra", "Xem chi tiết đơn; bấm vào ảnh bằng chứng để mở phóng to ngay trong khung xem <strong>Lightbox</strong> (đóng nhanh bằng nút <strong><code>X</code></strong>, phím <strong><code>Esc</code></strong> hoặc bấm ra nền tối, có nút <strong>Tải xuống</strong>); đổi trạng thái hồ sơ hoặc nhắn tin cho người gửi.",
       "Toàn bộ dữ liệu từ người tố giác đưa lên giao diện web đều được chèn bằng <code>textContent</code> (hàm <code>el()</code> trong <code>cases.js</code>), tuyệt đối không ghép chuỗi HTML để chống tấn công XSS.",
       "—"),
      ("Máy chủ", "Khi Thanh tra gửi tin nhắn trả lời: máy chủ mã hóa ECIES bản chính tới <code>case_public_key</code> của hồ sơ, ký số ECDSA bằng khóa Ban Thanh tra, đồng thời mã hóa thêm 1 bản sao (<code>officer_copy</code>) tới chính khóa của Thanh tra.",
       "Nhờ có <code>officer_copy</code>, lần sau Thanh tra mở lại web vẫn đọc được mình đã hỏi những gì mà CSDL vẫn không cần lưu bất kỳ chữ rõ nào.",
       "—"),
      ("CSDL & Ổ đĩa", "Lưu tin nhắn hoặc trạng thái mới vào Cụm 2, đồng thời ghi vết thao tác vào bảng <code>audit_logs</code> (Cụm 1).",
       "Mọi hành động nhạy cảm của Thanh tra (<code>case.view</code>, <code>case.status</code>, <code>case.reply</code>, <code>evidence.download</code>) đều được ghi lại để Ban Giám đốc kiểm tra chéo, tránh lạm quyền hoặc xóa/sửa dấu vết.",
       "—")])

# ===================== 7. MỞ DANH TÍNH =====================
flow("mo-danh-tinh", "Mở danh tính bài viết / tin nhắn ẩn danh bị báo cáo",
     "Khác với tố giác sai phạm (vô danh vĩnh viễn), tính năng đăng bài hoặc nhắn tin nhóm ẩn danh trên diễn đàn nội bộ áp dụng cơ chế “ẩn danh có kiểm soát”: "
     "không một cá nhân hay một ban nào tự soi được tên tác giả; chỉ khi nội dung bị báo cáo vi phạm VÀ cả Ban Giám đốc lẫn Ban Thanh tra cùng đồng ý mới giải mã được tên.",
     ["Nhân viên", "Máy chủ", "Ban Giám đốc\n(trên App)", "Ban Thanh tra\n(trên App)"],
     [("Nhân viên", "Báo cáo bài hoặc tin\nẩn danh vi phạm", "Lý do ≥ 5 ký tự", "input"),
      ("Máy chủ", "Lưu báo cáo, gửi thông báo\ntới Kiểm duyệt", "Ẩn tên người báo cáo", "backend"),
      ("Ban Giám đốc\n(trên App)", "Thấy chấm đỏ / số đỏ,\nvào xem và đồng ý", "Phê duyệt 1/2 + lý do", "input"),
      ("Máy chủ", "Ghi nhận lượt duyệt 1/2\nvà ghi nhật ký kiểm toán", "unmask_approvals", "backend"),
      ("Ban Thanh tra\n(trên App)", "Thấy chấm đỏ / số đỏ,\nvào xem và đồng ý", "Phê duyệt 2/2 + lý do", "input"),
      ("Máy chủ", "Đủ 2/2: ghép 2 mảnh khóa\ngiải mã tên tác giả", "XOR 2 KEK → user_id", "focal"),
      ("Ban Giám đốc\n(trên App)", "Xem được tên tác giả\ncủa đúng nội dung đó", "Các bài khác vẫn ẩn", "input")],
     [("Nhân viên", "Nhấn giữ tin nhắn trong nhóm (hoặc bấm nút <strong>⋮</strong> trên bài viết) → chọn <strong>Báo cáo</strong>, chọn lý do gợi ý hoặc tự nhập lý do (tối thiểu 5 ký tự).",
       "Danh sách báo cáo gửi lên kiểm duyệt <strong>không hiển thị tên người đã bấm báo cáo</strong> — người bị báo cáo không biết ai đã tố giác mình để trả thù.",
       "Mỗi người chỉ báo cáo mỗi bài/tin tối đa 1 lần; báo cáo trùng hệ thống sẽ báo đã ghi nhận trước đó."),
      ("Máy chủ", "Lưu vào bảng <code>post_reports</code> / <code>message_reports</code>. Chỉ các bài hoặc tin nhắn gửi ở chế độ <strong>Ẩn danh</strong> mới xuất hiện trong danh sách Kiểm duyệt (vì bài/tin thường đã hiện sẵn tên).",
       "Các bài viết ẩn danh hoặc tin nhắn ẩn danh chưa từng bị ai báo cáo thì <strong>không bao giờ</strong> đưa được vào danh sách xin mở danh tính.",
       "—"),
      ("Ban Giám đốc", "Khi có báo cáo mới (hoặc phê duyệt mới), ứng dụng của Ban Giám đốc và Ban Thanh tra tự động bật <strong>chấm đỏ</strong> trên tab <strong>Trò chuyện</strong> và <strong>huy hiệu số đỏ</strong> trên nút <strong>Kiểm duyệt</strong>. Ban Giám đốc bấm vào xem nội dung, đọc lý do báo cáo (phân biệt rõ <code>Bài viết: ...</code> và <code>Nhóm: ...</code>), rồi bấm <strong>Đồng ý mở danh tính</strong> kèm lý do.",
       "Lý do mở danh tính là bắt buộc (≥ 5 ký tự) để lưu hồ sơ giải trình.",
       "—"),
      ("Máy chủ", "Ghi phê duyệt của vai trò <code>BOARD_DIRECTOR</code> vào CSDL và lưu nhật ký <code>identity.approve</code> vào <code>audit_logs</code>.",
       "Ràng buộc duy nhất theo từng vai trò: một bên (hoặc nhiều người cùng một vai trò) không thể bấm duyệt 2 lần để tự ý mở danh tính.",
       "Nếu cùng vai trò bấm duyệt lần nữa → trả lỗi 409."),
      ("Ban Thanh tra", "Ban Thanh tra mở mục <strong>Kiểm duyệt</strong> trên App (cũng thấy huy hiệu số đỏ nhắc việc đang chờ duyệt), xem xét độc lập và bấm đồng ý kèm lý do.",
       "Hai ban kiểm soát chéo lẫn nhau: nếu một bên thấy không đáng mở danh tính và từ chối không bấm, bên còn lại không bao giờ biết tên tác giả.",
       "—"),
      ("Máy chủ", "Khi kiểm tra thấy đã có đủ phê duyệt của cả <code>BOARD_DIRECTOR</code> và <code>COMPLIANCE_OFFICER</code>, máy chủ dùng <code>identity_board_kek</code> mở mảnh 1, dùng <code>identity_compliance_kek</code> mở mảnh 2, ghép phép <code>XOR</code> tạo lại khóa AES-256-GCM để giải mã <code>user_id</code>.",
       "Nhờ thiết kế khóa chia đôi (Split-Key), thiếu một trong hai mảnh khóa thì về mặt mật mã không thể giải mã được danh tính người đăng.",
       "Nếu mới có 1/2 bên đồng ý → chỉ hiển thị “Đã đồng ý: 1/2”, tuyệt đối chưa giải mã tên."),
      ("Ban Giám đốc & Thanh tra", "Trên màn hình Kiểm duyệt hiện dòng chữ đỏ tên thật và mã nhân viên của tác giả (vd: <em>Trần Thị Bình (NV002)</em>).",
       "Chỉ mở danh tính cho <strong>đúng duy nhất bài viết hoặc tin nhắn bị báo cáo đó</strong>; mọi bài đăng hoặc tin nhắn ẩn danh khác của cùng nhân viên này vẫn giữ ẩn hoàn toàn.",
       "—")])

# ===================== 8. QUẢN TRỊ TÀI KHOẢN =====================
flow("quan-tri", "Quản trị tài khoản và mật khẩu tạm 72 giờ",
     "Quản trị viên quản lý danh sách nhân sự, phân phòng ban, khóa/mở khóa và cấp mật khẩu tạm trên cổng web nội bộ. "
     "Hệ thống áp dụng nguyên tắc tách bạch nhiệm vụ để ngăn Quản trị viên lạm quyền.",
     ["Quản trị viên", "Máy chủ", "CSDL định danh", "Nhân viên"],
     [("Quản trị viên", "Tạo tài khoản mới hoặc\nđặt lại mật khẩu trên web", "/admin/users", "input"),
      ("Máy chủ", "Kiểm quyền và chặn tự\ncấp vai trò đặc quyền", "Chỉ NV / Giám đốc", "backend"),
      ("Máy chủ", "Đặt mật khẩu tạm kèm\nhạn dùng 72 giờ & băm", "bcrypt · hạn 72h", "focal"),
      ("CSDL định danh", "Lưu băm, tăng ver thu hồi\nphiên cũ, ghi nhật ký", "token_version + 1", "store"),
      ("Quản trị viên", "Trao mật khẩu tạm trực\ntiếp cho nhân viên", "Bắt buộc đổi lần đầu", "input"),
      ("Nhân viên", "Đăng nhập bằng MK tạm,\nbị ép đổi mật khẩu mới", "must_change_password", "input"),
      ("Máy chủ", "Kiểm tra độ mạnh MK mới,\nhủy mọi phiên đăng nhập cũ", "≥ 8 ký tự · chữ + số", "backend")],
     [("Quản trị viên", "Truy cập trang <strong>Nhân sự</strong> trên cổng web (trong mạng nội bộ) để tạo nhân viên mới, đổi phòng ban, khóa/mở khóa tài khoản hoặc bấm <strong>Đặt lại mật khẩu</strong>.",
       "Trước khi khóa tài khoản, giao diện luôn hiện hộp thoại xác nhận để tránh bấm nhầm. Đổi phòng ban có hiệu lực ngay: nhân viên lập tức không còn thấy bài viết riêng của phòng ban cũ.",
       "—"),
      ("Máy chủ", "Kiểm tra quyền <code>USER_MANAGE</code> và kiểm tra vai trò được gán nằm trong danh sách cho phép trên web.",
       "<strong>Ngăn leo thang đặc quyền:</strong> Trên giao diện web, Quản trị viên chỉ có thể tạo hoặc quản lý tài khoản <em>Nhân viên</em> và <em>Ban Giám đốc</em>. Không thể tự cấp hoặc đặt lại mật khẩu tài khoản <em>Ban Thanh tra</em> hay <em>Quản trị viên</em> khác (những vai trò đặc quyền này chỉ thao tác được trực tiếp trên máy chủ qua lệnh CLI <code>scripts/manage_roles.py</code>).",
       "Cố gửi request cấp quyền Thanh tra qua web → trả lỗi 403."),
      ("Máy chủ", "Đánh dấu tài khoản phải đổi mật khẩu (<code>must_change_password = true</code>), đặt thời điểm hết hạn mật khẩu tạm sau đúng <strong>72 giờ</strong> và băm bằng <code>bcrypt</code>.",
       "Nếu nhân viên quá 72 giờ không vào đổi mật khẩu tạm, mật khẩu đó tự động vô hiệu hoàn toàn để tránh mật khẩu tạm tồn tại lâu gây rủi ro.",
       "—"),
      ("CSDL định danh", "Lưu mật khẩu băm vào bảng <code>users</code>, tăng <code>token_version</code> lên 1 (nếu là đặt lại mật khẩu) và ghi nhận hành động (<code>user.create</code>, <code>user.lock</code>, <code>user.department</code>) vào bảng <code>audit_logs</code>.",
       "Việc tăng <code>token_version</code> khiến mọi thiết bị đang đăng nhập tài khoản này trước đó (vd. điện thoại bị mất hoặc kẻ gian đang giữ phiên) bị văng ra ngay lập tức.",
       "—"),
      ("Quản trị viên", "Trao mật khẩu tạm trực tiếp cho nhân viên để họ tự đăng nhập lần đầu.",
       "Ban Giám đốc có thể xem lại toàn bộ lịch sử tạo/khóa tài khoản của Quản trị viên trên trang Nhật ký thao tác.",
       "—"),
      ("Nhân viên", "Đăng nhập ứng dụng bằng mật khẩu tạm; ứng dụng tự chuyển ngay sang màn hình <strong>Đổi mật khẩu</strong> và chặn toàn bộ các chức năng khác cho tới khi đổi xong.",
       "Vì Quản trị viên là người biết mật khẩu tạm ban đầu, bắt buộc nhân viên phải đổi sang mật khẩu riêng ngay lập tức để đảm bảo chỉ mình nhân viên biết mật khẩu thật.",
       "Nếu quá hạn 72 giờ → báo lỗi và yêu cầu liên hệ Quản trị viên cấp lại."),
      ("Máy chủ", "Kiểm tra mật khẩu mới: dài từ <strong>8 ký tự</strong> trở lên (tối đa 72 byte), có cả chữ cái và chữ số, khác mật khẩu hiện tại và không chứa mã nhân viên; sau đó tăng <code>token_version</code> và xóa cờ mật khẩu tạm.",
       "Mọi phiên cũ trước khi đổi mật khẩu đều bị đăng xuất; chỉ phiên mới trên máy đang đổi được giữ lại.",
       "Mật khẩu yếu hoặc trùng mã nhân viên → trả lỗi 400 kèm hướng dẫn cụ thể.")])

# ===================== 9. XÓA NHANH =====================
flow("xoa-nhanh", "Xóa nhanh dữ liệu tố giác trên điện thoại (Panic PIN)",
     "Dùng trong tình huống khẩn cấp khi người tố giác bị gây sức ép hoặc ép buộc mở điện thoại kiểm tra. "
     "Chỉ với một mã PIN khẩn cấp, toàn bộ dấu vết tố giác của tài khoản đang dùng trên máy bị hủy sạch trong tích tắc nhưng hồ sơ đã gửi lên Ban Thanh tra vẫn an toàn.",
     ["Nhân viên", "Ứng dụng", "Kho khóa\n(Keystore)", "Kho SQLCipher"],
     [("Nhân viên", "Vào Hồ sơ → ⋮ → Xóa\nnhanh, nhập mã khẩn cấp", "6–8 chữ số", "input"),
      ("Ứng dụng", "Đối chiếu mã khẩn cấp\nbằng băm PBKDF2", "120.000 vòng + salt", "backend"),
      ("Kho khóa\n(Keystore)", "Hủy vĩnh viễn chìa khóa\nmở kho của tài khoản này", "Crypto-shredding", "focal"),
      ("Kho SQLCipher", "Ghi đè ngẫu nhiên rồi xóa\ntệp kho và tệp phụ", "Shredding · AES-256", "store"),
      ("Ứng dụng", "Gỡ thông báo hệ thống\nvà xóa phiên đăng nhập", "cancelAll · VaultOwner", "backend"),
      ("Ứng dụng", "Đẩy về màn Đăng nhập,\nkhông hiện thông báo xóa", "Xóa sạch dấu vết", "input")],
     [("Nhân viên", "Mở tab <strong>Hồ sơ</strong> (<em>Tố giác của tôi</em>) → bấm menu <strong>⋮</strong> ở góc trên bên phải → chọn <strong>Xóa nhanh dữ liệu</strong>, nhập mã khẩn cấp 6–8 chữ số (mặc định là <code>999999</code>; khuyến nghị đổi sang mã riêng ngay qua mục <strong>⋮ → Đặt mã khẩn cấp</strong>).",
       "Mỗi tài khoản trên máy có mã khẩn cấp riêng. Thao tác chỉ xóa kho của tài khoản đang đăng nhập, không đụng tới kho của tài khoản khác nếu dùng chung thiết bị.",
       "Nhập sai mã → báo “Mã không đúng”, không xóa bất kỳ dữ liệu nào."),
      ("Ứng dụng", "Băm mã người dùng vừa nhập bằng <strong>PBKDF2-HMAC-SHA256</strong> (120.000 vòng lặp kèm muối <code>salt</code> ngẫu nhiên) rồi so sánh thời gian hằng (<code>MessageDigest.isEqual</code>) với mã băm lưu trong <code>SharedPreferences</code>.",
       "Ứng dụng không bao giờ lưu mã khẩn cấp ở dạng chữ rõ, nên người xem trộm dữ liệu máy cũng không dò ra được mã PIN của bạn.",
       "—"),
      ("Kho khóa (Keystore)", "Gọi <code>VaultKey.destroy(...)</code> xóa vĩnh viễn bản chìa khóa đã bọc của kho tài khoản này (vốn được bảo vệ bởi khóa AES-256-GCM trong chip bảo mật <strong>Android Keystore</strong>).",
       "<strong>Crypto-shredding (Hủy bằng xóa khóa):</strong> Ngay cả khi hệ điều hành hoặc phần mềm khôi phục còn lưu lại bản sao của tệp cơ sở dữ liệu cũ, khi đã mất chìa khóa giải mã thì bản sao đó hoàn toàn vô dụng.",
       "—"),
      ("Kho SQLCipher", "Hàm <code>emergencyWipe()</code> tiến hành <strong>ghi đè toàn bộ byte của tệp kho <code>vault_&lt;ownerId&gt;.db</code> bằng dữ liệu ngẫu nhiên</strong> (<code>SecureRandom</code>), rồi xóa cả tệp chính lẫn các tệp phụ <code>-journal</code>, <code>-wal</code>, <code>-shm</code> (xóa sạch cả danh sách tố giác lẫn tin nhắn đã gửi).",
       "<strong>Forensic Shredding:</strong> Kết hợp cả xóa khóa lẫn ghi đè vật lý giúp các công cụ phục hồi dữ liệu trên bộ nhớ flash không thể khôi phục nội dung cũ. Hồ sơ đã nộp trên máy chủ của Ban Thanh tra <strong>vẫn còn nguyên</strong>.",
       "—"),
      ("Ứng dụng", "Gỡ bỏ toàn bộ thông báo của ứng dụng trên thanh trạng thái (<code>CaseNotificationManager.cancelAll</code>), xóa thông báo nổi trong app và xóa trạng thái phiên <code>VaultOwner</code> / JWT.",
       "Không để sót một thông báo hay chấm đỏ nào trên điện thoại.",
       "—"),
      ("Ứng dụng", "Quay ngay về màn hình Đăng nhập như lúc mới mở ứng dụng, cố ý không hiện dòng thông báo <em>“Đã xóa dữ liệu thành công”</em>.",
       "Người đứng cạnh hoặc kẻ ép buộc kiểm tra máy sẽ không thấy dấu hiệu vừa có dữ liệu bị xóa khẩn cấp.",
       "—")])


CSS = """
*,*::before,*::after{box-sizing:border-box;margin:0;padding:0}
:root{--paper:%s;--ink:%s;--muted:%s;--accent:%s;--rule:rgba(15,23,42,.12);
--sans:'Be Vietnam Pro',system-ui,sans-serif;--serif:'Noto Serif',Georgia,serif;--mono:'IBM Plex Mono',ui-monospace,monospace}
body{font-family:var(--sans);background:var(--paper);color:var(--ink);line-height:1.6;padding:3rem 1.5rem}
.page{max-width:1880px;margin:0 auto}
.eyebrow{font-family:var(--mono);font-size:.72rem;font-weight:500;letter-spacing:.14em;text-transform:uppercase;color:var(--muted);margin-bottom:.5rem}
h1{font-family:var(--serif);font-weight:400;font-size:clamp(1.7rem,2.6vw + .8rem,2.4rem);line-height:1.15;letter-spacing:-.01em;margin-bottom:.8rem}
.lead{max-width:860px;color:var(--muted);margin-bottom:1.6rem}
nav.toc{display:grid;grid-template-columns:repeat(auto-fill,minmax(280px,1fr));gap:.45rem 1.5rem;margin-bottom:3rem;padding:1rem 0;border-top:1px solid var(--rule);border-bottom:1px solid var(--rule)}
nav.toc a{color:var(--ink);text-decoration:none;font-size:.95rem}
nav.toc a span{font-family:var(--mono);color:var(--accent);margin-right:.5rem}
nav.toc a:hover{color:var(--accent)}
section{margin-bottom:4rem;scroll-margin-top:1rem}
h2{font-family:var(--serif);font-weight:400;font-size:1.6rem;line-height:1.2;margin-bottom:.5rem}
h2 small{font-family:var(--mono);font-size:.8rem;color:var(--accent);margin-right:.6rem;vertical-align:middle}
section > p{max-width:880px;color:var(--muted);margin-bottom:1.1rem}
.flow{display:block}
.figure{overflow-x:auto;border:1px solid var(--rule);border-radius:8px;background:var(--paper);margin-bottom:1.2rem;align-self:start}
.figure svg{display:block;margin:0 auto;width:100%%}
ol.steps{list-style:none;counter-reset:none}
ol.steps li{display:grid;grid-template-columns:2rem 1fr;gap:0 .75rem;padding:.9rem 0;border-bottom:1px solid var(--rule)}
ol.steps li:first-child{border-top:1px solid var(--ink)}
.num{font-family:var(--mono);font-weight:600;color:#fff;background:var(--ink);border-radius:3px;font-size:.75rem;height:1.35rem;display:flex;align-items:center;justify-content:center;margin-top:.15rem}
.num.focal{background:var(--accent)}
.who{font-weight:600;font-size:.84rem;color:var(--accent);text-transform:none;margin-bottom:.2rem}
.what{font-size:.96rem;color:var(--ink)}
.meta{display:grid;grid-template-columns:5.2rem 1fr;gap:.35rem .6rem;margin-top:.5rem;font-size:.88rem;color:var(--muted);line-height:1.55}
.meta b{font-family:var(--mono);font-size:.68rem;font-weight:600;letter-spacing:.08em;text-transform:uppercase;padding-top:.22rem}
.meta b.sec{color:var(--accent)}
.legend{display:flex;flex-wrap:wrap;gap:.4rem 1.6rem;margin:-.4rem 0 1.6rem;font-size:.9rem;color:var(--muted)}
.legend span{display:inline-flex;align-items:center;gap:.5rem}
.legend i{display:inline-block;width:20px;height:12px;border-radius:2px;border:1px solid}
@media (min-width:1400px){.flow{display:grid;grid-template-columns:minmax(868px,1.15fr) minmax(0,1fr);gap:2.5rem}
.figure{position:sticky;top:1rem;margin-bottom:0;max-height:calc(100vh - 2rem);overflow:auto}}
code{font-family:var(--mono);font-size:.85em;background:rgba(37,71,208,.07);padding:0 .28em;border-radius:3px}
.storage-table-wrap{overflow-x:auto;background:#fff;border:1px solid var(--rule);border-radius:8px;margin-bottom:1.5rem}
table.storage-table{width:100%%;border-collapse:collapse;font-size:.92rem;min-width:780px}
table.storage-table th{text-align:left;font-family:var(--mono);font-size:.72rem;text-transform:uppercase;letter-spacing:.06em;color:var(--muted);background:rgba(15,23,42,.03);padding:.8rem 1rem;border-bottom:1px solid var(--ink)}
table.storage-table td{padding:.85rem 1rem;border-bottom:1px solid var(--rule);vertical-align:top;color:var(--ink);line-height:1.55}
table.storage-table tr:last-child td{border-bottom:none}
table.storage-table td:first-child{font-weight:600;white-space:nowrap}
.tag{display:inline-block;font-family:var(--mono);font-size:.7rem;font-weight:600;padding:.12rem .45rem;border-radius:4px;margin-right:.25rem;vertical-align:middle}
.tag-srv{background:rgba(37,71,208,.1);color:var(--accent)}
.tag-cli{background:rgba(15,159,110,.12);color:#0b6b4a}
.tag-both{background:rgba(194,122,10,.14);color:#8a5300}
.storage-map{display:grid;grid-template-columns:repeat(auto-fit,minmax(340px,1fr));gap:1.25rem;margin-bottom:3rem}
.storage-card{background:#fff;border:1px solid var(--rule);border-radius:8px;padding:1.2rem 1.4rem}
.storage-card h3{font-size:1.02rem;font-weight:600;margin-bottom:.7rem;display:flex;align-items:center;gap:.5rem}
.storage-card h3 small{font-family:var(--mono);font-size:.7rem;color:var(--accent);text-transform:uppercase;letter-spacing:.08em}
.storage-card ul{list-style:none}
.storage-card li{padding:.55rem 0;border-top:1px solid var(--rule);font-size:.91rem;color:var(--ink)}
.storage-card li span{display:block;font-size:.85rem;color:var(--muted);margin-top:.2rem;line-height:1.5}
footer{color:var(--muted);font-size:.85rem;border-top:1px solid var(--rule);padding-top:1rem}
@media print{body{padding:0}section{break-inside:avoid-page}.figure{position:static;max-height:none}.figure{border:none}}
""" % (PAPER, INK, MUTED, ACCENT)

parts = []
parts.append("<!DOCTYPE html>\n<html lang=\"vi\">\n<head>\n<meta charset=\"UTF-8\">\n"
             "<meta name=\"viewport\" content=\"width=device-width, initial-scale=1.0\">\n"
             "<title>Sơ đồ luồng chức năng · Cổng Nội Bộ</title>\n"
             "<link href=\"https://fonts.googleapis.com/css2?family=Be+Vietnam+Pro:wght@400;500;600&family=IBM+Plex+Mono:wght@400;500;600&family=Noto+Serif:ital@0;1&display=swap\" rel=\"stylesheet\">\n"
             f"<style>{CSS}</style>\n</head>\n<body>\n<div class=\"page\">\n")
parts.append('<p class="eyebrow">Swimlane · Cổng Nội Bộ (ATBM)</p>\n<h1>Sơ đồ luồng từng chức năng &amp; Cơ chế bảo mật</h1>\n'
             '<p class="lead">Tài liệu này mô tả chi tiết đường đi của dữ liệu trong toàn bộ hệ thống. Mỗi sơ đồ đọc từ trên xuống dưới; mỗi cột là một thành phần tham gia (Người dùng, Ứng dụng, Máy chủ, Cơ sở dữ liệu). '
             'Các ô viền xanh là những bước bảo mật quan trọng nhất. Phần chữ bên cạnh giải thích đầy đủ: <strong>việc gì xảy ra</strong>, <strong>tại sao làm vậy để bảo mật</strong> và <strong>khi có lỗi hệ thống xử lý ra sao</strong>. '
             'Nếu muốn xem thêm chứng minh toán học, đọc <code>docs/security-whitepaper.md</code> và <code>docs/ky-thuat-atbm.md</code>.</p>\n')
parts.append('<div class="legend">' + ''.join(
    f'<span><i style="background:{TREAT[k][0]};border-color:{TREAT[k][1]}"></i>{esc(t)}</span>' for k, t in LEGEND) + '</div>\n')
parts.append('<nav class="toc"><a href="#noi-luu-du-lieu"><span>00</span>Dữ liệu lưu ở đâu? (Theo loại &amp; Client / Server)</a>' + "".join(
    f'<a href="#{f["slug"]}"><span>{i + 1:02d}</span>{esc(f["title"])}</a>' for i, f in enumerate(FLOWS)) + '</nav>\n')
parts.append('''<section id="noi-luu-du-lieu">
<h2><small>00</small>Dữ liệu lưu ở đâu? (Theo từng loại dữ liệu &amp; Client / Server)</h2>
<p>Hệ thống lưu dữ liệu ở hai phía: <strong>trên điện thoại người dùng (Client)</strong> và <strong>trên máy chủ công ty (Server)</strong>. Riêng trên máy chủ, cơ sở dữ liệu được tách thành <strong>2 cụm bảng độc lập</strong> trong cùng tệp <code>backend/app.db</code> (Cụm 1 chứa thông tin có tên nhân viên; Cụm 2 chỉ chứa hồ sơ tố giác ẩn danh, hoàn toàn không nối khóa sang Cụm 1).</p>
<div class="storage-table-wrap">
  <table class="storage-table">
    <thead>
      <tr>
        <th>Loại dữ liệu</th>
        <th>Lưu ở phía nào</th>
        <th>Nằm ở bảng / tệp nào</th>
        <th>Lưu dưới dạng gì &amp; ý nghĩa bảo mật</th>
      </tr>
    </thead>
    <tbody>
      <tr>
        <td>Tài khoản &amp; Mật khẩu</td>
        <td><span class="tag tag-srv">Server</span> Cụm 1</td>
        <td><code>backend/app.db</code> → bảng <code>users</code>, <code>login_attempts</code></td>
        <td>Mã nhân viên, họ tên, phòng ban, vai trò lưu dạng chữ rõ để hiển thị. Mật khẩu luôn là <strong>mã băm <code>bcrypt</code></strong> (không thể giải mã ngược lại mật khẩu gốc). Bảng <code>login_attempts</code> chỉ lưu số lần đăng nhập sai để tạm khóa chống dò mật khẩu.</td>
      </tr>
      <tr>
        <td>Phiên đăng nhập (JWT / Cookie)</td>
        <td><span class="tag tag-cli">Client</span></td>
        <td>App Android: <strong>RAM</strong><br>Web Admin: Cookie <code>admin_token</code></td>
        <td>Là thẻ phiên <strong>JWT</strong> ký bằng <code>HS256</code> có hạn 15 phút. Trên điện thoại chỉ nằm trong RAM (đóng hẳn app hoặc đăng xuất là mất, không ghi ra tệp). Trên Web dùng cookie <code>HttpOnly</code> và <code>SameSite=Lax</code> để mã độc không đọc trộm được.</td>
      </tr>
      <tr>
        <td>Bài viết &amp; Bình luận</td>
        <td><span class="tag tag-srv">Server</span> Cụm 1</td>
        <td><code>backend/app.db</code> → <code>posts</code>, <code>comments</code>, <code>post_audiences</code>, <code>post_acknowledgements</code>, <code>anonymous_posts</code>, <code>post_reports</code></td>
        <td>Tiêu đề, nội dung và bình luận lưu dạng chữ UTF-8. Nếu người dùng chọn <strong>Đăng ẩn danh</strong>: hệ thống bỏ trống cột người đăng (<code>author_id = NULL</code>), còn ID thật của người đăng bị <strong>mã hóa AES-256-GCM bằng một khóa cắt làm 2 mảnh</strong> (1 mảnh do Ban Giám đốc giữ, 1 mảnh do Ban Thanh tra giữ — thiếu 1 bên thì không mở được).</td>
      </tr>
      <tr>
        <td>Tệp đính kèm (Bảng tin / Chat)</td>
        <td><span class="tag tag-srv">Server</span> Cụm 1 + Ổ đĩa</td>
        <td>Thông tin tệp: <code>app.db</code> → <code>attachments</code><br>Nội dung tệp: <code>backend/uploads/docs/&lt;uid&gt;.bin</code></td>
        <td>Mỗi tệp được mã hóa riêng bằng một khóa ngẫu nhiên (<code>AES-256-GCM</code>), sau đó khóa này được bọc lại bằng khóa tổng của máy chủ (<code>chat_content_kek</code>) kèm nhãn ràng buộc để chống tráo tệp sang bài khác. Ảnh trước khi lưu đã được xóa sạch EXIF/GPS.</td>
      </tr>
      <tr>
        <td>Tin nhắn Chat nội bộ (riêng &amp; nhóm)</td>
        <td><span class="tag tag-srv">Server</span> Cụm 1</td>
        <td><code>backend/app.db</code> → <code>conversations</code>, <code>conversation_members</code>, <code>chat_messages</code>, <code>message_reports</code>, <code>unmask_approvals</code></td>
        <td>Nội dung tin nhắn <strong>luôn được mã hóa AES-256-GCM</strong> trước khi lưu vào CSDL (mỗi tin 1 khóa riêng, có nhãn ràng buộc đúng phòng chat). Nếu gửi ở chế độ ẩn danh trong nhóm: bỏ trống <code>sender_id</code> và niêm phong ID người gửi chia 2 mảnh khóa giống bài viết ẩn danh.</td>
      </tr>
      <tr>
        <td>Hồ sơ tố giác ẩn danh</td>
        <td><span class="tag tag-both">Server &amp; Client</span></td>
        <td><strong>Server (Cụm 2):</strong> <code>app.db</code> → <code>whistle_cases</code><br><strong>Client (Android):</strong> <code>vault_&lt;ownerId&gt;.db</code> → <code>vault_cases</code></td>
        <td><strong>Trên Server:</strong> hoàn toàn không có tên nhân viên, mã NV hay IP; tiêu đề và mô tả là <strong>bản mã ECIES</strong> (chỉ mình Ban Thanh tra có khóa riêng để mở); giờ gửi (<code>created_bucket</code>) bị làm tròn thành giờ chẵn.<br><strong>Trên điện thoại:</strong> lưu vào kho <strong>SQLCipher</strong> mã hóa AES-256 tách riêng theo từng tài khoản, giữ <code>case_token</code>, khóa riêng của đơn, tiêu đề và trạng thái.</td>
      </tr>
      <tr>
        <td>Bằng chứng tố giác (Ảnh / Video / File)</td>
        <td><span class="tag tag-srv">Server</span> Cụm 2 + Ổ đĩa</td>
        <td>Tham chiếu: <code>app.db</code> → <code>case_evidences</code><br>Nội dung: <code>backend/uploads/evidences/&lt;uuid&gt;.enc</code></td>
        <td>Ảnh/video/ghi âm đã được tẩy vị trí GPS, tên máy và thời điểm quay từ điện thoại (bản tạm trong <code>cacheDir</code> xóa ngay sau khi gửi). Trên ổ đĩa máy chủ, mỗi tệp được mã hóa thành định dạng <code>.enc</code> bằng <code>File_Key</code> ngẫu nhiên, rồi <code>File_Key</code> bọc bằng khóa công khai của Ban Thanh tra (cả tên tệp gốc cũng bị mã hóa).</td>
      </tr>
      <tr>
        <td>Chat E2EE trong hồ sơ tố giác</td>
        <td><span class="tag tag-both">Server &amp; Client</span></td>
        <td><strong>Server (Cụm 2):</strong> <code>app.db</code> → <code>case_messages</code><br><strong>Client (Android):</strong> <code>vault_&lt;ownerId&gt;.db</code> → <code>vault_sent_messages</code></td>
        <td><strong>Trên Server:</strong> tin nhắn hai chiều đều là <strong>bản mã ECIES</strong> kèm chữ ký <strong>ECDSA</strong> chống giả mạo; tin của Thanh tra có thêm bản sao mã hóa riêng (<code>officer_copy</code>) để Thanh tra đọc lại lịch sử trên web.<br><strong>Trên điện thoại:</strong> lưu bản gốc tin người tố giác đã gửi vào <code>vault_sent_messages</code> (SQLCipher) để đọc lại được, và tự hủy sạch nếu kích hoạt Panic PIN.</td>
      </tr>
      <tr>
        <td>Hạn mức sử dụng (Quota)</td>
        <td><span class="tag tag-srv">Server</span> Cụm 1</td>
        <td><code>backend/app.db</code> → <code>blind_sign_quotas</code>, <code>anonymous_post_quotas</code></td>
        <td><code>blind_sign_quotas</code> giới hạn tối đa <strong>5 lượt tố giác/tuần</strong> (chỉ lưu mã tuần <code>YYYYWW</code>); <code>anonymous_post_quotas</code> giới hạn tổng <strong>5 lượt đăng bài + nhắn tin ẩn danh/ngày</strong> (chỉ lưu ngày). Cả hai <strong>tuyệt đối không lưu giờ phút</strong> để chống soi thời điểm gửi.</td>
      </tr>
      <tr>
        <td>Khóa mật mã &amp; Mã khẩn cấp</td>
        <td><span class="tag tag-both">Server &amp; Client</span></td>
        <td><strong>Server:</strong> thư mục <code>backend/keys/</code> (<code>chmod 700/600</code>)<br><strong>Client:</strong> <code>Android Keystore</code> + <code>SharedPreferences</code></td>
        <td><strong>Trên Server:</strong> lưu khóa RSA-2048 (ký mù), khóa ECC P-256 (Thanh tra giải mã &amp; ký), các khóa KEK nội bộ và <code>jwt_secret.key</code>.<br><strong>Trên điện thoại:</strong> <code>Android Keystore</code> giữ khóa phần cứng bọc mật khẩu kho SQLCipher; <code>SharedPreferences</code> giữ bản khóa đã bọc và mã băm <strong>PBKDF2-HMAC-SHA256</strong> (120.000 vòng) của Mã khẩn cấp.</td>
      </tr>
      <tr>
        <td>Nhật ký kiểm toán &amp; Log hệ thống</td>
        <td><span class="tag tag-srv">Server</span> Cụm 1 + File</td>
        <td><code>app.db</code> → <code>audit_logs</code><br>File: <code>backend/logs/app.log</code></td>
        <td><code>audit_logs</code> chỉ ghi các thao tác nhạy cảm của người có đặc quyền (Thanh tra, Admin, Ban Giám đốc) để chống lạm quyền — không ghi hoạt động nhân viên thường. File <code>app.log</code> tắt hoàn toàn IP và bỏ qua log truy cập của luồng ẩn danh <code>/api/v1/anonymous/*</code>.</td>
      </tr>
    </tbody>
  </table>
</div>
<div class="storage-map">
  <div class="storage-card">
    <h3><small>Client</small>Tóm tắt phần lưu trên điện thoại Android</h3>
    <ul>
      <li><strong>RAM (tạm thời)</strong><span>Giữ thẻ phiên <code>JWT</code>, vai trò, mã nhân viên — mất ngay khi đăng xuất hoặc đóng hẳn app.</span></li>
      <li><strong>Kho <code>SQLCipher</code> (<code>vault_&lt;ownerId&gt;.db</code>)</strong><span>Cơ sở dữ liệu mã hóa AES-256 trên đĩa, mỗi tài khoản 1 tệp riêng (<code>ownerId = HMAC-SHA256(mã NV)</code>). Chứa danh sách hồ sơ đã nộp (<code>vault_cases</code>) và tin đã gửi (<code>vault_sent_messages</code>). Bị ghi đè ngẫu nhiên và xóa sạch khi nhập Mã khẩn cấp.</span></li>
      <li><strong><code>Android Keystore</code> &amp; <code>SharedPreferences</code></strong><span>Chip bảo mật giữ khóa gốc bọc mật khẩu kho; <code>SharedPreferences</code> giữ mật khẩu kho đã bọc và băm PBKDF2 của Mã khẩn cấp. Chặn sao lưu đám mây và chặn chuyển sang máy khác.</span></li>
    </ul>
  </div>
  <div class="storage-card">
    <h3><small>Server</small>Tóm tắt phần lưu trên máy chủ Backend</h3>
    <ul>
      <li><strong>SQLite <code>backend/app.db</code> (chế độ WAL)</strong><span>Chứa hai cụm bảng tách biệt: <strong>Cụm 1</strong> (người dùng, bài viết, chat mã hóa, quota, nhật ký đặc quyền) và <strong>Cụm 2</strong> (chỉ chứa hồ sơ tố giác mã hóa ECIES, không cột định danh, không khóa ngoại nối sang Cụm 1).</span></li>
      <li><strong>Thư mục <code>backend/uploads/</code></strong><span>Lưu toàn bộ tệp ở dạng đã mã hóa (<code>evidences/*.enc</code> và <code>docs/*.bin</code>). Không mở truy cập tĩnh trực tiếp; mọi lượt tải đều qua route kiểm tra quyền.</span></li>
      <li><strong>Thư mục <code>backend/keys/</code> &amp; <code>backend/logs/</code></strong><span>Thư mục khóa siết quyền chỉ chủ sở hữu đọc được (<code>chmod 700/600</code>); log hệ thống tắt hoàn toàn địa chỉ IP và không ghi đường dẫn ẩn danh.</span></li>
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
             'Khi luồng thay đổi, cập nhật kịch bản sinh và chạy lại <code>python3 docs/gen_so_do_luong.py</code>.</footer>\n</div>\n</body>\n</html>\n')
open(OUT, "w").write("".join(parts))
print("wrote", OUT, len(FLOWS), "flows")
