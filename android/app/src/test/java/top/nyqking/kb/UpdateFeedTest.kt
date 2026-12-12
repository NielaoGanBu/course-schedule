package top.nyqking.kb

import org.junit.Assert.*
import org.junit.Test
import java.net.URL

class UpdateFeedTest {
    private val site = "https://example.org"
    private val feed = UpdateFeed(site, true)
    private val old = Release(13, "2.2", 100, "a".repeat(64))
    private val new = Release(14, "2.2.1", 101, "b".repeat(64))

    @Test fun preferWebsiteAndHandleLagOrOutage() {
        assertEquals(old, feed.latest(13) { assertTrue(it.startsWith(site)); old })
        assertEquals(new, feed.latest(13) { assertTrue(it.startsWith(site)); new })
        assertEquals(new, feed.latest(13, manual = true) { if (it.startsWith(site)) old else new })
        assertEquals(new, feed.latest(13) { if (it.startsWith(site)) error("offline") else new })
        assertEquals(old, feed.latest(13, manual = true) { if (it.startsWith(site)) old else error("offline") })
        assertTrue(runCatching { feed.latest(13) { error("offline") } }.isFailure)
        assertEquals(old, UpdateFeed(site, false).latest(13) { assertTrue(it.startsWith(site)); old })
    }

    @Test fun failedVerificationRetriesOnlyTheSelectedVersion() {
        val urls = mutableListOf<String>()
        feed.download(new) {
            urls.add(it)
            if (it.startsWith(site)) error("hash mismatch")
        }
        assertEquals(listOf("$site/download/usst-kb-2.2.1.apk",
            "https://github.com/NielaoGanBu/course-schedule/releases/download/v2.2.1/usst-kb-2.2.1.apk"), urls)
        assertTrue(runCatching { feed.download(new) { error("corrupt") } }.isFailure)
    }

    @Test fun restrictReleaseRedirects() {
        val source = URL("https://github.com/NielaoGanBu/course-schedule/releases/latest/download/latest.json")
        assertEquals("github.com", feed.redirect(source, "/releases/download/v2.2/latest.json").host)
        assertEquals("release-assets.githubusercontent.com", feed.redirect(source, "https://release-assets.githubusercontent.com/file").host)
        for (bad in listOf("http://github.com/file", "https://example.org/file", "https://github.com:88/file")) {
            assertTrue(runCatching { feed.redirect(source, bad) }.isFailure)
        }
    }
}
