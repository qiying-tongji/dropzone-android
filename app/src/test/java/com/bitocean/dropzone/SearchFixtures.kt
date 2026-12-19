// 使用合成资料和内存适配器测试，不依赖个人照片或模型。
package com.bitocean.dropzone

internal fun memory(
    id: Long, kind: String = "text", title: String = "", body: String = "",
    date: String = "2026-01-05", tags: String = "", ocr: String = "",
    labels: String = "", labelsEn: String = "", journalTarget: Long? = null,
    end: String = ""
) = Memory(id, kind, title, body, if (kind == "photo") "content://test/$id" else "",
    date, tags, ocr, "ready", false, false, labels, labelsEn,
    occurredDate = date, journalTarget = journalTarget, eventEndDate = end)

internal val testTokenizer = SearchTokenizer { it.split(" ").filter(String::isNotBlank) }

internal class FakeMemories(
    var data: MemorySnapshot
) : MemoryRepository {
    val denied = mutableSetOf<Long>()
    var reads = 0
    var onSnapshot: (() -> Unit)? = null
    override fun snapshot(): MemorySnapshot {
        reads++
        onSnapshot?.invoke()
        return data
    }
    override fun readable(item: Memory) = item.id !in denied
}

internal class FakeVisual : VisualSearchGateway {
    var failure: Exception? = null
    var extra: List<Search.Match> = emptyList()
    var enabledValue = false
    override fun state() = VisualSearchState(enabled = enabledValue)
    override fun setEnabled(enabled: Boolean) { enabledValue = enabled }
    override fun merge(hits: List<Search.Match>, snapshot: MemorySnapshot,
                       query: Search.Query, request: SearchRequest): List<Search.Match> {
        failure?.let { throw it }
        return hits + extra
    }
}
