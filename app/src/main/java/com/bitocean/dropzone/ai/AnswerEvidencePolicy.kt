// 按完整号码、时刻核对可直接复制的事实，禁止拿未引用的候选或历史问题补证。
package com.bitocean.dropzone.ai

internal object AnswerEvidencePolicy {
    private val phone = Regex("""(?<!\d)(?:1[3-9]\d[ -]?\d{4}[ -]?\d{4}|0\d{2,3}[ -]?\d{7,8})(?!\d)""")
    // 允许“营业时间：09:00”这样的字段前缀，避免把秒数误当成另一组时分。
    private val clock = Regex("""(?<!\d)(?<!\d[:：])([01]?\d|2[0-3])[:：]([0-5]\d)(?!\d)""")
    private val proposedSchedule = Regex("规划|行程|建议|安排|itinerary|plan", RegexOption.IGNORE_CASE)

    // 建议行程可包含新时间。电话号码在规划场景也必须有来源。
    fun supports(context: AgentContext, answer: AgentAnswer): Boolean {
        val checkTime = !proposedSchedule.containsMatchIn(context.goal)
        val claims = facts(answer.text, checkTime)
        if (claims.isEmpty()) return true
        val supported = context.evidence.asSequence().filter { it.ref in answer.sources }
            .flatMap { facts(it.text, checkTime).asSequence() }.toSet()
        return supported.containsAll(claims)
    }

    private fun facts(text: String, checkTime: Boolean) = buildSet {
        phone.findAll(text).forEach { add(it.value.filter(Char::isDigit)) }
        if (checkTime) clock.findAll(text).forEach {
            add(it.groupValues[1].toInt().toString() + ":" + it.groupValues[2])
        }
    }
}
