package top.nyqking.kb

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.net.URL

class MultiSchoolUpdateFeedTest {
    private val site = "https://example.org"
    private val beta = UpdateFeed(site, githubEnabled = true, multiSchool = true)
    private val stable = UpdateFeed(site, githubEnabled = true)
    private val version = "2.7.2-multi-beta.1"
    private val digest = "a".repeat(64)
    private val api = "https://api.github.com/repos/NielaoGanBu/course-schedule/releases?per_page=20"
    private val base = "https://github.com/NielaoGanBu/course-schedule/releases/download/multi-beta-$version"
    private val apk = "course-schedule-multi-beta-$version.apk"

    private fun entry(name: String = version, date: String = "2026-12-15") = JSONObject()
        .put("tag_name", "multi-beta-$name")
        .put("draft", false)
        .put("prerelease", true)
        .put("published_at", date + "T12:00:00Z")
        .put("assets", JSONArray()
            .put(JSONObject().put("name", "latest.json").put("browser_download_url", "https://example.org/wrong"))
            .put(JSONObject().put("name", "course-schedule-multi-beta-$name.apk")))

    private fun manifest() = JSONObject().put("versionName", version).put("versionCode", 7)
        .put("size", 123).put("sha256", digest)

    @Test fun onlyLatestPublicBetaWithBothMatchingAssetsIsUsed() {
        val other = "2.7.3-multi-beta.1"
        val list = JSONArray()
            .put(entry(other).put("tag_name", "v2.7.3").put("prerelease", false))
            .put(entry(other).put("tag_name", "v2.7.3"))
            .put(entry(other).put("draft", true))
            .put(entry(other).put("prerelease", false))
            .put(entry(other).apply { remove("draft") })
            .put(entry(other).apply { getJSONArray("assets").remove(0) })
            .put(entry(other).apply { getJSONArray("assets").remove(1) })
            .put(entry(other).apply { getJSONArray("assets").getJSONObject(1).put("name", apk) })
            .put(entry("2.7.1-multi-beta.1", "2026-12-01"))
            .put(entry(version, "2026-12-10"))
        for (manual in listOf(false, true)) {
            val urls = mutableListOf<String>()
            val release = beta.readRelease(6, manual) {
                urls.add(it)
                if (it == api) list.toString() else manifest().toString()
            }
            assertEquals(Release(7, version, 123, digest, multiSchool = true), release)
            assertTrue(release.isNewerThan(6))
            assertFalse(release.isNewerThan(7))
            assertFalse(release.isNewerThan(8))
            beta.download(release) { urls.add(it) }
            assertEquals(listOf(api, "$base/latest.json", "$base/$apk"), urls)
        }
    }

    @Test fun rejectInvalidTagsBeforeRequestingAManifest() {
        for (name in listOf("2.7.2", "2.7.2-multi-beta", "2.7.2-multi-beta.x", "../$version",
            "$version/../v2.7.2", "$version%2f..", "$version?raw=true", "$version#fragment")) {
            val urls = mutableListOf<String>()
            assertThrows(IllegalStateException::class.java) {
                beta.readRelease(6, true) { urls.add(it); JSONArray().put(entry(name)).toString() }
            }
            assertEquals(listOf(api), urls)
            assertThrows(IllegalArgumentException::class.java) { Release(7, name, 123, digest, multiSchool = true) }
        }
    }

    @Test fun invalidManifestCannotSwitchVersionsOrChannels() {
        for ((field, value) in listOf("versionName" to "2.7.2", "versionName" to "2.7.2-multi-beta.2",
            "versionName" to "../$version", "versionCode" to 0, "versionCode" to 4294967303L,
            "size" to 0, "size" to 104857601, "sha256" to "oops")) {
            val urls = mutableListOf<String>()
            assertThrows(Exception::class.java) {
                beta.readRelease(6, false) {
                    urls.add(it)
                    if (it == api) JSONArray().put(entry()).toString() else manifest().put(field, value).toString()
                }
            }
            assertEquals(listOf(api, "$base/latest.json"), urls)
        }
        assertThrows(IllegalArgumentException::class.java) { stable.readRelease(6, true) { manifest().toString() } }
        assertThrows(IllegalArgumentException::class.java) { Release(7, version, 123, digest) }
    }

    @Test fun noCrossChannelOrDebugFallback() {
        val debug = UpdateFeed(site, githubEnabled = false, multiSchool = true)
        val release = Release(7, version, 123, digest, multiSchool = true)
        assertThrows(IllegalStateException::class.java) { debug.readRelease(6, true) { throw AssertionError(it) } }
        assertThrows(IllegalStateException::class.java) { debug.download(release) { fail(it) } }
        assertThrows(IllegalArgumentException::class.java) { stable.download(release) { fail(it) } }
        assertThrows(IllegalArgumentException::class.java) { beta.download(Release(21, "2.7.1", 123, digest)) { fail(it) } }
        val urls = mutableListOf<String>()
        assertThrows(IllegalStateException::class.java) { beta.download(release) { urls.add(it); error("offline") } }
        assertEquals(listOf("$base/$apk"), urls)
    }

    @Test fun restrictBetaRedirects() {
        val source = URL("$base/$apk")
        val asset = "https://release-assets.githubusercontent.com/archive"
        assertEquals(asset, beta.redirect(source, asset).toString())
        for (bad in listOf("http://github.com/file", "https://example.org/file", "https://github.com:88/file",
            "https://user@objects.githubusercontent.com/file", "/NielaoGanBu/course-schedule/releases/latest/download/latest.json",
            "/NielaoGanBu/course-schedule/releases/download/v2.7.2/usst-kb-2.7.2.apk")) {
            assertThrows(IllegalArgumentException::class.java) { beta.redirect(source, bad) }
        }
        assertThrows(IllegalArgumentException::class.java) { beta.redirect(URL(api), asset) }
    }
}
