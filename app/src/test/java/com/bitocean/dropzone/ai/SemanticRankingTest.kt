// 与优化前的全排序逐项核对，覆盖同分、跨模态、分块、阈值及空结果。
package com.bitocean.dropzone.ai

import org.junit.Assert.assertEquals
import org.junit.Test

internal fun fullRanking(rows: List<IndexedVector>, query: FloatArray, modality: String): Map<Long,Double> {
    val best = linkedMapOf<Long,Double>()
    for (row in rows.filter { it.modality == modality }) {
        val score = VectorMath.cosine(query,row.vector)
        if (score >= AiSearchConfig.SemanticThreshold && score > (best[row.id] ?: Double.NEGATIVE_INFINITY))
            best[row.id] = score
    }
    return best.entries.sortedByDescending { it.value }.take(AiSearchConfig.SemanticTopK).associate { it.toPair() }
}

class SemanticRankingTest {
    @Test fun preservesExactOrderAndScores() {
        val q = floatArrayOf(1f)
        for (n in listOf(0,1,49,50,100,101,500,5000)) {
            val data = List(n) { i -> IndexedVector((i%503).toLong(),if (i%7==0) "text" else "image",
                "v","",floatArrayOf((i%11)/10f)) }
            for (mode in listOf("image","text","unknown")) {
                assertEquals(fullRanking(data,q,mode).toList(), SemanticRanking.rank(data,q,mode).toList())
            }
        }
    }

    @Test fun lateBetterChunkKeepsFirstTiePosition() {
        val rows=(0..200).map { IndexedVector(it.toLong(),"text","v","",floatArrayOf(if(it==0) .61f else .8f)) }
        val input=rows+rows.first().copy(vector=floatArrayOf(.8f))
        assertEquals((0L..49L).toList(),SemanticRanking.rank(input,floatArrayOf(1f),"text").keys.toList())
    }
}
