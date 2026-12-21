// 验证新问题与指代追问的分离，防止美食目标污染后续合影/小动物问题。
package com.bitocean.dropzone.ai
import org.junit.Assert.*
import org.junit.Test
class ConversationTurnPolicyTest {
    @Test fun independentQuestionsNeverInheritTheOriginalGoal() {
        listOf("我吃过的美食","我上周有和朋友的合影吗","我有拍过小动物的照片吗").forEach {
            assertFalse(ConversationTurnPolicy.followup(it))
            assertFalse(ConversationTurnPolicy.followup(it,true))
        }
    }
    @Test fun referentialFollowupsAndClarificationRepliesKeepContext() {
        listOf("这些照片是哪天拍的","其中有没有猫","再多找一些").forEach { assertTrue(ConversationTurnPolicy.followup(it)) }
        assertTrue(ConversationTurnPolicy.followup("上周，在公园",true))
        assertFalse(ConversationTurnPolicy.followup("上周，在公园",false))
    }
}
