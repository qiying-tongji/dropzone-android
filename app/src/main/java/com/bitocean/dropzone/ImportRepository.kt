// 收拢分享与照片导入的持久化、去重和任务排队，不依赖页面控件。
package com.bitocean.dropzone

import android.content.Context
import android.net.Uri
import java.net.URI
import java.time.LocalDate

internal data class SharedEntry(val title: String, val body: String, val url: String?, val titleSource: String)

internal object SharedContent {
    fun parse(text: String, subject: String?): SharedEntry {
        require(text.isNotBlank()) { "分享内容为空" }
        val candidate = Regex("https?://[^\\s<>]+", RegexOption.IGNORE_CASE).find(text)?.value
        val url = candidate?.takeIf { Search.linkKey(it) != null }
        val provided = subject?.takeIf(String::isNotBlank)
        return SharedEntry(provided ?: url?.let { URI(it).host } ?: text.take(50),
            text, url, if (url == null) "" else if (provided == null) "网址域名" else "分享时提供")
    }
}

internal data class PhotoImportResult(val total: Int, val saved: Int, val cancelled: Boolean, val deleted:List<TrashKey> = emptyList()) {
    val failed get() = total - saved - deleted.size
}

internal class ImportRepository(
    context: Context, private val store: Store, private val photos: PhotoLibrary,
    private val today: () -> LocalDate = LocalDate::now
) {
    private val context = context.applicationContext
    private val preferences = this.context.getSharedPreferences("settings", 0)

    fun saveSharedText(text: String, subject: String?): Long {
        val entry = SharedContent.parse(text, subject)
        return if (entry.url == null) store.save("text", entry.title, entry.body, date=today().toString())
        else store.saveLink(entry.title, entry.body, entry.url, today().toString(), entry.titleSource)
    }

    // 清空资料使旧批次失效；同一 URI 只登记一次，失败数不包含重复选择。
    fun importPhotos(uris: List<Uri>, fromShare: Boolean, cycle: Long): PhotoImportResult {
        val unique = uris.distinct()
        var saved = 0
        val deleted=mutableListOf<TrashKey>()
        TrashBin(store).expire()
        for (uri in unique) {
            val id = synchronized(Store.photoLock) {
                if (Thread.currentThread().isInterrupted || preferences.getLong("library_cycle", 0) != cycle) {
                    return PhotoImportResult(unique.size, saved, true)
                }
                runCatching { photos.deletedMatch(uri) }.getOrNull()?.let { deleted.add(it); return@synchronized null }
                runCatching { photos.addManual(uri, fromShare) }.getOrNull()
            } ?: continue
            saved++
            if (preferences.getBoolean("ocr", false)) {
                val item = store.get(id)
                if (item != null && (item.ocrState == "pending" || item.labelState == "pending")) {
                    OcrWorker.enqueue(context, id, preferences.getLong("epoch", 0))
                }
            }
        }
        return PhotoImportResult(unique.size, saved,
            preferences.getLong("library_cycle", 0) != cycle, deleted)
    }
}
