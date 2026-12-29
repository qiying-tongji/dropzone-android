// 验证组合条件重排与否定排除：覆盖全部关键条件优先，明确像排除项的结果降序但不删除。
package com.bitocean.dropzone.ai

import org.junit.Assert.*
import org.junit.Test

class QueryRerankerTest {
    private fun vector(vararg values: Float) = values
    private fun candidate(id: Long, vararg values: Float) =
        IndexedVector(id, "image", "revision", "fingerprint-$id", vector(*values))

    @Test fun candidateMatchingEveryConditionRanksAboveMainObjectOnly() {
        val conditions = QueryConditions("水边的鸟", listOf("水边", "鸟"), emptyList())
        val base = mapOf(1L to 0.8, 2L to 0.8)
        val vectors = mapOf(1L to listOf(candidate(1, 1f, 1f)), 2L to listOf(candidate(2, 0f, 1f)))
        val ranks = QueryReranker.score(
            conditions, base, vectors,
            mapOf("水边" to vector(1f, 0f), "鸟" to vector(0f, 1f)),
            emptyMap()
        )
        assertTrue(ranks.getValue(1) > ranks.getValue(2))
    }

    @Test fun excludedCandidateIsDownrankedWithoutBeingDropped() {
        val conditions = QueryConditions("狗而不是猫", listOf("狗"), listOf("猫"))
        val base = mapOf(1L to 0.8, 2L to 0.8)
        val vectors = mapOf(1L to listOf(candidate(1, 1f, 0f)), 2L to listOf(candidate(2, 0f, 1f)))
        val ranks = QueryReranker.score(
            conditions, base, vectors,
            mapOf("狗" to vector(1f, 0f)),
            mapOf("猫" to vector(0f, 1f))
        )
        assertEquals(setOf(1L, 2L), ranks.keys)
        assertTrue(ranks.getValue(1) > ranks.getValue(2))
    }

    @Test fun mainObjectAndSubconditionMatchesOutrankPartialCandidates() {
        val conditions = QueryConditions("黑白照片中的人物", listOf("黑白", "人物"), emptyList())
        val base = (1L..10L).associateWith { 0.8 }
        val vectors = (1L..10L).associateWith { id ->
            listOf(when (id) {
                1L -> candidate(id, 1f, 1f)
                2L -> candidate(id, 0f, 1f)
                3L -> candidate(id, 1f, 0f)
                else -> candidate(id, 0f, 0f)
            })
        }
        val ranks = QueryReranker.score(
            conditions, base, vectors,
            mapOf("黑白" to vector(1f, 0f), "人物" to vector(0f, 1f)),
            emptyMap()
        )
        assertTrue(ranks.getValue(1) > ranks.getValue(2))
        assertTrue(ranks.getValue(2) > ranks.getValue(3))
        assertTrue(ranks.getValue(3) > ranks.getValue(4))
    }

    @Test fun bestSimilaritiesReturnsMaximumPerQueryInOneBatch() {
        val diagonal = (1.0 / kotlin.math.sqrt(2.0)).toFloat()
        val result = VectorMath.bestSimilarities(
            listOf(vector(1f, 0f), vector(0f, 1f)),
            listOf(vector(1f, 0f), vector(0f, 1f), vector(diagonal, diagonal))
        )
        assertEquals(1.0, result[0], 1e-9)
        assertEquals(1.0, result[1], 1e-9)
        assertEquals(1.0 / kotlin.math.sqrt(2.0), result[2], 1e-6)
    }

    @Test fun candidatePolicyUsesRankOrderAndMarginButKeepsBaseThreshold() {
        val selected = CandidatePolicy.select(listOf(
            ScoredCandidate(1, 0.80, rank = 0.90),
            ScoredCandidate(2, 0.90, rank = 0.50),
            ScoredCandidate(3, 0.50, rank = 1.00),
            ScoredCandidate(4, 0.75, rank = 0.89),
            ScoredCandidate(5, 0.90, rank = 0.81)
        ))
        assertEquals(listOf(1L, 4L), selected)
    }
}
