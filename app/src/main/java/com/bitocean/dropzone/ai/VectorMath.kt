// 校验向量空间和有限值；计算归一化向量的相似度及稳定的多路排名融合。
package com.bitocean.dropzone.ai

import kotlin.math.sqrt

internal object VectorMath {
    fun valid(vector: FloatArray, dimension: Int = 768): FloatArray {
        require(vector.size == dimension && vector.all { it.isFinite() }) { "向量维度或数值无效" }
        val norm = sqrt(vector.sumOf { it.toDouble() * it })
        require(norm > 0.00001 && norm.isFinite()) { "向量为零" }
        return FloatArray(dimension) { (vector[it] / norm).toFloat() }
    }
    fun cosine(left: FloatArray, right: FloatArray): Double {
        require(left.size == right.size)
        return left.indices.sumOf { left[it].toDouble() * right[it] }
    }
    /** 一次遍历候选向量，批量得到它与各查询向量的最高相似度。 */
    fun bestSimilarities(candidates: List<FloatArray>, queries: List<FloatArray>): DoubleArray {
        require(candidates.isNotEmpty() && queries.isNotEmpty())
        val dimension = queries.first().size
        require(candidates.all { it.size == dimension } && queries.all { it.size == dimension })
        val best = DoubleArray(queries.size) { Double.NEGATIVE_INFINITY }
        for (candidate in candidates) {
            for (index in queries.indices) {
                val score = cosine(candidate, queries[index])
                if (score > best[index]) best[index] = score
            }
        }
        return best
    }
    /** 每一路先按资料编号去重，避免长文的多个分块挤占融合排名。 */
    fun fuse(routes: List<List<Long>>, limit: Int = AiSearchConfig.RrfLimit,
             reciprocalRankBase: Int = AiSearchConfig.RrfK): List<Long> {
        val scores = mutableMapOf<Long, Double>()
        routes.forEach { route -> route.distinct().forEachIndexed { rank, id ->
            scores[id] = scores.getOrDefault(id, 0.0) + 1.0 / (reciprocalRankBase + rank + 1)
        } }
        return scores.entries.sortedWith(compareByDescending<Map.Entry<Long, Double>> { it.value }
            .thenByDescending { it.key }).take(limit).map { it.key }
    }
}
