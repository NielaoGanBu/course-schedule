package top.nyqking.kb.school

import org.json.JSONObject
import java.net.URI

/**
 * 多校测试版支持的学校。只有上理走原来的服务器通道（账号密码发到 kb.nyqking.top 代为登录）；
 * 其他学校都在 App 内打开学校官方登录页，同学自己登录，App 在同一个会话里读课表，密码不经过任何第三方服务器。
 *
 * 这里只放纯数据，不依赖 Android，方便在 JVM 单元测试里检查。
 */
enum class EduSystem(val label: String) {
    /** 上理现有通道：服务器代登录 */
    USST_SERVER("上理服务器通道"),
    LOCAL("CSV / HTML / JSON"),
    URP("新 URP 教务"),
    /** 新正方教务 jwglxt（上理、上大等） */
    ZHENGFANG("正方教务"),
    /** 树维 EAMS（上师大、海事等） */
    EAMS("树维教务"),
    /** 强智 jsxsd（华理等） */
    QIANGZHI("强智教务"),
    /** 西浦 e-Bridge 里的 TimetablePlus（按钟点排课，接口给 JSON） */
    TIMETABLEPLUS("e-Bridge 课表"),
}

enum class SupportLevel(val badge: String) {
    STABLE("稳定"),
    BETA("测试中"),
    EXPERIMENTAL("实验性"),
}

data class School(
    val id: String,
    val name: String,
    val shortName: String,
    val system: EduSystem,
    val level: SupportLevel,
    /** WebView 里先打开的页面（一般是教务系统入口，没登录时学校会自己跳到统一认证） */
    val entryUrl: String = "",
    /** 教务系统根地址：正方是到 /jwglxt 为止，树维是到 /eams 或 /shmtu 为止，强智是站点根 */
    val base: String = "",
    /** 学期代码（教务里的 xqm 或学期序号）→ 第几学期（1 秋、2 春、3 夏） */
    val termCodes: Map<String, Int> = mapOf("3" to 1, "12" to 2, "16" to 3),
    /** 给测试同学看的一两句说明（为什么是实验性、要注意什么） */
    val note: String = "",
    /** 自定义学校：教务地址由同学自己填 */
    val custom: Boolean = false,
    val variant: String? = null,
    val allowedHosts: Set<String> = emptySet(),
    val platforms: Set<String> = emptySet(),
    val webHow: String = "",
) {
    val usesWebLogin: Boolean get() = system != EduSystem.USST_SERVER && system != EduSystem.LOCAL
    val host: String get() = hostOf(base.ifEmpty { entryUrl })
}

object Schools {
    const val USST = "usst"

    @Volatile private var loaded: List<School>? = null

    // 运行时从多校 APK 的 assets 加载。JVM 测试通过 test.resources 读取仓库里的同一个文件。
    fun initialize(json: String) {
        loaded = parseCatalog(json).filter { "android" in it.platforms }
    }

    val all: List<School> get() = loaded ?: run {
        val stream = checkNotNull(Schools::class.java.getResourceAsStream("/schools.json"))
        initialize(stream.bufferedReader().use { it.readText() })
        checkNotNull(loaded)
    }

