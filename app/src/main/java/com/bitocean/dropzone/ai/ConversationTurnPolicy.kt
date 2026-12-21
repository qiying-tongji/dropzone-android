// 新的完整问题建立新目标；有明确指代的追问或对澄清的简短回答才继承任务。
package com.bitocean.dropzone.ai

internal object ConversationTurnPolicy {
    fun followup(text:String,waiting:Boolean=false):Boolean {
        val value=text.trim()
        if(Regex("^(这些|那些|这个|那个|其中|它们|它|那天|再多|更多|继续|还有呢|然后呢|换成|改成|按刚才|根据刚才)").containsMatchIn(value))return true
        return waiting && value.length<=40 && !Regex("[?？]|我(有|吃|拍|看|想|上周)|有没有|帮我找|我想找|哪些|照片吗").containsMatchIn(value)
    }
}
