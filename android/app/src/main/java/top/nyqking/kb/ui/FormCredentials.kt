package top.nyqking.kb.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import top.nyqking.kb.LoginCredentials

internal class FormCredentials(initialUsername: String, restoredUsername: String = initialUsername) {
    private val account = initialUsername.trim()
    var username by mutableStateOf(restoredUsername)
        private set
    var password by mutableStateOf("")
        private set

    // 切换学号会清空输入框，但不会删除当前课表账号的存档。
    private var hasSavedPassword by mutableStateOf(false)
    private var optedIn by mutableStateOf(false)
    private var allowAutofill = true
    private var forgotten = false
    val rememberPassword: Boolean
        get() = optedIn || (hasSavedPassword && username.trim() == account)

    fun fill(saved: LoginCredentials.Entry?) {
        if (forgotten || saved == null || saved.username != account) return
        hasSavedPassword = true
        if (allowAutofill && username.trim() == account) password = saved.password
    }

    fun setRemembered(enabled: Boolean, onForget: () -> Unit) {
        allowAutofill = false
        optedIn = enabled
        if (!enabled && username.trim() == account) {
            forgotten = true // 已经发出的异步读取也不能恢复被清除的存档。
            hasSavedPassword = false
            onForget()
        }
    }

    fun editUsername(value: String) {
        if (username.trim() != value.trim()) {
            allowAutofill = false
            password = ""
            optedIn = false
        }
        username = value
    }

    fun editPassword(value: String) {
        allowAutofill = false
        password = value
    }

    companion object {
        // 可恢复状态只包含学号。密码和勾选状态重新从本机存档判断。
        fun saver(initialUsername: String) = Saver<FormCredentials, String>(
            save = { it.username },
            restore = { FormCredentials(initialUsername, it) },
        )
    }
}

@Composable
internal fun rememberFormCredentials(
    initialUsername: String,
    active: Boolean = true,
): FormCredentials {
    val app = LocalContext.current.applicationContext
    val credentials = rememberSaveable(initialUsername, active, saver = FormCredentials.saver(initialUsername)) {
        FormCredentials(initialUsername)
    }
    LaunchedEffect(credentials) {
        if (active && initialUsername.isNotBlank()) {
            credentials.fill(withContext(Dispatchers.IO) { LoginCredentials.read(app) })
        }
    }
    return credentials
}
