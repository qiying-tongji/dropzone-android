// 构造有字节上限的模型上下文；提供工具观察和已读状态，答案引用使用本轮专属编号映射。
package com.bitocean.dropzone.ai

import org.json.JSONArray
import org.json.JSONObject

internal data class AgentModelPrompt(val text: String, val evidence: List<AgentEvidence>,
    val citations: Map<String, EvidenceRef> = emptyMap())

internal object AgentModelPrompts {
    fun readRefs(context: AgentContext) = context.observations.filter { it.action == "read" }
        .flatMap { it.evidence }.map { it.ref }.toSet()

    fun decision(context: AgentContext, correction: String? = null) = build(context, false, correction != null, correction)
    fun answer(context: AgentContext, correction: Boolean = false) = build(context, true, correction)

    private fun build(context: AgentContext, answer: Boolean, correction: Boolean, errorCode: String? = null): AgentModelPrompt {
        val instruction = "只回答current_question；历史仅用于解释指代，不要回答旧问题。" + if (answer) {
            (if (correction) "上次输出格式或引用编号不合法，请重新生成。" else "") +
                "只依据 evidence 回答，事实与建议分开。找图须同图满足全部条件，不能拼接不同照片；未提及不等于不存在。" +
                "只概览最相关的少量资料，不必用完候选，不声称涵盖全部经历或仅凭食物照片断言用户吃过。" +
                "只输出JSON：{\"answer\":\"中文答案\",\"sources\":[\"E1\"]}。" +
                "sources仅用支持答案的evidence.id。证据不足输出{\"answer\":\"无法确认\",\"status\":\"insufficient\",\"sources\":[]}。\n"
        } else {
            (if (correction) "上次参数错误为$errorCode，请按字段类型重新调用。" else "") +
            "先检索和阅读资料。observations是已完成的工具结果；read_done=true表示已阅读，不要重复读。" +
                "普通查找先检索，无需指定时间。资料足够调用finish；仍不足则换词检索或ask_user。只调用一个工具，不加额外参数。" +
                "search_memories的query是字符串；不限来源/日期则省略source/date，日期仅YYYY-MM-DD。read_memories的ids是已知字符串编号，每次1条。\n"
        }
        val read = readRefs(context)
        // 已阅读/复核正文优先，其后按召回顺序；不再保留末尾低相关候选挤掉主要证据。
        val simple=!AgentRequestPolicy.planning(context.goal + context.messages.joinToString(" "))
        val evidence = context.evidence.sortedByDescending {
            if(it.ref in read)2 else if(simple && it.text.contains("AI视觉观察"))1 else 0
        }.take(if(answer && simple)3 else 6).toMutableList()
        var textBytes = if (answer) 600 else 400
        val json = JSONObject().put("goal", SearchDocumentBuilder.bound(context.goal, 500))
            .put("current_question",SearchDocumentBuilder.bound(
                if (context.goal.startsWith("当前追问：")) context.messages.lastOrNull() ?: context.goal
                else context.goal,400))
            .put("messages", JSONArray(context.messages.takeLast(2).map { SearchDocumentBuilder.bound(it, 120) }))
        while (true) {
            val citations = evidence.mapIndexed { index, item -> "E${index + 1}" to item.ref }.toMap()
            json.put("evidence", JSONArray(evidence.mapIndexed { index, item ->
                JSONObject().put("id", if (answer) "E${index + 1}" else item.ref.id)
                    .put("text", SearchDocumentBuilder.bound(item.text, textBytes))
                    .put("source_name", SearchDocumentBuilder.bound(item.source, 80))
                    .put("date", item.date.take(40)).put("read_done", item.ref in read)
            }))
            if (!answer) {
                val visible = evidence.map { it.ref }.toSet()
                json.put("observations", JSONArray(context.observations.takeLast(4).map { observation ->
                    JSONObject().put("tool", observation.action).put("ids", JSONArray(observation.evidence
                        .filter { it.ref in visible }.take(5).map { it.ref.id }))
                }))
            }
            val prompt = instruction + json.toString()
            if (prompt.toByteArray(Charsets.UTF_8).size <= 2200)
                return AgentModelPrompt(prompt, evidence.toList(), if (answer) citations else emptyMap())
            when {
                evidence.size > 1 -> evidence.removeAt(evidence.lastIndex)
                textBytes > 240 -> textBytes -= 120
                !answer && evidence.isNotEmpty() -> evidence.clear()
                else -> error("任务超过本地输入预算")
            }
        }
    }
}
