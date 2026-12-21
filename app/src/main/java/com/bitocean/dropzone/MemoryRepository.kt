// 检索只依赖一致的数据快照与最新访问检查，不直接依赖 SQLite。
package com.bitocean.dropzone

internal data class MemorySnapshot(val items: List<Memory>, val attachments: Map<Long, List<Long>>)

internal interface MemoryRepository {
    fun snapshot(): MemorySnapshot
    fun find(id: Long): Memory? = snapshot().items.firstOrNull { it.id == id }
    fun readable(item: Memory): Boolean
    fun revision(item: Memory): String = com.bitocean.dropzone.ai.SearchDocumentBuilder.revision(item)
}
