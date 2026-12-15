from datetime import datetime, timezone
from fastapi import APIRouter, Depends, HTTPException, status
from sqlalchemy.orm import Session

from app.core.config import settings
from app.db.session import get_db
from app.models.identified import User, BlindSignQuota
from app.crypto.key_manager import key_manager
from app.crypto.blind_signature import BlindSignatureEngine, parse_rsa_int
from app.schemas.compliance import OfficerKeysResponse, BlindSignRequest, BlindSignResponse
from app.api.deps import require_permission
from app.services.quota import consume_quota, used
from app.core.permissions import Perm

router = APIRouter(tags=["Compliance & Blind Signatures"])


@router.get("/public-keys", response_model=OfficerKeysResponse)
def get_public_keys() -> OfficerKeysResponse:
    """Công khai cặp khóa công khai của Ban Thanh tra:
    1. RSA-2048 (e, n): Phục vụ thuật toán ký mù bảo đảm tính toàn vẹn và vô danh.
    2. ECC P-256 (chat_pub_hex): Phục vụ mã hóa ECIES nội dung hồ sơ và tin nhắn E2EE.
    """
    e, n = key_manager.rsa_public_numbers
    return OfficerKeysResponse(
        blind_sign_pub={
            "e": hex(e),
            "n": hex(n)
        },
        chat_pub_hex=key_manager.ec_public_key_hex
    )


@router.post("/blind-sign", response_model=BlindSignResponse)
def request_blind_signature(
    req: BlindSignRequest,
    current_user: User = Depends(require_permission(Perm.WHISTLE_SUBMIT)),
    db: Session = Depends(get_db)
) -> BlindSignResponse:
    """Cấp phát chữ ký mù RSA cho nhân viên hợp lệ (Áp dụng Quota hàng tuần).
    
    NGUYÊN TẮC BẢO MẬT TUYỆT ĐỐI (UNLINKABILITY):
    - Server chỉ nhận m* = (H * r^e) mod N đã được làm mù hoàn toàn.
    - Ban Thanh tra không biết nội dung H bên dưới và không thể suy ra chữ ký s sau này.
    - Hệ thống chỉ đếm số lượt `request_count`, TUYỆT ĐỐI KHÔNG GHI THỜI GIAN (timestamp)
      vào bảng `blind_sign_quotas` để triệt tiêu đòn tấn công Timing Correlation.
    """
    # 1. Mã tuần hiện tại (YYYYWW), ví dụ: 202644
    week_epoch = int(datetime.now(timezone.utc).strftime("%Y%W"))
    keys = {"user_id": current_user.id, "week_epoch": week_epoch}

    # 2. Kiểm tra định dạng trước, để yêu cầu sai không tốn lượt
    try:
        m_star = parse_rsa_int(req.blinded_hash)
    except ValueError:
        raise HTTPException(
            status_code=status.HTTP_400_BAD_REQUEST,
            detail="Giá trị băm làm mù (blinded_hash) không đúng định dạng."
        )

    # 3. Trừ lượt NGUYÊN TỬ (an toàn khi gửi đồng thời) — chỉ đếm, không ghi thời điểm
    if not consume_quota(db, BlindSignQuota, keys, "request_count", settings.WEEKLY_BLIND_SIGN_QUOTA):
        db.rollback()
        raise HTTPException(
            status_code=status.HTTP_429_TOO_MANY_REQUESTS,
            detail=f"Bạn đã vượt quá hạn mức xin chữ ký mù trong tuần (Tối đa {settings.WEEKLY_BLIND_SIGN_QUOTA} lượt/tuần)."
        )

    # 4. Ký mù RSA: s* = (m*)^d mod N. Lỗi -> rollback, không mất lượt.
    try:
        s_star = BlindSignatureEngine.blind_sign(m_star)
    except ValueError as e:
        db.rollback()
        raise HTTPException(
            status_code=status.HTTP_400_BAD_REQUEST,
            detail=str(e)
        )
    db.commit()
    request_count = used(db, BlindSignQuota, keys, "request_count")

    return BlindSignResponse(
        blind_signature=hex(s_star),
        remaining_quota=settings.WEEKLY_BLIND_SIGN_QUOTA - request_count
    )
