// 详情与编辑的数据契约；实现负责后台访问、授权和事务。
package com.bitocean.dropzone

internal data class ItemDetails(
    val item: Memory, val cover: Memory?, val linked: List<Memory>,
    val events: List<Memory>, val journals: List<Memory>, val target: Memory?,
    val available: List<Memory>, val memberIds: Set<Long> = emptySet(), val aiDescription: String = ""
)

internal data class ItemDraft(
    val id: Long? = null, val kind: String = "text", val title: String = "",
    val body: String = "", val uri: String = "", val date: String = "",
    val end: String = "", val tags: String = "", val target: Long? = null
)

internal enum class ItemFlag { Hidden, Highlight }

internal interface ItemRepository {
    fun detail(id: Long): ItemDetails?
    fun save(draft: ItemDraft): Long
    fun tags(id: Long, tags: String)
    fun flag(id: Long, flag: ItemFlag, value: Boolean)
    fun members(id: Long, members: Set<Long>)
    fun cover(id: Long, cover: Long?)
    fun remove(id: Long)
    fun export(id: Long): String
}
