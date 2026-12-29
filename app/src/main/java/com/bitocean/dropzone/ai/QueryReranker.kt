// 按完整查询条件重排候选：命中主对象和更多子条件的结果优先，命中排除项的结果降序。
package com.bitocean.dropzone.ai

internal object QueryReranker {
    private const val ConditionTopK = 10
    private const val MainBonus = 0.10
    private const val OtherBonus = 0.05
    private const val ExclusionPenalty = -0.20

    fun score(
        conditions: QueryConditions,
        base: Map<Long, Double>,
        vectorsById: Map<Long, List<IndexedVector>>,
        conditionVectors: Map<String, FloatArray>,
        exclusionVectors: Map<String, FloatArray>
    ): Map<Long, Double> {
        if (!conditions.rerank) return base
        val positive = conditions.conditions
        val excluded = conditions.exclusions
        val queries = positive.map { conditionVectors.getValue(it) } + excluded.map { exclusionVectors.getValue(it) }
        if (base.isEmpty() || queries.isEmpty()) return base
        val ids = base.keys.toList()
        val vectorIds = ids.filter { vectorsById.containsKey(it) }
        if (vectorIds.isEmpty()) return base
        val similarities = vectorIds.associateWith { id ->
            VectorMath.bestSimilarities(vectorsById.getValue(id).map { it.vector }, queries)
        }
        val topK = minOf(ConditionTopK, maxOf(1, vectorIds.size / 5))
        val matched = queries.indices.map { index ->
            val scores = vectorIds.map { id -> similarities.getValue(id)[index] }
            val threshold = scores.sortedDescending()[topK - 1]
            vectorIds.filterTo(hashSetOf()) { id -> similarities.getValue(id)[index] >= threshold }
        }
        val mainIndex = positive.lastIndex
        return base.mapValues { (id, baseScore) ->
            var rank = baseScore
            for (index in positive.indices) {
                if (id in matched[index]) rank += if (index == mainIndex) MainBonus else OtherBonus
            }
            for (index in excluded.indices) {
                if (id in matched[positive.size + index]) rank += ExclusionPenalty
            }
            rank
        }
    }
}
