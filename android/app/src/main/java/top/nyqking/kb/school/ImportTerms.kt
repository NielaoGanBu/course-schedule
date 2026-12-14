package top.nyqking.kb.school

data class TermOption(val code: String, val label: String, val selected: Boolean = false)

data class TermOverride(val yearCode: String, val termCode: String) {
    fun display(school: School): String = when (school.system) {
        EduSystem.ZHENGFANG -> TermGuess(yearCode.toInt(), ZhengfangParser.termIndex(school, termCode)).label
        EduSystem.QIANGZHI -> combinedTerm(termCode)?.label ?: "教务默认学期"
        EduSystem.EAMS -> "树维学期 ${termCode.ifEmpty { "（默认）" }}"
        else -> "教务所选学期"
    }
}

fun combinedTerm(code: String): TermGuess? {
    if (!code.matches(Regex("""20\d{2}-20\d{2}-[123]"""))) return null
    return TermGuess(code.take(4).toInt(), code.last().digitToInt())
}

data class TermOptions(val years: List<TermOption> = emptyList(), val terms: List<TermOption> = emptyList()) {
    fun selected(): TermOverride? {
        val year = years.firstOrNull { it.selected } ?: return null
        val term = terms.firstOrNull { it.selected } ?: return null
        return TermOverride(year.code, term.code)
    }

    // 首次读取前没有教务选项，使用目录里的学校代码。后续优先使用页面实际提供的选项。
    fun choices(school: School, year: Int = Terms.byDate().year): TermOptions {
        val range = (year + 1 downTo year - 6)
        val available = years.ifEmpty { range.map { TermOption(it.toString(), "$it-${it + 1} 学年") } }
        return when (school.system) {
            EduSystem.ZHENGFANG -> TermOptions(available, terms.ifEmpty {
                school.termCodes.entries.sortedBy { it.value }.map { TermOption(it.key, "第 ${it.value} 学期") }
            })
            EduSystem.QIANGZHI -> TermOptions(terms = terms.ifEmpty {
                range.flatMap { y -> (1..3).map { TermOption("$y-${y + 1}-$it", TermGuess(y, it).label) } }
            })
            else -> this
        }
    }

    fun recommend(school: School, current: TermOverride): TermOverride? {
        if (school.system != EduSystem.ZHENGFANG) {
            val sorted = if (school.system == EduSystem.QIANGZHI) terms.sortedBy { it.code } else terms.sortedBy { it.label }
            val index = sorted.indexOfFirst { it.code == current.termCode }
            val next = sorted.getOrNull(index - 1) ?: sorted.getOrNull(index + 1) ?: return null
            return TermOverride("", next.code)
        }
        val index = ZhengfangParser.termIndex(school, current.termCode)
        val previousYear = years.map { it.code }.filter { it < current.yearCode }.maxOrNull()
        fun find(i: Int) = terms.firstOrNull { school.termCodes[it.code] == i }
        val previous = if (index > 1) find(index - 1) else null
        if (previous != null) return current.copy(termCode = previous.code)
        // 秋季之前优先推荐上一学年常规春季，跳过可能没有选课的短学期。
        if (previousYear != null) return TermOverride(previousYear, (find(2) ?: terms.last()).code)
        return terms.firstOrNull { it.code != current.termCode }?.let { current.copy(termCode = it.code) }
    }
}

class EmptyTermSchedule(
    school: School,
    val requested: TermOverride,
    val options: TermOptions,
) : Exception("「${requested.display(school)}」还没有已排课程，可能正值选课期。请选择其他学期重新读取。") {
    val recommended = options.choices(school, requested.yearCode.toIntOrNull() ?: Terms.byDate().year)
        .recommend(school, requested)

    // URP 的 curr 是接口默认值，不是用户可输入的教学计划编号。
    val retryTarget = recommended ?: if (school.system == EduSystem.URP && requested.termCode == "curr")
        TermOverride("", "") else requested
}
