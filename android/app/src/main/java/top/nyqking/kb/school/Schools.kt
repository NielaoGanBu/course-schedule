package top.nyqking.kb.school

/**
 * 多校测试版支持的学校。只有上理走原来的服务器通道（账号密码发到 kb.nyqking.top 代为登录）；
 * 其他学校都在 App 内打开学校官方登录页，同学自己登录，App 在同一个会话里读课表，密码不经过任何第三方服务器。
 *
 * 这里只放纯数据，不依赖 Android，方便在 JVM 单元测试里检查。
 */
enum class EduSystem(val label: String) {
    /** 上理现有通道：服务器代登录 */
    USST_SERVER("上理服务器通道"),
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
) {
    val usesWebLogin: Boolean get() = system != EduSystem.USST_SERVER
    val host: String get() = hostOf(base.ifEmpty { entryUrl })
}

object Schools {
    const val USST = "usst"

    val all: List<School> = listOf(
        School(
            id = USST,
            name = "上海理工大学",
            shortName = "上理",
            system = EduSystem.USST_SERVER,
            level = SupportLevel.STABLE,
            note = "和上理课表正式版同一条通道：输入学号和统一认证密码即可。",
        ),
        School(
            id = "shu",
            name = "上海大学",
            shortName = "上大",
            system = EduSystem.ZHENGFANG,
            level = SupportLevel.BETA,
            entryUrl = "https://jwxt.shu.edu.cn/",
            base = "https://jwxt.shu.edu.cn/jwglxt",
            // 上大的学期代码和多数正方学校不同：秋 3、春 16、夏 32
            termCodes = mapOf("3" to 1, "16" to 2, "32" to 3),
            note = "新正方教务，接口和上理基本一样。校外可能需要先连学校 VPN。",
        ),
        School(
            id = "zjgsu",
            name = "浙江工商大学",
            shortName = "浙商大",
            system = EduSystem.ZHENGFANG,
            level = SupportLevel.EXPERIMENTAL,
            entryUrl = "https://jwxt.zjgsu.edu.cn/jwglxt/xtgl/login_slogin.html?language=zh_CN",
            base = "https://jwxt.zjgsu.edu.cn/jwglxt",
            note = "在学校教务页面填写学号、密码和图形验证码，登录后点「读取课表」。导入前请核对教学周和校区作息。",
        ),
        School(
            id = "shnu",
            name = "上海师范大学",
            shortName = "上师大",
            system = EduSystem.EAMS,
            level = SupportLevel.BETA,
            entryUrl = "https://course.shnu.edu.cn/eams/home.action",
            base = "https://course.shnu.edu.cn/eams",
            note = "树维教务 + 学校统一认证。登录后如果读不到，请手动打开「我的课表」再点「读取当前页面」。",
        ),
        School(
            id = "shmtu",
            name = "上海海事大学",
            shortName = "海事",
            system = EduSystem.EAMS,
            level = SupportLevel.EXPERIMENTAL,
            entryUrl = "https://jwxt.shmtu.edu.cn/shmtu/home.action",
            base = "https://jwxt.shmtu.edu.cn/shmtu",
            note = "实验性：统一认证每次都有图形验证码，部分账号还要二次验证，请在页面里按学校提示完成。",
        ),
        School(
            id = "ecust",
            name = "华东理工大学",
            shortName = "华理",
            system = EduSystem.QIANGZHI,
            level = SupportLevel.EXPERIMENTAL,
            entryUrl = "https://inquiry.ecust.edu.cn/jsxsd/",
            base = "https://inquiry.ecust.edu.cn",
            termCodes = mapOf("1" to 1, "2" to 2, "3" to 3),
            note = "实验性：强智教务，校外一般要先连学校 VPN，否则页面打不开。课表格子和节次的对应关系还没实测。",
        ),
        School(
            id = "xjtlu",
            name = "西交利物浦大学",
            shortName = "西浦",
            system = EduSystem.TIMETABLEPLUS,
            level = SupportLevel.EXPERIMENTAL,
            entryUrl = "https://ebridge.xjtlu.edu.cn/",
            base = "https://ebridge.xjtlu.edu.cn",
            note = "实验性：用 e-Bridge 账号登录（有的账号还要输动态口令），再打开「My Personal Class Timetable」，看到课表后点「读取课表」。" +
                "西浦按钟点上课，App 里一小时算一节；周次换成了自然周，国庆之后比西浦的教学周大 1。",
        ),
        School(
            id = "usst-web",
            name = "上海理工大学（网页登录）",
            shortName = "上理网页",
            system = EduSystem.ZHENGFANG,
            level = SupportLevel.BETA,
            entryUrl = "https://jwgl.usst.edu.cn/sso/jziotlogin",
            base = "https://jwgl.usst.edu.cn/jwglxt",
            note = "给上理同学帮忙验证新的「网页登录」通道用，和上大走同一套代码。",
        ),
        School(
            id = "custom-zf",
            name = "其他学校 · 正方教务",
            shortName = "正方",
            system = EduSystem.ZHENGFANG,
            level = SupportLevel.EXPERIMENTAL,
            custom = true,
            note = "地址里通常有 jwglxt。填教务系统首页地址，登录后点「读取课表」。",
        ),
        School(
            id = "custom-eams",
            name = "其他学校 · 树维教务",
            shortName = "树维",
            system = EduSystem.EAMS,
            level = SupportLevel.EXPERIMENTAL,
            custom = true,
            note = "地址里通常有 eams 或 home.action。填教务系统首页地址。",
        ),
        School(
            id = "custom-qz",
            name = "其他学校 · 强智教务",
            shortName = "强智",
            system = EduSystem.QIANGZHI,
            level = SupportLevel.EXPERIMENTAL,
            custom = true,
            termCodes = mapOf("1" to 1, "2" to 2, "3" to 3),
            note = "地址里通常有 jsxsd。填教务系统首页地址。",
        ),
    )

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
