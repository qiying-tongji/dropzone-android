// 验证多轮问题的检索条件、窗口边界和来源隔离。
package com.bitocean.dropzone.ai

import org.junit.Assert.*
import org.junit.Test
import kotlinx.coroutines.test.runTest

class TurnContextTest {
    @Test fun periodReplacesInsteadOfAccumulating() {
        val turn = TurnContext.from("上周的合影").next("只看公园").next("那本周呢？")
        assertEquals("本周",turn.period)
        assertEquals(listOf("公园"),turn.clues)
        assertFalse(turn.query().contains("上周"))
        assertFalse(turn.query().contains("追问"))
        assertEquals(listOf("海边"), turn.next("改成海边").clues)
    }

    @Test fun legacyGoalAndLongConversationStayBounded() {
        var turn = TurnContext.from("当前追问：这些呢\n继续解决：当前追问：那天\n继续解决：美食")
        repeat(20) { turn = turn.next("只看地点$it") }
        assertEquals("美食",turn.topic)
        assertEquals(listOf("地点18","地点19"),turn.clues)
        assertTrue(turn.query().toByteArray().size<=400)
        assertFalse(ConversationTurnPolicy.followup("小动物照片",true))
        assertTrue(ConversationTurnPolicy.followup("那本周呢？"))
    }

    @Test fun revokedPictureDoesNotShiftOrdinalsOrExpandScope() {
        val topic = TurnContext.from("合影")
        assertEquals(topic,topic.next("第二张在哪里拍的？"))
        val refs = listOf(EvidenceRef("1","a"),EvidenceRef("2","b"))
        val scope = AgentScope(setOf("2","3"),"rev")
        fun ids(goal:String) = ConversationTurnPolicy.scopeFor(goal,scope,refs,refs.drop(1)).ids
        assertTrue(ids("第一张在哪里拍的").isEmpty())
        assertEquals(setOf("2"),ids("第二张在哪里拍的"))
        assertEquals(setOf("2"),ids("其中有没有猫"))
        assertEquals(scope.ids,ids("再多找一些"))
    }

    @Test fun freshSearchUsesTopicWithoutPreviousAssistantText() = runTest {
        val sessions = InMemoryAgentSessions()
        val scope = AgentScope(setOf("1"),"r")
        sessions.create("s","上周的合影",scope)
        val token = sessions.begin("s").first
        sessions.publish(token,AgentCheckpoint(status=AgentStatus.Completed))
        sessions.follow(sessions.get("s"),"那本周呢",scope,"上次回答")
        assertFalse(sessions.publish(token,AgentCheckpoint()))
        val queries = mutableListOf<String>()
        val source = object: AgentMemorySource {
            override suspend fun search(query:AgentQuery,scope:AgentScope):List<AgentEvidence> {
                queries += query.text
                return emptyList()
            }
            override suspend fun read(ref:EvidenceRef,scope:AgentScope) = null
            override suspend fun isCurrent(ref:EvidenceRef,scope:AgentScope) = false
        }
        val model = object: AgentDecisionModel {
            override suspend fun decide(context:AgentContext) = AgentDecision.Finish
            override suspend fun compose(context:AgentContext):AgentAnswer = error("空证据")
        }
        MemoryAgent(model,source,sessions,bootstrapSearch=true).run("s")
        assertEquals(listOf("本周 合影"),queries)
        sessions.follow(sessions.get("s"),"第二张在哪里拍的",AgentScope(emptySet(),"r2"),"")
        val stopped = MemoryAgent(model,source,sessions,bootstrapSearch=true).run("s")
        assertEquals(AgentStatus.WaitingUser,stopped.status)
        assertEquals(0,stopped.counters.decisions)
        assertEquals(1,queries.size)
    }
}
