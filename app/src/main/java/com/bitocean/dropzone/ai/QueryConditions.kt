// 把中文查询拆成可核验的子条件与排除项；只做确定性解析，不依赖模型或 Android。
package com.bitocean.dropzone.ai

internal data class QueryConditions(
    val positive: String,
    val conditions: List<String>,
    val exclusions: List<String>
) {
    val rerank: Boolean get() = conditions.size > 1 || exclusions.isNotEmpty()
}

internal object QueryConditionParser {
    private val negationMarkers = listOf("而不是", "而非", "不要", "不是", "不含")
    private val separators = Regex("[\\s和与、,，]+")
    private val locativeSuffixes = listOf("旁边", "上", "中", "里", "下", "外", "内")
    private val attributePrefixes = listOf("黑白", "彩色", "红色", "绿色", "蓝色", "黄色", "白色", "黑色", "棕色", "紫色", "深色", "高大")
    private val keepPhrases = setOf("深色背景")
    private val compoundTerms = listOf("海边", "山间", "夜空", "蓝天", "森林", "海面", "城市", "夕阳", "草地",
        "水边", "花朵", "山峰", "树林", "站台", "尖顶", "落日", "剪影", "积雪", "河水")
    private const val MaxConditions = 4

    fun visualModifier(term: String) = term in compoundTerms || term in attributePrefixes || term in keepPhrases

    fun parse(text: String): QueryConditions {
        val cleaned = clean(text)
        if (cleaned.isEmpty() || cleaned.none { it.isLetterOrDigit() })
            return QueryConditions("", emptyList(), emptyList())
        val marker = negationMarkers
            .mapNotNull { token -> cleaned.indexOf(token).takeIf { it >= 0 }?.let { it to token } }
            .minByOrNull { it.first }
        val positiveText = if (marker == null) cleaned else clean(cleaned.substring(0, marker.first))
        val excludedText = if (marker == null) "" else cleaned.substring(marker.first + marker.second.length)
        val positive = positiveText
        val exclusions = if (excludedText.isBlank()) emptyList()
        else excludedText.split(separators).map(::clean).filter { it.isNotEmpty() }.distinct()
        val conditions = decompose(positive).distinct().take(MaxConditions)
        return QueryConditions(positive, conditions, exclusions)
    }

    private fun clean(text: String) = text.trim().replace(Regex("\\s+"), " ")

    private fun decompose(phrase: String): List<String> {
        val text = clean(phrase).trim('的', '，', ',', '。', '.', '？', '?', '！', '!')
        if (text.isEmpty()) return emptyList()
        val marker = text.indexOf('的')
        if (marker > 0 && marker < text.lastIndex) {
            val left = normalizeModifier(text.substring(0, marker))
            val right = text.substring(marker + 1)
            return decompose(left) + decompose(right)
        }
        val parts = text.split(separators).map(::clean).filter { it.isNotEmpty() }
        if (parts.size > 1) return parts.flatMap(::decompose)
        if (text in keepPhrases) return listOf(text)
        if (text.startsWith("带") && text.length > 1) return decompose(text.removePrefix("带"))
        val attribute = attributePrefixes.firstOrNull { text.startsWith(it) && text.length > it.length }
        if (attribute != null) return listOf(attribute) + decompose(text.removePrefix(attribute))
        val compound = splitCompound(text)
        if (compound != null) return compound
        return listOf(text)
    }

    private fun normalizeModifier(value: String): String {
        val text = clean(value)
        val suffix = locativeSuffixes.firstOrNull { text.endsWith(it) && text.length > it.length }
        return if (suffix == null) text else text.dropLast(suffix.length)
    }

    // 仅拆分完全由已知场景词组成的短语，例如“海边落日”，避免拆坏普通名词。
    private fun splitCompound(text: String): List<String>? {
        val result = mutableListOf<String>()
        var index = 0
        while (index < text.length) {
            val match = compoundTerms.filter { text.startsWith(it, index) }.maxByOrNull { it.length }
                ?: return null
            result += match
            index += match.length
        }
        return result.takeIf { it.size > 1 }
    }
}
