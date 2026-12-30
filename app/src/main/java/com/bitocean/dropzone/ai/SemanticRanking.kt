// 精确扫描已授权的向量。按资料合并分块，再保留前 K 项，避免对大量命中全排序。
package com.bitocean.dropzone.ai

import java.util.PriorityQueue

internal object SemanticRanking {
    private data class Hit(val id: Long, val score: Double, val order: Int)
    private val bestFirst = compareByDescending<Hit> { it.score }.thenBy { it.order }

    fun rank(vectors: List<IndexedVector>, query: FloatArray, modality: String): Map<Long,Double> {
        val best = linkedMapOf<Long,Double>()
        for (vector in vectors) {
            if (vector.modality != modality) continue
            val score = VectorMath.cosine(query, vector.vector)
            if (score >= AiSearchConfig.SemanticThreshold && score > (best[vector.id] ?: Double.NEGATIVE_INFINITY))
                best[vector.id] = score
        }
        val k = AiSearchConfig.SemanticTopK
        if (best.size <= 2*k) return best.entries.sortedByDescending { it.value }.take(k).associate { it.toPair() }
        // 队首是保留项中最弱的。后到的同分项不能挤掉较早的命中。
        val heap = PriorityQueue(k, bestFirst.reversed())
        var order = 0
        for ((id, score) in best) {
            if (heap.size < k || score > heap.peek()!!.score) {
                if (heap.size == k) heap.remove()
                heap.add(Hit(id,score,order))
            }
            order++
        }
        return heap.sortedWith(bestFirst).associate { it.id to it.score }
    }
}
