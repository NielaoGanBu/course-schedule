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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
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

/** 「我的」页顶部的状态小格：本周、提醒、后台运行 */
data class MeStat(
    val label: String,
    val value: String,
    val good: Boolean = true,
    val onClick: (() -> Unit)? = null,
)

/** 学号末两位做的字母头像；演示课表显示“演” */
fun monogramOf(username: String): String {
    val digits = username.filter { it.isDigit() }
    return when {
        digits.length >= 2 -> digits.takeLast(2)
        username.isNotBlank() -> username.trim().take(1).uppercase()
        else -> "演"
    }
}

/** 渐变底色的圆形头像，今天页右上角和「我的」页顶部共用，保证两处看起来是同一个人 */
@Composable
fun MonogramAvatar(username: String, size: Dp, modifier: Modifier = Modifier) {
    val colors = LocalKbColors.current
    val top = lerp(colors.accent, Color.White, if (colors.dark) 0.18f else 0.26f)
    val bottom = lerp(colors.accent, Color.Black, if (colors.dark) 0.18f else 0.10f)
    Box(
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .background(Brush.linearGradient(listOf(top, bottom)))
            .border(1.dp, Color.White.copy(alpha = if (colors.dark) 0.16f else 0.4f), CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            monogramOf(username),
            fontSize = (size.value * 0.38f).sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = (-0.3).sp,
            color = Color.White,
            style = TabNumStyle,
        )
    }
}

/**
 * 「我的」：从今天页右上角头像处展开的整页。头部是账号和三格状态，下面按提醒、外观、连接、数据、关于分组。
 * 进出和预测性返回的动画由调用方（KbApp）用 graphicsLayer 处理，这里只管内容。
 */
@Composable
fun MeScreen(
    username: String,
    savedAt: Instant?,
    stats: List<MeStat>,
    // 多校测试版网页导入时没有学号，显示学校名
    accountTitle: String? = null,
    groups: List<Pair<String, List<MeRow>>>,
    versionName: String,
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
        // 标题在左，关闭在右：和打开它的头像在同一个角落，点哪里来就从哪里回去
        Spacer(Modifier.height(12.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "我的",
                fontSize = 26.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = (-0.5).sp,
                color = colors.text,
                modifier = Modifier.weight(1f),
            )
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(CircleShape)
                    .background(colors.surface)
                    .border(1.dp, colors.border, CircleShape)
                    .bouncyClick(pressedScale = 0.88f, role = Role.Button, onClick = onBack)
                    .semantics { contentDescription = "关闭" },
                contentAlignment = Alignment.Center,
            ) { IconClose(color = colors.muted, size = 14.dp) }
        }

        // 账号卡：头像、学号、课表更新时间、重新同步；下面三格是一眼能看懂的状态
        Spacer(Modifier.height(16.dp))
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(24.dp))
                .background(colors.surface)
                .border(1.dp, colors.border, RoundedCornerShape(24.dp))
                .padding(16.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                MonogramAvatar(username = accountTitle ?: username, size = 52.dp)
                Spacer(Modifier.width(13.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        accountTitle ?: if (username.isNotBlank()) username else "演示课表",
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        color = colors.text,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = TabNumStyle,
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        savedAt?.atZone(ZoneId.systemDefault())?.let { "课表更新于 ${it.toLocalDate().md()} ${it.toLocalTime().hm()}" }
                            ?: "上海理工大学",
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
            if (stats.isNotEmpty()) {
                Spacer(Modifier.height(14.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    stats.forEach { stat -> StatCell(stat, Modifier.weight(1f)) }
                }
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

        // 页脚：品牌和版本，像系统设置的“关于本机”一样收尾
        Spacer(Modifier.height(26.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            KbLogoMark(size = 18.dp)
            Spacer(Modifier.width(7.dp))
            Text(
                "上理课表 v$versionName",
                fontSize = 12.sp,
                color = colors.muted.copy(alpha = 0.8f),
                style = TabNumStyle,
            )
        }
        Spacer(Modifier.height(36.dp))
        Spacer(Modifier.navigationBarsPadding())
    }
}

@Composable
private fun StatCell(stat: MeStat, modifier: Modifier = Modifier) {
    val colors = LocalKbColors.current
    val click = stat.onClick
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .background(colors.surfaceSubtle)
            .then(if (click != null) Modifier.bouncyClick(pressedScale = 0.95f, role = Role.Button, onClick = click) else Modifier)
            .padding(horizontal = 10.dp, vertical = 9.dp),
    ) {
        Text(stat.label, fontSize = 11.sp, color = colors.muted, maxLines = 1)
        Spacer(Modifier.height(3.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .size(6.dp)
                    .clip(CircleShape)
                    .background(if (stat.good) colors.accent else colors.must),
            )
            Spacer(Modifier.width(5.dp))
            Text(
                stat.value,
                fontSize = 13.5.sp,
                fontWeight = FontWeight.SemiBold,
                color = colors.text,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = TabNumStyle,
            )
        }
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
