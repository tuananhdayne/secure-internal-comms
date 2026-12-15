package com.atbm.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material.icons.outlined.TheaterComedy
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Màu nhận diện cố định theo tên (cùng một người luôn cùng màu ở mọi màn hình).
 * Tông trầm, đủ tương phản với chữ trắng/nền nhạt; không dùng đỏ để khỏi lẫn với cảnh báo.
 */
private val PersonTones = listOf(
    Color(0xFF2547D0), Color(0xFF0F766E), Color(0xFFB45309), Color(0xFF7C3AED),
    Color(0xFFBE185D), Color(0xFF15803D), Color(0xFF0369A1), Color(0xFF9A3412),
)

fun personTone(name: String): Color = PersonTones[Math.floorMod(name.trim().hashCode(), PersonTones.size)]

/** Chữ viết tắt kiểu Việt: lấy chữ cái đầu của TÊN (từ cuối), vd. "Nguyễn Văn An" -> "A". */
fun initialsOf(name: String): String =
    name.trim().split(Regex("\\s+")).lastOrNull()?.take(1)?.uppercase().orEmpty()

enum class AvatarKind { PERSON, GROUP, ANONYMOUS }

@Composable
fun PersonAvatar(name: String, size: Dp = 44.dp, kind: AvatarKind = AvatarKind.PERSON) {
    val tone = when (kind) {
        AvatarKind.ANONYMOUS -> Color(0xFF475569)
        else -> personTone(name)
    }
    Box(
        modifier = Modifier.size(size).background(tone.copy(alpha = 0.14f), CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        when (kind) {
            AvatarKind.GROUP -> Icon(Icons.Outlined.Groups, null, tint = tone, modifier = Modifier.size(size * 0.55f))
            AvatarKind.ANONYMOUS -> Icon(Icons.Outlined.TheaterComedy, null, tint = tone, modifier = Modifier.size(size * 0.5f))
            AvatarKind.PERSON -> Text(
                initialsOf(name),
                color = tone,
                fontWeight = FontWeight.SemiBold,
                fontSize = (size.value * 0.42f).sp,
            )
        }
    }
}
