// 新的完整问题建立新目标；有明确指代的追问或对澄清的简短回答才继承任务。
package com.bitocean.dropzone.ai

internal object ConversationTurnPolicy {
    // 指定第几张时先按原顺序定位，再核对授权和版本，防止撤权后顺位变化。
    fun scopeFor(text: String, scope: AgentScope, refs: List<EvidenceRef>, current: List<EvidenceRef>): AgentScope {
        if (!referencesSelection(text)) return scope
        val ordinal = Regex("^第([一二三123])张").find(text.trim())?.groupValues?.get(1)
        val selected = if (ordinal == null) refs else listOfNotNull(refs.getOrNull("一二三123".indexOf(ordinal)%3))
        return AgentScope(selected.filter { it in current && it.id in scope.ids }.map { it.id }.toSet(), scope.revision)
    }

    fun referencesSelection(text: String) = Regex("^(?:其中|这些|那些|这张|那张|它们|第[一二三123]张)").containsMatchIn(text.trim())

    fun followup(text:String,waiting:Boolean=false):Boolean {
        val value=text.trim()
        if (value.startsWith("换个话题") || value.startsWith("重新搜索")) return false
        if (referencesSelection(value) || Regex("^(只看|只要|再找一些|那.+呢[？?]?$)").containsMatchIn(value)) return true
        if(Regex("^(这些|那些|这个|那个|其中|它们|它|那天|再多|更多|继续|还有呢|然后呢|换成|改成|按刚才|根据刚才)").containsMatchIn(value))return true
        return waiting && value.length<=40 &&
            !Regex("[?？]|我(有|吃|拍|看|想|上周)|有没有|帮我找|我想找|哪些|照片|图片|截图|合影|^找|^搜索").containsMatchIn(value)
    }
}
