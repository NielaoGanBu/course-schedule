package top.nyqking.kb.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import top.nyqking.kb.BuildConfig
import java.time.Instant
import java.time.ZoneId

@Composable
fun LoginScreen(
    initialUsername: String,
    isRefreshing: Boolean,
    lastSavedAt: Instant?,
    loading: Boolean,
    errorMessage: String?,
    onSubmit: (username: String, password: String, rememberPassword: Boolean) -> Unit,
    onForgetPassword: () -> Unit,
    onCancelRefresh: (() -> Unit)?,
    onCheckUpdate: () -> Unit,
    onLoadDemo: (() -> Unit)?,
    // 多校测试版用：左上角名称、菜单里的额外条目、登录卡下方的附加内容。上理版保持默认值不变。
    brandTitle: String = "上理课表",
    extraMenu: List<Pair<String, () -> Unit>> = emptyList(),
    belowCard: (@Composable () -> Unit)? = null,
) {
    val colors = LocalKbColors.current
    val credentials = rememberFormCredentials(initialUsername)
    val username = credentials.username
    val password = credentials.password
    var passwordVisible by remember { mutableStateOf(false) }
    var localError by remember { mutableStateOf<String?>(null) }
    var menuExpanded by remember { mutableStateOf(false) }

    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current

    fun trySubmit() {
        val name = username.trim()
        when {
            name.isBlank() -> localError = "请填写学号"
            password.isEmpty() -> localError = "请填写密码"
            else -> {
                localError = null
                keyboard?.hide()
                onSubmit(name, password, credentials.rememberPassword)
            }
        }
    }

    val shownError = localError ?: errorMessage

    Box(modifier = Modifier.fillMaxSize()) {
        // 淡淡的课表网格 + 顶部冷蓝光晕背景（还原网页登录页气质）
        Canvas(modifier = Modifier.fillMaxSize()) {
            val lineColor = colors.border.copy(alpha = if (colors.dark) 0.35f else 0.6f)
            val rowStep = 64.dp.toPx()
            val colStep = size.width / 5f
            var y = rowStep
            while (y < size.height * 0.75f) {
                drawLine(lineColor, Offset(0f, y), Offset(size.width, y), strokeWidth = 1f)
                y += rowStep
            }
            for (i in 1..4) {
                val x = colStep * i
                drawLine(lineColor, Offset(x, 0f), Offset(x, size.height * 0.75f), strokeWidth = 1f)
            }
        }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0f to colors.accent.copy(alpha = if (colors.dark) 0.14f else 0.08f),
                        0.42f to Color.Transparent,
                        0.72f to colors.bg,
                    ),
                ),
        )

        ElasticOverscrollBox(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .statusBarsPadding()
                .navigationBarsPadding()
                .imePadding()
                .padding(horizontal = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            // 顶部极简栏
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                if (onCancelRefresh != null) {
                    Box(
                        modifier = Modifier
                            .size(38.dp)
                            .clip(CircleShape)
                            .background(colors.surface)
                            .border(1.dp, colors.border, CircleShape)
                            .bouncyClick(pressedScale = 0.88f, onClick = onCancelRefresh),
                        contentAlignment = Alignment.Center,
                    ) {
                        IconChevron(left = true, color = colors.text, size = 15.dp)
                    }
                } else {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        KbLogoMark(size = 24.dp)
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = brandTitle,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = colors.text,
                        )
                    }
                }

                Box {
                    Box(
                        modifier = Modifier
                            .size(38.dp)
                            .clip(CircleShape)
                            .background(colors.surface)
                            .border(1.dp, colors.border, CircleShape)
                            .bouncyClick(pressedScale = 0.88f) { menuExpanded = true },
                        contentAlignment = Alignment.Center,
                    ) {
                        IconMoreDots(color = colors.muted)
                    }
                    DropdownMenu(
                        expanded = menuExpanded,
                        onDismissRequest = { menuExpanded = false },
                        containerColor = colors.surface,
                    ) {
                        DropdownMenuItem(
                            text = { Text("检查 App 更新", color = colors.text, fontSize = 14.sp) },
                            onClick = { menuExpanded = false; onCheckUpdate() },
                        )
                        extraMenu.forEach { (label, action) ->
                            DropdownMenuItem(
                                text = { Text(label, color = colors.text, fontSize = 14.sp) },
                                onClick = { menuExpanded = false; action() },
                            )
                        }
                        if (BuildConfig.DEBUG && onLoadDemo != null) {
                            DropdownMenuItem(
                                text = { Text("加载演示课表", color = colors.accent, fontSize = 14.sp) },
                                onClick = { menuExpanded = false; onLoadDemo() },
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(28.dp))

            // 居中悬浮玻璃登录卡
            val cardShape = RoundedCornerShape(24.dp)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 420.dp)
                    .shadow(
                        elevation = 16.dp,
                        shape = cardShape,
                        ambientColor = colors.accent.copy(alpha = if (colors.dark) 0.25f else 0.14f),
                        spotColor = colors.accent.copy(alpha = if (colors.dark) 0.25f else 0.14f),
                    )
                    .clip(cardShape)
                    .background(colors.surface)
                    .border(1.dp, colors.border, cardShape)
                    .padding(horizontal = 24.dp, vertical = 28.dp),
            ) {
                Text(
                    text = if (isRefreshing) "更新课表" else "登录查看课表",
                    fontSize = 23.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = (-0.4).sp,
                    color = colors.text,
                )
                Spacer(Modifier.height(5.dp))
                val subText = if (isRefreshing && lastSavedAt != null) {
                    val z = lastSavedAt.atZone(ZoneId.systemDefault())
                    "当前课表更新于 ${z.toLocalDate().md()} ${z.toLocalTime().hm()}，更新失败不会影响已保存的数据。"
                } else {
                    "上海理工大学统一身份认证"
                }
                Text(
                    text = subText,
                    fontSize = 13.5.sp,
                    lineHeight = 19.sp,
                    color = colors.muted,
                    style = TabNumStyle,
                )

                Spacer(Modifier.height(22.dp))

                Text("学号", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = colors.text)
                Spacer(Modifier.height(6.dp))
                OutlinedTextField(
                    value = username,
                    onValueChange = { if (it.length <= 32) { credentials.editUsername(it); localError = null } },
                    enabled = !loading,
                    singleLine = true,
                    placeholder = { Text("输入学号", color = colors.muted.copy(alpha = 0.65f)) },
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Number,
                        imeAction = ImeAction.Next,
                    ),
                    keyboardActions = KeyboardActions(
                        onNext = { focusManager.moveFocus(FocusDirection.Down) },
                    ),
                    shape = RoundedCornerShape(12.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = colors.accent,
                        unfocusedBorderColor = colors.border,
                        focusedContainerColor = colors.surfaceElevated,
                        unfocusedContainerColor = colors.surfaceElevated,
                        focusedTextColor = colors.text,
                        unfocusedTextColor = colors.text,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                )

                Spacer(Modifier.height(14.dp))

                Text("密码", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = colors.text)
                Spacer(Modifier.height(6.dp))
                OutlinedTextField(
                    value = password,
                    onValueChange = { if (it.length <= 128) { credentials.editPassword(it); localError = null } },
                    enabled = !loading,
                    singleLine = true,
                    placeholder = { Text("统一身份认证密码", color = colors.muted.copy(alpha = 0.65f)) },
                    visualTransformation = if (passwordVisible) VisualTransformation.None else PasswordVisualTransformation(),
                    trailingIcon = {
                        TextButton(onClick = { passwordVisible = !passwordVisible }) {
                            Text(
                                text = if (passwordVisible) "隐藏" else "显示",
                                fontSize = 12.sp,
                                color = colors.muted,
                            )
                        }
                    },
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Password,
                        imeAction = ImeAction.Done,
                    ),
                    keyboardActions = KeyboardActions(onDone = { trySubmit() }),
                    shape = RoundedCornerShape(12.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = colors.accent,
                        unfocusedBorderColor = colors.border,
                        focusedContainerColor = colors.surfaceElevated,
                        unfocusedContainerColor = colors.surfaceElevated,
                        focusedTextColor = colors.text,
                        unfocusedTextColor = colors.text,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                )

                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(
                        checked = credentials.rememberPassword,
                        enabled = !loading,
                        onCheckedChange = { enabled -> credentials.setRemembered(enabled, onForgetPassword) },
                    )
                    Text("在此设备记住密码", fontSize = 13.sp, color = colors.text)
                }

                if (!shownError.isNullOrBlank()) {
                    Spacer(Modifier.height(12.dp))
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(colors.mustSoft)
                            .border(1.dp, colors.mustBorder, RoundedCornerShape(10.dp))
                            .padding(horizontal = 12.dp, vertical = 9.dp),
                    ) {
                        Text(
                            text = shownError,
                            fontSize = 12.5.sp,
                            lineHeight = 18.sp,
                            color = colors.mustInk,
                        )
                    }
                }

                Spacer(Modifier.height(20.dp))

                Button(
                    onClick = ::trySubmit,
                    enabled = !loading,
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = colors.dockActiveBg,
                        contentColor = colors.dockActiveInk,
                        disabledContainerColor = colors.dockActiveBg.copy(alpha = 0.55f),
                        disabledContentColor = colors.dockActiveInk.copy(alpha = 0.8f),
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp),
                ) {
                    if (loading) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = colors.dockActiveInk,
                        )
                        Spacer(Modifier.width(10.dp))
                        Text("正在登录学校系统…", fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                    } else {
                        Text(
                            text = if (isRefreshing) "登录并更新" else "登录并读取课表",
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }

                if (onCancelRefresh != null) {
                    Spacer(Modifier.height(6.dp))
                    TextButton(
                        onClick = onCancelRefresh,
                        enabled = !loading,
                        modifier = Modifier.align(Alignment.CenterHorizontally),
                    ) {
                        Text("返回课表", color = colors.muted, fontSize = 13.5.sp)
                    }
                }

                Spacer(Modifier.height(16.dp))
                HorizontalDivider(color = colors.divider)
                Spacer(Modifier.height(14.dp))

                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconShieldCheck(color = colors.muted, size = 15.dp)
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = "仅勾选后在本机加密保存，供更新课表、查成绩和空教室时填入。取消勾选或退出登录即删除。",
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.Medium,
                        color = colors.text,
                    )
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "和学校官网同一个账号。若近期输错过密码触发验证码，请先去官网登录一次。",
                    fontSize = 11.5.sp,
                    lineHeight = 17.sp,
                    color = colors.muted,
                )
            }

            if (belowCard != null) {
                Spacer(Modifier.height(16.dp))
                belowCard()
            }

            Spacer(Modifier.height(32.dp))
        }
        }
    }
}
