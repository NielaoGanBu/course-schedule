package top.nyqking.kb

import org.json.JSONArray
import org.json.JSONObject
import java.net.URL
import java.time.Instant

internal const val GITHUB_RELEASE_LIST = "https://api.github.com/repos/NielaoGanBu/course-schedule/releases?per_page=20"
private const val NUMBERED_VERSION = "[0-9]+(?:\\.[0-9]+){1,3}"
private val betaVersion = Regex("$NUMBERED_VERSION-multi-beta\\.[0-9]+")
private const val BETA_TAG = "multi-beta-"
private fun betaApk(version: String) = "course-schedule-multi-beta-$version.apk"

internal data class Release(
    val versionCode: Int, val versionName: String, val size: Long, val sha256: String,
    val multiSchool: Boolean = false
) {
    init {
        require(versionCode > 0 && versionName.matches(if (multiSchool) betaVersion else Regex(NUMBERED_VERSION)))
        require(size in 1..100L * 1024 * 1024 && sha256.matches(Regex("[0-9a-f]{64}")))
    }

    fun isNewerThan(installed: Int) = versionCode > installed
}

internal class UpdateFeed(
    private val site: String, private val githubEnabled: Boolean, private val multiSchool: Boolean = false
) {
    private val github = "https://github.com/NielaoGanBu/course-schedule/releases"

    fun readRelease(installed: Int, manual: Boolean, readJson: (String) -> String): Release {
        if (!multiSchool) return latest(installed, manual) { url ->
            val json = JSONObject(readJson(url))
            Release(json.getInt("versionCode"), json.getString("versionName"), json.getLong("size"), json.getString("sha256"))
        }
        check(githubEnabled)
        val version = latestBetaVersion(JSONArray(readJson(GITHUB_RELEASE_LIST)))
        // 只用校验过的版本拼接固定仓库的地址，不跟随列表提供的任意下载链接。
        val json = JSONObject(readJson("$github/download/$BETA_TAG$version/latest.json"))
        require(json.get("versionName") == version)
        return Release(
            json.get("versionCode") as Int, version, (json.get("size") as Int).toLong(),
            json.get("sha256") as String, multiSchool = true
        )
    }

    private fun latestBetaVersion(list: JSONArray): String {
        var newest = Instant.MIN
        var version: String? = null
        for (i in 0 until list.length()) {
            val item = list.optJSONObject(i) ?: continue
            if (item.opt("draft") != false || item.opt("prerelease") != true) continue
            val tag = item.optString("tag_name")
            if (!tag.startsWith(BETA_TAG)) continue
            val candidate = tag.removePrefix(BETA_TAG)
            if (!betaVersion.matches(candidate)) continue
            val assets = item.optJSONArray("assets") ?: continue
            val names = (0 until assets.length()).map { assets.optJSONObject(it)?.optString("name") }
            if ("latest.json" !in names || betaApk(candidate) !in names) continue
            val published = runCatching { Instant.parse(item.getString("published_at")) }.getOrNull() ?: continue
            if (published > newest) {
                newest = published
                version = candidate
            }
        }
        return checkNotNull(version) { "没有可用的多校测试版" }
    }

    fun latest(installed: Int, manual: Boolean = false, read: (String) -> Release): Release {
        check(!multiSchool)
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
        require(release.multiSchool == multiSchool)
        if (multiSchool) {
            check(githubEnabled)
            val version = release.versionName
            return attempt("$github/download/$BETA_TAG$version/" + betaApk(version))
        }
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
        if (multiSchool && target.host == "github.com") require(target.path == from.path)
        return target
    }
}
