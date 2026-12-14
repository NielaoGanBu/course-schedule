package top.nyqking.kb.school

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DiagRedactTest {
    @Test
    fun urlsKeepOnlyPathAndSafeKeys() {
        val u = DiagRedact.url("https://sso.x.edu.cn/cas/login;jsessionid=ABCDEF?service=https%3A%2F%2Fjw&ticket=ST-1234-abc#frag")
        assertEquals("https://sso.x.edu.cn/cas/login?service=…&ticket=…", u)
        assertEquals(
            "https://jw.x.edu.cn/jwglxt/kbcx/xskbcx_cxXsgrkb.html?gnmkdm=N2151",
            DiagRedact.url("https://jw.x.edu.cn/jwglxt/kbcx/xskbcx_cxXsgrkb.html?gnmkdm=N2151"),
        )
    }

    @Test
    fun secretsAndStudentNumbersAreMasked() {
        val t = DiagRedact.text("登录 2023123456 失败 password=hunter2 JSESSIONID=XYZ ticket ST-99-abcdef")
        assertFalse(t.contains("2023123456"))
        assertTrue(t.contains("20******56"))
        assertFalse(t.contains("hunter2"))
        assertFalse(t.contains("XYZ"))
        assertFalse(t.contains("ST-99"))
        assertEquals("20****89", DiagRedact.account("20456789"))
    }

    @Test
    fun fingerprintHasNoContent() {
        val html = """<html><head><title>学生 2023123456 张三的课表</title></head>
            <form action="/cas/login?execution=e1s1"><input type="password" name="password" value="x"></form>验证码</html>"""
        val f = DiagRedact.fingerprint(html, "text/html; charset=UTF-8")
        assertEquals("HTML", f["格式"])
        assertTrue(f["标记"]!!.contains("密码框×1"))
        assertFalse(f.containsKey("表单"))
        assertFalse(f.containsKey("标题"))
        assertFalse(f.values.joinToString().contains("张三"))
        assertEquals("jw.example.edu.cn", DiagRedact.site("https://jw.example.edu.cn/private/student?token=secret#abc"))
        assertFalse(f.values.joinToString().contains("2023123456"))
        val json = DiagRedact.fingerprint("""{"kbList":[],"xsxx":{},"token":"abc"}""")
        assertEquals(setOf("kbList", "xsxx"), json["字段"]!!.split(",").toSet())
    }

    @Test
    fun eventsAreSanitisedOnCreate() {
        val e = DiagEvent.safe(DiagEvent.Level.FAIL, "请求", "去 https://a.b/c?ticket=ST-1 失败", mapOf("cookie" to "JSESSIONID=1", "地址" to "https://a.b/c?pwd=1"))
        assertEquals("…", e.details["cookie"])
        assertEquals("https://a.b/c?pwd=…", e.details["地址"])
        assertFalse(e.message.contains("ST-1"))
    }

    @Test
    fun xjtluTimetableHashIsMasked() {
        val hash = "0123456789abcdef".repeat(4)
        val u = DiagRedact.url("https://timetableplus.xjtlu.edu.cn/ptapi/api/enrollment/hash/$hash/activity?start=1&end=20")
        assertFalse(u.contains(hash))
        assertFalse(u.contains("0123456789abcdef"))
        assertFalse(DiagRedact.url("https://timetableplus.xjtlu.edu.cn/pt/#/$hash").contains("0123"))
        val t = DiagRedact.text("iframe src=timetableplus.xjtlu.edu.cn/pt/#/$hash 加载完成 x$hash")
        assertFalse(t.contains("0123456789abcdef"))
    }
}
