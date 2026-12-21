// 复用现有存储和照片授权，在数据库事务内读取资料及附件。
package com.bitocean.dropzone

import android.net.Uri

internal class SqliteMemoryRepository(
    private val store: Store,
    private val photos: PhotoLibrary
) : MemoryRepository {
    // 单条证据复核走主键查询，避免每个引用重复加载整个资料库；get 默认排除最近删除。
    override fun find(id: Long): Memory? = store.get(id)?.takeIf { photos.accessible(it) }
    override fun snapshot(): MemorySnapshot {
        val database = store.readableDatabase
        database.beginTransaction()
        try {
            val grants = photos.manualGrants()
            val items = store.all().filter { photos.accessible(it, grants) }
            val ids = items.mapTo(hashSetOf()) { it.id }
            val attachments = store.attachmentIds().filterKeys { it in ids }
                .mapValues { (_, members) -> members.filter { it in ids } }
            database.setTransactionSuccessful()
            return MemorySnapshot(items, attachments)
        } finally {
            database.endTransaction()
        }
    }

    // 原图权限与数据库事务无关，每次操作均重新检查。
    override fun readable(item: Memory): Boolean =
        photos.accessible(item) && (item.kind != "photo" || photos.readable(Uri.parse(item.uri)))

    // 引用不仅绑定正文，也绑定最近删除/恢复代次，避免同一编号的旧会话证据复活。
    override fun revision(item: Memory): String {
        val database=store.writableDatabase
        database.beginTransaction()
        try {
            check(store.get(item.id)==item && !item.hidden && readable(item)) { "资料已失效" }
            val text=com.bitocean.dropzone.ai.SearchDocumentBuilder.revision(item)
            database.execSQL("INSERT OR IGNORE INTO ai_source(memory_id,text_revision) VALUES(?,?)",arrayOf<Any?>(item.id,text))
            val generation=database.rawQuery("SELECT generation FROM ai_source WHERE memory_id=?",arrayOf("${item.id}"))
                .use{it.moveToFirst();it.getLong(0)}
            database.setTransactionSuccessful()
            return com.bitocean.dropzone.ai.ContentFingerprint.strings(listOf(text,"$generation"))
        } finally { database.endTransaction() }
    }
}
