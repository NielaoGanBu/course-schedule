package top.nyqking.kb

import java.net.URL

internal data class Release(val versionCode: Int, val versionName: String, val size: Long, val sha256: String) {
    init {
        require(versionCode > 0 && versionName.matches(Regex("[0-9]+(?:\\.[0-9]+){1,3}")))
        require(size in 1..100L * 1024 * 1024 && sha256.matches(Regex("[0-9a-f]{64}")))
    }
}

internal class UpdateFeed(private val site: String, private val githubEnabled: Boolean) {
    private val github = "https://github.com/NielaoGanBu/course-schedule/releases"

    fun latest(installed: Int, manual: Boolean = false, read: (String) -> Release): Release {
        val primary = runCatching { read("$site/download/latest.json") }
        val current = primary.getOrNull()
        if (!githubEnabled) return primary.getOrThrow()
        if (current != null && !manual && current.versionCode >= installed) return current
        // 同步有延迟时，网站可能仍显示已安装的版本。
        val backup = runCatching { read("$github/latest/download/latest.json") }
        if (current == null) return backup.getOrThrow()
        return backup.getOrNull()?.takeIf { it.versionCode > current.versionCode } ?: current
    }

    fun download(release: Release, attempt: (String) -> Unit) {
        val name = "usst-kb-${release.versionName}.apk"
        try {
            attempt("$site/download/$name")
        } catch (failure: Exception) {
            if (!githubEnabled) throw failure
            // 使用固定版本，下载期间即使有新发布也不切换清单或哈希。
            attempt("$github/download/v${release.versionName}/$name")
        }
    }

    fun redirect(from: URL, location: String): URL {
        val target = URL(from, location)
        require(githubEnabled && from.host == "github.com" && target.protocol == "https")
        require(target.userInfo == null && target.port in listOf(-1, 443))
        require(target.host in setOf("github.com", "release-assets.githubusercontent.com", "objects.githubusercontent.com"))
        return target
    }
}
