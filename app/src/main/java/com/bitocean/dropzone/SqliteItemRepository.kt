// 在后台调用，复用现有去重、关联规则和照片授权；不依赖页面。
package com.bitocean.dropzone

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import androidx.work.WorkManager

internal class SqliteItemRepository(
    private val context: Context, private val store: Store, private val photos: PhotoLibrary,
    private val photoDescription: (Memory)->String = { "" }
) : ItemRepository {
    private fun allowed(item: Memory, placeholder: Boolean = false) =
        photos.accessible(item, includeUnavailable = placeholder) &&
            (item.kind != "photo" || placeholder && item.state == "unavailable" || photos.readable(Uri.parse(item.uri)))

    override fun detail(id: Long): ItemDetails? {
        val item = store.get(id) ?: return null
        if (!photos.accessible(item, includeUnavailable = true)) return null
        if (item.kind == "photo" && item.state != "unavailable" && !photos.readable(Uri.parse(item.uri))) {
            synchronized(Store.photoLock) {
                if (store.get(id)?.uri == item.uri) store.markUnavailable(id)
            }
            return detail(id)
        }
        // 只有事件的附件选择器需要整库可选资料。普通详情仅检查相关照片。
        val grants = photos.manualGrants()
        val items = store.all().filter { photos.accessible(it, grants, includeUnavailable = true) }
        val byId = items.associateBy { it.id }
        val available = items.filter {
            if (it.kind != "photo") true
            else if (it.state=="unavailable") false
            else if (item.kind=="event" || it.id==item.journalTarget) photos.readable(Uri.parse(it.uri))
            else true
        }
        val links = EventLinks(available, store.attachmentIds())
        return ItemDetails(item, item.eventCover?.let(byId::get)?.takeIf { allowed(it) },
            links.contents(id), links.eventsFor(setOf(id))[id].orEmpty(),
            items.filter { it.kind == "journal" && it.journalTarget == id }, item.journalTarget?.let(byId::get),
            if(item.kind=="event") available else emptyList(), store.members(id).mapTo(hashSetOf()) { it.id },
            if(item.kind=="photo" && !item.hidden && item.state!="unavailable")photoDescription(item) else "")
    }

    override fun save(draft: ItemDraft): Long = synchronized(Store.photoLock) {
        ItemValidation.check(draft)
        val date = draft.date.trim().ifBlank { null }
        val existing = draft.id?.let { requireNotNull(store.get(it)) { "资料已被移除" } }
        require(existing == null || existing.kind == draft.kind && allowed(existing, true)) { "资料已无法访问" }
        draft.target?.let {
            require(store.get(it)?.let { target -> target.kind in setOf("photo", "event") && allowed(target) } == true) {
                "关联资料已无法访问"
            }
        }
        val uri = draft.uri.trim()
        val database = store.writableDatabase
        database.beginTransaction()
        try {
            val result = if (existing != null) existing.id.also {
                store.edit(it, draft.kind, draft.title.trim(), draft.body, date, draft.tags,
                    uri.takeIf { draft.kind == "link" }, draft.target, draft.end.ifBlank { null })
            } else if (draft.kind == "link") {
                store.saveLink(draft.title.trim(), draft.body, uri, requireNotNull(date), "用户填写").also {
                    if (draft.tags.isNotBlank()) store.update(it, ContentValues().apply { put("tags", draft.tags) })
                }
            } else store.save(draft.kind, draft.title.trim(), draft.body, date = date ?: java.time.LocalDate.now().toString(),
                tags = draft.tags, journalTarget = draft.target, eventEnd = draft.end.ifBlank { null })
            database.setTransactionSuccessful()
            result
        } finally {
            database.endTransaction()
            DataChanges.committed()
        }
    }

    private fun current(id: Long) = requireNotNull(store.get(id)?.takeIf { allowed(it, true) }) { "资料已无法访问" }

    override fun tags(id: Long, tags: String) {
        current(id)
        store.update(id, ContentValues().apply { put("tags", tags) })
    }
    override fun flag(id: Long, flag: ItemFlag, value: Boolean) {
        current(id)
        store.update(id, ContentValues().apply { put(if (flag == ItemFlag.Hidden) "hidden" else "highlight", if (value) 1 else 0) })
    }
    override fun members(id: Long, members: Set<Long>) {
        current(id)
        require(members.all { member -> store.get(member)?.let { allowed(it) && it.kind != "event" } == true }) { "关联资料已无法访问" }
        store.setEventMembers(id, members)
        DataChanges.committed()
    }
    override fun cover(id: Long, cover: Long?) {
        current(id)
        cover?.let { require(store.get(it)?.let { photo -> allowed(photo) && photo.kind == "photo" } == true) }
        store.setEventCover(id, cover)
    }
    override fun remove(id: Long) {
        TrashBin(store).move(id,false)
    }
    override fun export(id: Long): String {
        val details = requireNotNull(detail(id)) { "资料已无法访问" }
        return buildString {
            appendLine(details.item.title); appendLine(details.item.dateLabel); appendLine(details.item.body)
            (details.linked + store.journalsFor(id)).distinctBy { it.id }.filter { allowed(it) }.forEach {
                appendLine(); appendLine(it.title); appendLine(it.body)
                appendLine(if (it.kind == "link") it.uri else "")
            }
        }
    }
}
