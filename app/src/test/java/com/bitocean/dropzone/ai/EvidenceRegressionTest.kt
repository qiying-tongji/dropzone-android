// 从历史反例提取条件，使用合成描述和虚构号码验证证据边界，不依赖图库和模型。
package com.bitocean.dropzone.ai

import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

class EvidenceRegressionTest {
    private fun item(id: String, text: String) = AgentEvidence(EvidenceRef(id,"1"),
        "AI视觉观察（未经核实）：$text", "照片", sourceKind = "photo.album")
    private fun context(goal: String, vararg items: AgentEvidence) =
        AgentContext(goal, emptyList(), emptyList(), items.toList())

    @Test fun uncertainAndContradictoryEvidenceCannotPass() {
        val ok = item("1","鸟站在湖边")
        val candidates = context("水边的鸟", ok, item("2","水边似乎有鸟"),
            item("3","水边有鸟。实际没有鸟"), item("4","水边有鸟\n正文：鸟不在水边"))
        assertEquals(listOf(ok),VisualEvidencePolicy.forAnswer(candidates).evidence)
        assertTrue(VisualEvidencePolicy.forAnswer(context("黑白照片中的人物",
            item("5","黑白风景。彩色人物"))).evidence.isEmpty())
    }

    @Test fun missingExclusionIsUnknown() {
        val ok = item("1","一只狗，未见猫")
        val input = context("狗而不是猫", ok, item("2","狗在草地上"),
            item("3","狗。可能没有猫"), item("4","狗，没有猫。还有猫"))
        assertEquals(listOf(ok),VisualEvidencePolicy.forAnswer(input).evidence)
    }

    @Test fun factsMustMatchCitedEvidenceOnly() {
        val a = item("1","营业时间：09：00-17:30，电话 010-00000000")
        val b = item("2","18:00，电话 138 0000 0000")
        val input = context("营业时间和电话",a,b)
        fun check(text: String) = AnswerEvidencePolicy.supports(input,AgentAnswer(text,listOf(a.ref)))
        assertTrue(check("9:00-17:30，01000000000"))
        assertFalse(check("9:00-18:00"))
        assertFalse(check("关门时间：18:00"))
        assertFalse(check("电话 13800000000"))
        assertTrue(AnswerEvidencePolicy.supports(input,AgentAnswer("138-0000-0000",listOf(b.ref))))
        assertTrue(AnswerEvidencePolicy.supports(input.copy(goal="规划行程"),AgentAnswer("10:30出发",listOf(a.ref))))
    }

    @Test fun inventedPhoneWithValidRefTriggersClarification() = runTest {
        val a = item("1","维修店电话 13800000000")
        val sessions = InMemoryAgentSessions()
        sessions.create("s","维修店电话",AgentScope(setOf("1"),"r"))
        val model = object : AgentDecisionModel {
            override suspend fun decide(context: AgentContext) = AgentDecision.Finish
            override suspend fun compose(context: AgentContext) = AgentAnswer("13800000001",listOf(a.ref))
        }
        val source = object : AgentMemorySource {
            override suspend fun search(query: AgentQuery, scope: AgentScope) = listOf(a)
            override suspend fun read(ref: EvidenceRef, scope: AgentScope) = a
            override suspend fun isCurrent(ref: EvidenceRef, scope: AgentScope) = true
        }
        val result = MemoryAgent(model,source,sessions,bootstrapSearch=true).run("s")
        assertEquals(AgentStatus.WaitingUser,result.status)
        assertEquals(1,result.counters.compose)
        assertNull(result.answer)
        assertFalse(result.question.orEmpty().contains("13800000001"))
    }
}
