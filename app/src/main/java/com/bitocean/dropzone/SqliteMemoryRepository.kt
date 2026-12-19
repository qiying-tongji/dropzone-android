// 复用现有存储和照片授权，在数据库事务内读取资料及附件。
package com.bitocean.dropzone

import android.net.Uri

internal class SqliteMemoryRepository(
    private val store: Store,
    private val photos: PhotoLibrary
) : MemoryRepository {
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
}
