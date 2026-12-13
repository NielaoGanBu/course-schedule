package top.nyqking.kb.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.Instant
import java.time.ZoneId

/** 「我的」页里的一行 */
data class MeRow(
    val glyph: MenuGlyph,
    val label: String,
    val trailing: String? = null,
    val trailingAccent: Boolean = false,
    val onClick: () -> Unit,
)

/**
 * 「我的」：从今天页右上角头像推入的整页。账号、提醒、外观、连接、数据、关于、退出登录。
 * 进出和预测性返回的动画由调用方（KbApp）用 graphicsLayer 处理，这里只管内容。
 */
@Composable
fun MeScreen(
    username: String,
    savedAt: Instant?,
    // 多校测试版网页导入时没有学号，显示学校名
    accountTitle: String? = null,
    groups: List<Pair<String, List<MeRow>>>,
    onResync: () -> Unit,
    onLogout: () -> Unit,
    onBack: () -> Unit,
) {
    val colors = LocalKbColors.current
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.bg)
            .verticalScroll(rememberScrollState())
            .statusBarsPadding()
            .padding(horizontal = 18.dp),
    ) {
        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(CircleShape)
                    .background(colors.surface)
                    .border(1.dp, colors.border, CircleShape)
                    .bouncyClick(pressedScale = 0.88f, role = Role.Button, onClick = onBack)
                    .semantics { contentDescription = "返回" },
                contentAlignment = Alignment.Center,
            ) { IconChevron(left = true, color = colors.muted, size = 15.dp) }
            Spacer(Modifier.width(10.dp))
            Text("我的", fontSize = 19.sp, fontWeight = FontWeight.Bold, color = colors.text)
        }

        // 账号卡：学号、课表更新时间、重新同步（需要再输一次密码）
        Spacer(Modifier.height(16.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(22.dp))
                .background(colors.surface)
                .border(1.dp, colors.border, RoundedCornerShape(22.dp))
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            KbLogoMark(size = 44.dp)
            Spacer(Modifier.width(13.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    accountTitle ?: if (username.isNotBlank()) "学号 $username" else "演示课表",
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.text,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = TabNumStyle,
                )
                Text(
                    savedAt?.atZone(ZoneId.systemDefault())?.let { "课表更新于 ${it.toLocalDate().md()} ${it.toLocalTime().hm()} · 已离线缓存" } ?: "上理课表",
                    fontSize = 12.sp,
                    color = colors.muted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = TabNumStyle,
                )
            }
            Spacer(Modifier.width(8.dp))
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .background(colors.accentSoft)
                    .bouncyClick(pressedScale = 0.92f, role = Role.Button, onClick = onResync)
                    .padding(horizontal = 13.dp, vertical = 8.dp),
            ) {
                Text("重新同步", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = colors.accent)
            }
        }

        groups.forEach { (title, rows) ->
            Text(
                title,
                fontSize = 12.5.sp,
                fontWeight = FontWeight.SemiBold,
                color = colors.muted,
                modifier = Modifier.padding(start = 4.dp, top = 22.dp, bottom = 8.dp),
            )
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(20.dp))
                    .background(colors.surface)
                    .border(1.dp, colors.border, RoundedCornerShape(20.dp)),
            ) {
                rows.forEachIndexed { i, row ->
                    if (i > 0) Box(Modifier.padding(start = 56.dp).fillMaxWidth().height(1.dp).background(colors.divider))
                    MeRowView(row)
                }
            }
        }

        Spacer(Modifier.height(22.dp))
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(20.dp))
                .background(colors.surface)
                .border(1.dp, colors.border, RoundedCornerShape(20.dp)),
        ) {
            MeRowView(MeRow(MenuGlyph.LOGOUT, "退出登录", onClick = onLogout), destructive = true)
        }
        Spacer(Modifier.height(40.dp))
        Spacer(Modifier.navigationBarsPadding())
    }
}

@Composable
private fun MeRowView(row: MeRow, destructive: Boolean = false) {
    val colors = LocalKbColors.current
    val tint = if (destructive) colors.must else colors.accent
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .bouncyClick(pressedScale = 0.98f, role = Role.Button, onClick = row.onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Start,
    ) {
        Box(
            modifier = Modifier
                .size(30.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(tint.copy(alpha = if (colors.dark) 0.18f else 0.1f)),
            contentAlignment = Alignment.Center,
        ) { MenuIcon(row.glyph, tint) }
        Spacer(Modifier.width(12.dp))
        Text(
            row.label,
            fontSize = 14.5.sp,
            fontWeight = FontWeight.Medium,
            color = if (destructive) colors.must else colors.text,
            modifier = Modifier.weight(1f),
            maxLines = 1,
        )
        if (row.trailing != null) {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .background(if (row.trailingAccent) colors.accentSoft else colors.surfaceSubtle)
                    .padding(horizontal = 8.dp, vertical = 3.dp),
            ) {
                Text(
                    row.trailing,
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = if (row.trailingAccent) colors.accent else colors.muted,
                    style = TabNumStyle,
                )
            }
            Spacer(Modifier.width(6.dp))
        }
        if (!destructive) IconChevron(left = false, color = colors.muted.copy(alpha = 0.7f), size = 12.dp)
    }
}
