// 同一批先做共享向量引擎的任务，再集中生成描述，给普通积压预留领取机会。
package com.bitocean.dropzone.ai

internal object IndexBatchPolicy {
    const val batchSize = 24
    const val descriptionLimit = 4
    const val maxHints = 8

    fun stage(position: Int): String = when (position) {
        in 0..7 -> "image"
        in 8 until batchSize - descriptionLimit -> "text"
        else -> "describe"
    }

    // 每阶段每四次有一次不使用查询提示，避免热点持续占据整个批次。
    fun useHints(position: Int) = position % 4 != 3
}

/** 只在进程内短期保留候选编号，不保存查询正文或图片；提示永远不能授予访问权限。 */
internal class RecentIndexHints(private val now: () -> Long = { System.nanoTime() / 1_000_000 }) {
    private val expires = linkedMapOf<Long, Long>()

    @Synchronized fun offer(ids: List<Long>) {
        val until = now() + 300_000
        for (id in ids.distinct().take(3).asReversed()) {
            expires.remove(id)
            expires[id] = until
        }
        while (expires.size > IndexBatchPolicy.maxHints) expires.remove(expires.keys.first())
    }

    @Synchronized fun active(): List<Long> {
        val time = now()
        expires.entries.removeAll { it.value <= time }
        return expires.keys.reversed()
    }

    @Synchronized fun clear() = expires.clear()
}
