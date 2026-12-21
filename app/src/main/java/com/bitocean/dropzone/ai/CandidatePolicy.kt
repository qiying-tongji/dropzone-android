// 按相关性分差、硬阈值和重复图片动态缩小候选；不要求凑够固定条数。
package com.bitocean.dropzone.ai

internal data class ScoredCandidate(val id: Long, val score: Double, val duplicateKey: String = "")
internal object CandidatePolicy {
    const val MaxCandidates=12
    fun select(items: List<ScoredCandidate>, maximum: Int = MaxCandidates): List<Long> {
        val sorted=items.filter { it.score.isFinite() && it.score>=AiSearchConfig.SemanticThreshold }
            .sortedByDescending { it.score }
        val best=sorted.firstOrNull()?.score ?: return emptyList()
        val seen=hashSetOf<String>()
        return sorted.asSequence().filter { it.score>=best-0.08 }
            .filter { it.duplicateKey.isBlank() || seen.add(it.duplicateKey) }
            .map { it.id }.distinct().take(maximum).toList()
    }
}
