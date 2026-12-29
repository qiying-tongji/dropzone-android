// 按相关性分差、硬阈值和重复图片动态缩小候选；不要求凑够固定条数。
package com.bitocean.dropzone.ai

internal data class ScoredCandidate(val id: Long, val score: Double, val duplicateKey: String = "",
    val rank: Double = score)
internal object CandidatePolicy {
    const val MaxCandidates=12
    fun select(items: List<ScoredCandidate>, maximum: Int = MaxCandidates): List<Long> {
        val sorted=items.filter { it.score.isFinite() && it.score>=AiSearchConfig.SemanticThreshold && it.rank.isFinite() }
            .sortedWith(compareByDescending<ScoredCandidate> { it.rank }.thenByDescending { it.score })
        val best=sorted.firstOrNull()?.rank ?: return emptyList()
        val seen=hashSetOf<String>()
        return sorted.asSequence().filter { it.rank>=best-0.08 }
            .filter { it.duplicateKey.isBlank() || seen.add(it.duplicateKey) }
            .map { it.id }.distinct().take(maximum).toList()
    }
}
