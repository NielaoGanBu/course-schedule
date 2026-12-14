package top.nyqking.kb.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import top.nyqking.kb.LoginCredentials

internal class FormCredentials(initialUsername: String) {
    var username by mutableStateOf(initialUsername)
        private set
    var password by mutableStateOf("")
        private set
    var rememberPassword by mutableStateOf(false)
        private set
    private var edited = false

    fun fill(saved: LoginCredentials.Entry?) {
        if (!edited && saved != null && username.trim() == saved.username) {
            password = saved.password
            rememberPassword = true
        }
    }

    fun setRemembered(enabled: Boolean) {
        edited = true
        rememberPassword = enabled
    }

    fun editUsername(value: String) {
        edited = true
        if (username.trim() != value.trim()) {
            password = ""
            rememberPassword = false
        }
        username = value
    }

    fun editPassword(value: String) {
        edited = true
        password = value
    }
}

@Composable
internal fun rememberFormCredentials(
    initialUsername: String,
    active: Boolean = true,
): FormCredentials {
    val app = LocalContext.current.applicationContext
    val credentials = remember(initialUsername, active) { FormCredentials(initialUsername) }
    LaunchedEffect(credentials) {
        if (active && initialUsername.isNotBlank()) {
            credentials.fill(withContext(Dispatchers.IO) { LoginCredentials.read(app) })
        }
    }
    return credentials
}