    internal fun parseCatalog(json: String): List<School> {
        val root = JSONObject(json)
        require(root.get("schemaVersion") == 1)
        val rows = root.getJSONArray("schools")
        val ids = mutableSetOf<String>()
        val schools = List(rows.length()) { index ->
            val row = rows.getJSONObject(index)
            fun text(key: String) = (row.get(key) as String).also { require(it.isNotBlank()) }
            fun strings(key: String): Set<String> {
                val values = row.getJSONArray(key)
                return List(values.length()) { values.get(it) as String }.toSet().also { require(it.size == values.length()) }
            }
            val id = text("id")
            require(id.matches(Regex("[a-z][a-z0-9-]*")) && ids.add(id)) { "学校 ID 无效或重复" }
            val system = EduSystem.entries.first { it.name.lowercase() == text("system") }
            val level = SupportLevel.entries.first { it.name.lowercase() == text("level") }
            val platforms = strings("platforms")
            require(platforms.isNotEmpty() && platforms.all { it in setOf("android", "web") })
            val hosts = if (row.has("allowedHosts")) strings("allowedHosts") else emptySet()
            require(hosts.all { it.matches(Regex("[a-z0-9.-]+")) && URI("https://$it").host == it })
            val codes = row.getJSONObject("termCodes")
            val terms = codes.keys().asSequence().associateWith { key ->
                require(key.matches(Regex("[A-Za-z0-9_-]{1,24}")))
                (codes.get(key) as Int).also { require(it in 1..3) }
            }
            require(terms.isNotEmpty())
            val school = School(
                id, text("name"), text("shortName"), system, level,
                row.get("entryUrl") as String, row.get("base") as String, terms, text("note"), row.get("custom") as Boolean,
                if (row.has("variant")) text("variant") else null, hosts, platforms, row.get("webHow") as String,
            )
            require("web" !in platforms || school.webHow.isNotBlank())
            require((id == USST) == (system == EduSystem.USST_SERVER))
            require((id == "local") == (system == EduSystem.LOCAL))
            if (school.usesWebLogin && !school.custom) {
                for (url in listOf(school.entryUrl, school.base)) {
                    val uri = URI(url)
                    require(uri.scheme == "https" && !uri.host.isNullOrBlank() && uri.userInfo == null && uri.fragment == null)
                    require(hosts.isEmpty() || uri.host in hosts)
                }
            } else require(school.entryUrl.isEmpty() && school.base.isEmpty())
            school
        }
        require(schools.any { it.id == USST && it.platforms == setOf("android") })
        return schools
    }

    fun byId(id: String?): School? = all.firstOrNull { it.id == id }

    /**
     * 自定义学校：根据同学填的地址推出教务根地址。
     * 正方截到 /jwglxt，树维截到 home.action / xxx.action 前一级，强智用站点根。
     */
    fun custom(template: School, address: String): School? {
        val url = normalizeUrl(address) ?: return null
        val origin = originOf(url) ?: return null
        val path = url.removePrefix(origin).substringBefore('?').substringBefore('#')
        val base = when (template.system) {
            EduSystem.ZHENGFANG -> path.indexOf("/jwglxt").takeIf { it >= 0 }
                ?.let { origin + path.substring(0, it + "/jwglxt".length) } ?: "$origin/jwglxt"
            EduSystem.EAMS -> {
                val dir = if (path.substringAfterLast('/').contains('.')) path.substringBeforeLast('/') else path.trimEnd('/')
                origin + dir
            }
            EduSystem.URP -> {
                val uri = runCatching { URI(url) }.getOrNull() ?: return null
                if (!uri.scheme.equals("https", true) || uri.host.isNullOrBlank() || uri.userInfo != null) return null
                // 支持部署在上下文目录中的 URP，登录页与学生页面路径均不带进接口地址。
                val prefix = path.substringBefore("/student/").substringBefore("/login").substringBefore("/index")
                origin + prefix.trimEnd('/').let { if (it.substringAfterLast('/').contains('.')) it.substringBeforeLast('/') else it }
            }
            EduSystem.QIANGZHI -> path.indexOf("/jsxsd").takeIf { it >= 0 }?.let { origin + path.substring(0, it) } ?: origin
            else -> origin
        }
        return template.copy(entryUrl = url, base = base)
    }

    fun normalizeUrl(input: String): String? {
        var s = input.trim()
        if (s.isEmpty() || s.any { it.isWhitespace() }) return null
        if (!s.startsWith("http://", true) && !s.startsWith("https://", true)) s = "https://$s"
        return s.takeIf { originOf(it) != null }
    }
}

fun originOf(url: String): String? =
    Regex("^(https?://[A-Za-z0-9.-]+(?::\\d+)?)", RegexOption.IGNORE_CASE).find(url)?.groupValues?.get(1)

fun hostOf(url: String): String =
    Regex("^https?://([A-Za-z0-9.-]+)", RegexOption.IGNORE_CASE).find(url)?.groupValues?.get(1)?.lowercase().orEmpty()
