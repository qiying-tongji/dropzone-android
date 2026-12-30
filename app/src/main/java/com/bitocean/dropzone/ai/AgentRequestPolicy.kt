// 普通回顾先本地检索并复用已有描述；复杂关联/规划仍交给模型多轮决策。
package com.bitocean.dropzone.ai

internal object AgentRequestPolicy {
    fun planning(text:String)=listOf("规划","行程","安排","结合","同时","关联","那天","比较","建议","路线","然后",
        "汇总","整理","按时间","多少次","几次","分别","对比","先后","统计","当前追问：",
        "plan","compare","itinerary").any { text.contains(it,ignoreCase=true) }

    private val lookup = Regex("^(?:请|帮我|给我|我想|找找|找一下|找出|找|搜一下|搜索|查找)+")
    private val ending = Regex("(?:的照片|的图片|的截图|[？?。！!])+$")

    /** 首次检索后的简单查找只做可确定的下一步，语义不明确时交回模型。 */
    fun directAction(goal: String, evidence: List<AgentEvidence>,
                     observations: List<AgentObservation>): AgentDecision? {
        if (planning(goal) || evidence.isEmpty()) return null
        if (canSummarize(goal, evidence, observations)) return AgentDecision.Finish
        if (observations.size != 1 || observations.first().action != "search") return null
        val text = goal.trim()
        if (text.length > 40 || !lookup.containsMatchIn(text)) return null
        val term = text.replace(lookup, "").replace(ending, "").trim()
        if (term.length !in 2..20 || term.any { !it.isLetterOrDigit() }) return null
        // 字段原文已直接命中时可交给回答模型，无需生成一次工具选择。
        if (evidence.take(3).any { item ->
            item.text.lineSequence().any { line ->
                (line.startsWith("OCR：") || line.startsWith("正文：")) &&
                    line.substringAfter('：').contains(term, ignoreCase = true)
            }
        }) return AgentDecision.Finish
        // 仅有一张未读照片时，沿原有阅读工具复核。多候选仍由模型选择。
        val single = evidence.singleOrNull() ?: return null
        return if (single.sourceKind.startsWith("photo.")) AgentDecision.Read(listOf(single.ref)) else null
    }
    fun canSummarize(goal:String,evidence:List<AgentEvidence>,observations:List<AgentObservation>):Boolean {
        if(planning(goal) || evidence.isEmpty())return false
        return observations.any { it.action=="read" && it.evidence.isNotEmpty() } || evidence.any {
            it.text.contains("AI视觉观察") || it.sourceKind.startsWith("text") || it.sourceKind.startsWith("journal")
        }
    }
}
