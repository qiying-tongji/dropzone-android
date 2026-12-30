// 复用 ai_analysis.description。版本头仅供存储，旧版纯文本保持原样，不触发重建。
package com.bitocean.dropzone.ai

internal object VisualDescription {
    private const val header = "DZ-VISION/1\n"
    private val breaks = Regex("[\\r\\n\\u0085\\u2028\\u2029]+")
    private fun clean(value: String, bytes: Int) =
        SearchDocumentBuilder.bound(value.replace(breaks," ").trim(),bytes)

    fun encode(value: VisualObservation): String = buildString {
        val summary = clean(value.description,480)
        require(summary.isNotBlank())
        append(header).append("D:").append(summary)
        fun rows(tag: String, values: List<String>, count: Int, bytes: Int) {
            values.map { clean(it,bytes) }.filter(String::isNotBlank).distinct().take(count)
                .forEach { append('\n').append(tag).append(':').append(it) }
        }
        rows("E",value.entities,6,60)
        rows("F",value.facts,4,180)
        rows("U",value.uncertainties,4,120)
    }

    fun decode(raw: String): VisualObservation {
        val legacy = VisualObservation(raw,emptyList())
        if (!raw.startsWith(header + "D:")) return legacy
        val lines = raw.removePrefix(header).lines()
        if (lines.first().length <= 2 || lines.drop(1).any { it.length < 3 || it[1] != ':' || it[0] !in "EFU" })
            return legacy
        fun values(tag: Char) = lines.drop(1).filter { it[0] == tag }.map { it.drop(2) }
        return VisualObservation(lines.first().drop(2),values('U'),values('E'),values('F'))
    }

    // 实体只参与召回。事实分句传递，不能靠实体共现推断关系。不确定项仅在详情展示。
    fun evidence(raw: String): String {
        val item = decode(raw)
        return (listOf(item.description) + item.facts).distinct().joinToString("；")
    }
    fun search(raw: String): String {
        if (!raw.startsWith(header)) return raw
        val item = decode(raw)
        return (listOf(item.description) + item.facts + item.entities).distinct().joinToString("；")
    }
    fun detail(raw: String): String {
        val item = decode(raw)
        return buildString {
            append(item.description)
            if (item.entities.isNotEmpty()) append("\n主体：").append(item.entities.joinToString("、"))
            if (item.facts.isNotEmpty()) append("\n画面细节：").append(item.facts.joinToString("；"))
            if (item.uncertainties.isNotEmpty()) append("\n不确定项：").append(item.uncertainties.joinToString("；"))
        }
    }
}
