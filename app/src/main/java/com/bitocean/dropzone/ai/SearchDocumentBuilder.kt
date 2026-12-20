// 构建有来源标记的索引文本；用 UTF-8 保守上界分块，不覆盖用户正文或 OCR。
package com.bitocean.dropzone.ai

import com.bitocean.dropzone.Memory

internal data class SourceDescriptor(
    val kind: String,
    val ref: String,
    val display: String
)

internal object SearchDocumentBuilder {
    fun revision(item: Memory) = ContentFingerprint.strings(listOf(item.toString()))
    fun source(item: Memory): SourceDescriptor {
        fun host(uri: String): String = runCatching { java.net.URI(uri).host.orEmpty().lowercase() }.getOrDefault("")
            .removePrefix("www.")
        val text = "${item.title}\n${item.body}\n${item.tags}".lowercase()
        return when (item.kind) {
            "photo" -> {
                val channel = when {
                    item.albumUri.isNotBlank() -> "photo.album"
                    item.manualUri.isNotBlank() -> "photo.manual"
                    else -> "photo.unknown"
                }
                val ref = item.photoKey.ifBlank { item.uri }
                SourceDescriptor(channel, ref.take(160), if (channel == "photo.album") "相册照片" else "手动导入照片")
            }
            "link" -> {
                val domain = host(item.uri)
                val channel = when {
                    "xiaohongshu.com" in domain -> "chat.xiaohongshu"
                    "weixin.qq.com" in domain || "wechat.com" in domain -> "chat.weixin"
                    "douyin.com" in domain -> "chat.douyin"
                    domain.isNotBlank() -> "web.link"
                    else -> "web.unknown"
                }
                val name = if (domain.isBlank()) "链接资料" else "链接资料（$domain）"
                SourceDescriptor(channel, domain.ifBlank { item.uri.take(160) }, name)
            }
            "text" -> {
                val channel = when {
                    listOf("微信", "聊天", "对话", "消息", "小红书", "群聊").any { it.lowercase() in text } -> "chat.note"
                    listOf("联系人", "电话", "邮箱", "名片").any { it.lowercase() in text } -> "contact.note"
                    else -> "text.note"
                }
                SourceDescriptor(channel, item.id.toString(), if (channel.startsWith("chat.")) "聊天记录" else "文字笔记")
            }
            "journal" -> SourceDescriptor("journal.entry", item.id.toString(), "日记")
            "event" -> SourceDescriptor("event.timeline", item.id.toString(), "事件")
            else -> SourceDescriptor(item.kind, item.id.toString(), item.kind)
        }
    }
    fun text(item: Memory, description: String = ""): String {
        val source = source(item)
        return listOf(
            "来源类型：${source.kind}",
            "来源标识：${source.ref}",
            "来源说明：${source.display}",
            "标题：${item.title}", "正文：${item.body}", "标签：${item.tags}", "OCR：${item.ocr}",
            "图像标签：${item.labels}", "日期：${item.dateLabel}",
            "网址：${item.uri.takeIf { item.kind == "link" }.orEmpty()}",
            "AI观察（未经核实）：$description").joinToString("\n")
    }

    /** 前缀算入 448 字节输入预算；按码点切分，避免截断代理对或 UTF-8 字节。 */
    fun chunks(text: String): List<String> {
        val points = text.codePoints().toArray()
        val result = mutableListOf<String>()
        var start = 0
        while (start < points.size && result.size < 128) {
            var end = start
            var bytes = 0
            while (end < points.size) {
                val size = String(Character.toChars(points[end])).toByteArray().size
                if (bytes + size > 400) break
                bytes += size; end++
            }
            result += "title: none | text: " + String(points, start, end - start)
            if (end == points.size) return result
            start = (end - 16).coerceAtLeast(start + 1)
        }
        require(start >= points.size) { "资料过长，需缩小本次索引范围" }
        return result
    }
    fun bound(text: String, maxBytes: Int): String {
        val result = StringBuilder()
        var bytes = 0
        for (point in text.codePoints().toArray()) {
            val value = String(Character.toChars(point))
            if (bytes + value.toByteArray().size > maxBytes) break
            result.append(value); bytes += value.toByteArray().size
        }
        return result.toString()
    }
}
