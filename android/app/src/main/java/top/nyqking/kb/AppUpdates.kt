package top.nyqking.kb

import android.app.AlertDialog
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.core.content.FileProvider
import androidx.core.content.pm.PackageInfoCompat
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.withResumed
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest

private const val MAX_RELEASE_JSON = 4096
private const val MAX_RELEASE_LIST = 2 * 1024 * 1024
private const val CHECKED = "update_checked"
private const val WAITING_FOR_PERMISSION = "update_install_permission"
private const val APK_MIME = "application/vnd.android.package-archive"

class AppUpdates(private val activity: ComponentActivity, state: Bundle?) {
    private val directory = File(activity.cacheDir, "updates")
    private val apk = File(directory, "release.apk")
    private var checkedOnLaunch = state?.getBoolean(CHECKED) ?: false
    private var waitingForPermission = state?.getBoolean(WAITING_FOR_PERMISSION) ?: false
    private var showCheckResult = false
    private var work: Job? = null
    private var dialog: AlertDialog? = null

    private val permission = activity.registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        if (!waitingForPermission) return@registerForActivityResult
        waitingForPermission = false
        if (activity.packageManager.canRequestPackageInstalls()) launchInstaller()
        else permissionDenied()
    }

    fun saveState(state: Bundle) {
        state.putBoolean(CHECKED, checkedOnLaunch)
        state.putBoolean(WAITING_FOR_PERMISSION, waitingForPermission)
    }

    fun checkOnLaunch() {
        if (checkedOnLaunch) return
        checkedOnLaunch = true
        check(manual = false)
    }

    fun check(manual: Boolean) {
        if (!BuildConfig.UPDATES_ENABLED || (BuildConfig.MULTI_SCHOOL && BuildConfig.DEBUG)) {
            if (manual) message(R.string.update_check_failed)
            return
        }
        if (manual) showCheckResult = true
        if (work?.isActive == true || dialog?.isShowing == true || waitingForPermission) return

        work = activity.lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) { runCatching { readRelease(manual) } }
            activity.lifecycle.withResumed {
                val release = result.getOrNull()
                when {
                    release == null -> if (showCheckResult) message(R.string.update_check_failed)
                    release.isNewerThan(BuildConfig.VERSION_CODE) -> offer(release)
                    showCheckResult -> message(R.string.update_current)
                }
                showCheckResult = false
            }
        }
    }

    private fun offer(release: Release) {
        dialog = AlertDialog.Builder(activity)
            .setTitle(activity.getString(R.string.update_found, release.versionName))
            .setMessage(activity.getString(R.string.update_version, BuildConfig.VERSION_NAME))
            .setNegativeButton(R.string.update_later, null)
            .setPositiveButton(R.string.update_download) { _, _ -> download(release) }
            .show()
    }

    private fun download(release: Release) {
        val progress = AlertDialog.Builder(activity)
            .setMessage(R.string.update_downloading)
            .setCancelable(false)
            .show()
        dialog = progress
        work = activity.lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) { runCatching { downloadApk(release) } }
            activity.lifecycle.withResumed {
                progress.dismiss()
                if (result.isSuccess) requestInstall()
                else message(R.string.update_download_failed)
            }
        }
    }

    private fun requestInstall() {
        if (activity.packageManager.canRequestPackageInstalls()) {
            launchInstaller()
            return
        }
        dialog = AlertDialog.Builder(activity)
            .setTitle(R.string.update_permission_title)
            .setMessage(activity.getString(R.string.update_permission_body, activity.getString(R.string.app_name)))
            .setNegativeButton(R.string.update_later, null)
            .setPositiveButton(R.string.update_permission_settings) { _, _ ->
                waitingForPermission = true
                val intent = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${activity.packageName}"))
                if (runCatching { permission.launch(intent) }.isFailure) {
                    waitingForPermission = false
                    message(R.string.update_install_failed)
                }
            }
            .show()
    }

    private fun launchInstaller() {
        val result = runCatching {
            check(apk.isFile)
            val uri = FileProvider.getUriForFile(activity, "${activity.packageName}.updates", apk)
            activity.startActivity(Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, APK_MIME)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            })
        }
        if (result.isFailure) message(R.string.update_install_failed)
    }

    private fun message(@StringRes text: Int) = Toast.makeText(activity, text, Toast.LENGTH_LONG).show()

    private fun permissionDenied() {
        val text = activity.getString(R.string.update_permission_denied, activity.getString(R.string.app_name))
        Toast.makeText(activity, text, Toast.LENGTH_LONG).show()
    }

    fun close() {
        work?.cancel()
        dialog?.dismiss()
    }

    private val feed = UpdateFeed(BuildConfig.SITE_ORIGIN, !BuildConfig.DEBUG, BuildConfig.MULTI_SCHOOL)

    private fun readRelease(manual: Boolean): Release = feed.readRelease(BuildConfig.VERSION_CODE, manual) { url ->
        val limit = if (url == GITHUB_RELEASE_LIST) MAX_RELEASE_LIST else MAX_RELEASE_JSON
        fetch(url, manifest = true) { connection -> readJson(connection, limit) }
    }

    private fun readJson(connection: HttpURLConnection, limit: Int): String =
        connection.inputStream.buffered().use { stream ->
            val buffer = ByteArray(limit)
            var length = 0
            while (length < buffer.size) {
                val count = stream.read(buffer, length, buffer.size - length)
                if (count == -1) break
                length += count
            }
            check(length < buffer.size)
            String(buffer, 0, length, Charsets.UTF_8)
        }

    private fun downloadApk(release: Release) {
        feed.download(release) { url -> downloadVerified(url, release) }
    }

    private fun downloadVerified(url: String, release: Release) {
        directory.mkdirs()
        val temp = File.createTempFile("update-", ".apk", directory)
        try {
            val hash = MessageDigest.getInstance("SHA-256")
            var size = 0L
            fetch(url) { connection ->
                connection.inputStream.buffered().use { input ->
                    temp.outputStream().buffered().use { output ->
                        val buffer = ByteArray(16 * 1024)
                        while (true) {
                            val count = input.read(buffer)
                            if (count == -1) break
                            size += count
                            check(size <= release.size)
                            hash.update(buffer, 0, count)
                            output.write(buffer, 0, count)
                        }
                    }
                }
            }
            check(size == release.size && hash.digest().joinToString("") { "%02x".format(it) } == release.sha256)
            val info = checkNotNull(activity.packageManager.getPackageArchiveInfo(temp.path, 0))
            check(info.packageName == activity.packageName && info.versionName == release.versionName)
            check(PackageInfoCompat.getLongVersionCode(info) == release.versionCode.toLong())
            // Android 的安装程序还会校验 APK 签名与当前版本是否一致。
            Files.move(temp.toPath(), apk.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } finally {
            temp.delete()
        }
    }

    private fun <T> fetch(address: String, manifest: Boolean = false, read: (HttpURLConnection) -> T): T {
        var url = URL(address)
        repeat(5) {
            val connection = (url.openConnection() as HttpURLConnection).apply {
                connectTimeout = if (manifest) 4_000 else 10_000
                readTimeout = if (manifest) 5_000 else 15_000
                useCaches = false
                instanceFollowRedirects = false
                setRequestProperty("Cache-Control", "no-cache")
                if (address == GITHUB_RELEASE_LIST) setRequestProperty("Accept", "application/vnd.github+json")
            }
            try {
                when (connection.responseCode) {
                    200 -> return read(connection)
                    301, 302, 303, 307, 308 -> url = feed.redirect(url, checkNotNull(connection.getHeaderField("Location")))
                    else -> error("更新源请求失败")
                }
            } finally {
                connection.disconnect()
            }
        }
        error("更新源跳转次数过多")
    }
}
