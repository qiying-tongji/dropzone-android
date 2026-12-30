// 用虚拟时间验证后台优先级、批次分组和过期清理。
package com.bitocean.dropzone.ai

import org.junit.Assert.*
import org.junit.Test

class IndexBatchPolicyTest {
    @Test fun fullQueueGroupsModelsAndReservesRegularSlots() {
        val positions = (0 until IndexBatchPolicy.batchSize).toList()
        val stages = positions.map(IndexBatchPolicy::stage)
        assertEquals(listOf("image", "text", "describe"), stages.distinct())
        assertEquals(IndexBatchPolicy.descriptionLimit, stages.count { it == "describe" })
        assertEquals(1, stages.map { it == "describe" }.zipWithNext().count { it.first != it.second })
        for (stage in stages.distinct()) {
            assertTrue(positions.any { stages[it] == stage && !IndexBatchPolicy.useHints(it) })
        }
    }

    @Test fun hintsAreBoundedOrderedAndExpireIndependently() {
        var time = 0L
        val hints = RecentIndexHints { time }
        hints.offer(listOf(3L,3L,2L,1L,4L))
        assertEquals(listOf(3L,2L,1L), hints.active())
        time += 1000
        hints.offer(listOf(1L,7L))
        assertEquals(listOf(1L,7L,3L,2L), hints.active())
        time = 300_000
        assertEquals(listOf(1L,7L), hints.active())
        for (id in 10L..30L) hints.offer(listOf(id))
        assertEquals((30L downTo 23L).toList(), hints.active())
        hints.clear()
        assertTrue(hints.active().isEmpty())
    }
}
