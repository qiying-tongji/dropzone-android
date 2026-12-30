// 只保存用户给出的主题和有限线索。检索词、当前问题、上一轮回答分别使用，避免递归拼接。
package com.bitocean.dropzone.ai

internal data class TurnContext(val topic: String, val period: String = "", val clues: List<String> = emptyList()) {
    companion object {
        private val time = Regex("""近[一二三四五六七八九十\d]+个?[天周月年]|上个月|这个月|上周|本周|这周|上月|本月|去年|今年|昨天|今天|前天|\d{4}-\d{2}-\d{2}""")
        private val pointer = Regex("^(?:第[一二三123]张|这些照片|那些照片|这张照片|那张照片|这些|那些|其中|这张|那张|它们|它|换成|改成|只看|只要|再找|还有|那)")
        private val filler = Regex("^(?:继续|更多|再多找一些|还有|然后|是哪天拍|什么时候拍|在哪里拍|在哪拍|哪天拍|怎么样)$")

        // 兼容旧检查点中重复嵌套的目标。新回合开始后只保留最初的用户主题。
        fun from(goal: String): TurnContext {
            val root = if (goal.startsWith("当前追问：")) goal.substringAfterLast("\n继续解决：") else goal
            val date = time.find(root)?.value.orEmpty()
            val topic = if (date.isBlank()) root else root.replaceFirst(Regex(Regex.escape(date)+"的?"),"").trim()
            return TurnContext(SearchDocumentBuilder.bound(topic,180),date)
        }
    }

    fun next(input: String): TurnContext {
        val value = input.trim().trimEnd('？','?','。','呢','吗')
        val date = time.find(value)?.value ?: period
        val clue = value.replace(pointer,"").replace(time,"").trim(' ','，',',','的')
            .removePrefix("有没有").takeUnless { it.isBlank() || filler.matches(it) }
        val keep = if (value.startsWith("换成") || value.startsWith("改成")) {
            if (clue != null) emptyList() else clues
        } else clues
        val updated = if (clue == null) keep else (keep + SearchDocumentBuilder.bound(clue,80)).distinct().takeLast(2)
        return copy(period = date, clues = updated)
    }

    fun query() = (listOf(period,topic) + clues).filter { it.isNotBlank() }.joinToString(" ")
    fun goal(input: String) = "当前追问：" + SearchDocumentBuilder.bound(input,160) + "\n检索主题与条件：" + query()
}
