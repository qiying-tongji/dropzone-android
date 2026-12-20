// 为 Agent 分配正文/OCR/视觉观察的独立摘要预算，来源元数据由证据字段单独携带。
package com.bitocean.dropzone.ai

import com.bitocean.dropzone.Memory

internal object AgentEvidenceText {
    fun build(item: Memory, question: String, bytes: Int, observation: String = ""): String {
        val fields = listOf("AI视觉观察（未经核实）" to observation, "标题" to item.title,
            "正文" to item.body, "OCR" to item.ocr, "标签" to item.tags,
            "画面标签" to item.labels, "链接" to item.uri.takeIf { item.kind == "link" }.orEmpty())
            .filter { it.second.isNotBlank() }
        var remaining = bytes
        return fields.mapIndexedNotNull { index, (name, value) ->
            val prefix = "$name："
            val overhead = prefix.toByteArray().size + 1
            val budget = ((remaining - overhead).coerceAtLeast(0) / (fields.size - index))
                .coerceAtMost(if (name == "标题") 90 else if (index == 0 && observation.isNotBlank()) bytes / 2 else bytes)
            val text = focus(value, question, budget)
            if (text.isBlank()) null else (prefix + text).also { remaining -= it.toByteArray().size + 1 }
        }.joinToString("\n")
    }

    /** 长文围绕任务词取片段；不让开头的无关内容一直挤掉后面的匹配内容。 */
    private fun focus(value: String, question: String, bytes: Int): String {
        val terms = Regex("[\\p{L}\\p{N}]{2,}").findAll(question).flatMap { match ->
            sequenceOf(match.value) + if (match.value.all { it.code in 0x4e00..0x9fff })
                match.value.windowed(2).asSequence() else emptySequence()
        }.filter { it !in setOf("帮我", "一下", "相关", "资料", "什么", "哪些", "我的") }.distinct()
        val index = terms.map { value.indexOf(it, ignoreCase = true) }.filter { it >= 0 }.minOrNull() ?: 0
        return SearchDocumentBuilder.bound(value.substring((index - 24).coerceAtLeast(0)), bytes)
    }
}
