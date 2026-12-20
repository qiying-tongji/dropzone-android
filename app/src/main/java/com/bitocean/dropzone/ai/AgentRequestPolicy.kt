// 普通回顾先本地检索并复用已有描述；复杂关联/规划仍交给模型多轮决策。
package com.bitocean.dropzone.ai

internal object AgentRequestPolicy {
    fun planning(text:String)=listOf("规划","行程","安排","结合","同时","关联","那天","比较","建议","路线","然后",
        "plan","compare","itinerary").any { text.contains(it,ignoreCase=true) }
    fun canSummarize(goal:String,evidence:List<AgentEvidence>,observations:List<AgentObservation>):Boolean {
        if(planning(goal) || evidence.isEmpty())return false
        return observations.any { it.action=="read" && it.evidence.isNotEmpty() } || evidence.any {
            it.text.contains("AI视觉观察") || it.sourceKind.startsWith("text") || it.sourceKind.startsWith("journal")
        }
    }
}
