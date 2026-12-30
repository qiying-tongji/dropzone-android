// 对短句找图任务收窄可引用证据；不把相似度或跨图片的词语拼接当成完整匹配。
package com.bitocean.dropzone.ai

internal object VisualEvidencePolicy {
    private val prefix = Regex("^(?:请|帮我|给我|我想|看看|找一下|找找|找出|找|有没有|我有|我|拍过|拍的|一张|一些)+")
    private val suffix = Regex("(?:的照片|的图片|的相片|吗|呢|[？?。！!])+$")
    private val photoTask = Regex("照片|图片|相片|拍过|拍的")
    private val fields = setOf("AI视觉观察（未经核实）", "正文", "标题")
    private val clause = Regex("[。！？；;]")
    private val negation = Regex("(?:没有|并非|不是|不在|未见|无|不含)(?:任何|看到|在|出现)?(?:一只|一条|一张|任何)?$")
    private val alternatives = mapOf(
        "水边" to listOf("湖边","河边","岸边","海边","水岸","湖畔","河畔","池边"),
        "花朵" to listOf("花瓣","花上","花丛"),
        "黑白" to listOf("灰度","单色照片"),
        "人物" to listOf("人像","男人","女人","男子","女子","男孩","女孩","行人","老人","小孩")
    )
    private val uncertain = Regex("无法确认|无法判断|看不清|不确定|疑似|可能|似乎|也许|好像")
    private val excludedTask = Regex("或者|还是|分别|以及|截图|文字|日记|记录|推荐|总结|几次|多少|[或、]")

    /** 仅处理明确的视觉组合和排除短句，长任务、追问和单对象保留原有推理路径。 */
    fun forAnswer(context: AgentContext): AgentContext {
        val goal = context.goal.trim()
        if (goal.length > 48 || goal.startsWith("当前追问：") || AgentRequestPolicy.planning(goal) || excludedTask.containsMatchIn(goal))
            return context
        val phrase = goal.replace(prefix, "").replace(suffix, "")
        val parsed = QueryConditionParser.parse(phrase)
        val required = parsed.conditions.filterNot { it in setOf("照片","图片","相片") }
        val visual = required.size >= 2 && QueryConditionParser.visualModifier(required.first())
        if ((!visual && parsed.exclusions.isEmpty()) || required.isEmpty()) return context
        if (required.any { it.length > 8 }) return context
        if (!photoTask.containsMatchIn(goal) && context.evidence.any { !it.sourceKind.startsWith("photo.") })
            return context

        val matches = context.evidence.filter { item ->
            if (!item.sourceKind.startsWith("photo.")) return@filter false
            // 只接受视觉描述或用户写的标题和正文。OCR 和散列标签无法证明画面关系。
            val descriptions = item.text.lineSequence().filter { it.substringBefore('：') in fields }
                .map { it.substringAfter('：', "") }.toList()
            val sentences = descriptions.flatMap { it.split(clause) }
            val supported = sentences.any { sentence ->
                !uncertain.containsMatchIn(sentence) && required.all { supported(it, sentence) }
            }
            // 同图跨字段出现明确反证时保守处理。排除条件需要明确否定，描述漏写不能证明不存在。
            supported && required.none { term ->
                sentences.any { sentence -> signs(term, sentence).any { it } }
            } && parsed.exclusions.all { term ->
                sentences.none { sentence -> signs(term, sentence).any { !it } } &&
                    sentences.any { sentence -> !uncertain.containsMatchIn(sentence) && signs(term, sentence).any { it } }
            }
        }
        // 后续的模型输入和来源校验共用同一份筛选结果。
        return context.copy(evidence = matches)
    }

    private fun supported(term: String, text: String): Boolean {
        val negatives = signs(term, text)
        return negatives.isNotEmpty() && negatives.none { it }
    }

    private fun signs(term: String, text: String) =
        (listOf(term) + alternatives[term].orEmpty()).flatMap { mentions(it, text) }

    // 每次出现分别检查前面的否定词，避免把一个否定词扩展到整段描述。
    private fun mentions(term: String, text: String): List<Boolean> {
        if (term.isBlank()) return emptyList()
        val result = mutableListOf<Boolean>()
        var start = text.indexOf(term, ignoreCase = true)
        while (start >= 0) {
            result += negation.containsMatchIn(text.substring((start - 12).coerceAtLeast(0), start))
            start = text.indexOf(term, start + term.length, ignoreCase = true)
        }
        return result
    }
}
