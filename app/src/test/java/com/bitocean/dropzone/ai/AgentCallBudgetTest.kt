// 以计数替代模型验证直接阅读、摘要复用、复杂任务和安全边界。
package com.bitocean.dropzone.ai

import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

class AgentCallBudgetTest {
    private val item = AgentEvidence(EvidenceRef("1","v1"),"标题：照片","相册",sourceKind="photo.album")

    private class Source(val photo: AgentEvidence) : AgentMemorySource {
        var reads = 0
        var granted = true
        override suspend fun search(query: AgentQuery, scope: AgentScope) = listOf(photo)
        override suspend fun isCurrent(ref: EvidenceRef, scope: AgentScope) = granted && ref == photo.ref
        override suspend fun read(ref: EvidenceRef, scope: AgentScope): AgentEvidence {
            reads++
            return photo.copy(text="正文：现场原始记录")
        }
    }

    private class Counter(val source: Source) : AgentDecisionModel {
        var decisions = 0
        var answers = 0
        var revoke = false
        var received = ""
        override suspend fun decide(context: AgentContext): AgentDecision = when (++decisions) {
            1 -> AgentDecision.Read(listOf(source.photo.ref))
            2 -> AgentDecision.Search(AgentQuery("第二个检索词"))
            else -> AgentDecision.Finish
        }
        override suspend fun compose(context: AgentContext): AgentAnswer {
            answers++
            received = context.evidence.single().text
            if (revoke) source.granted = false
            return AgentAnswer("请查看原图",listOf(source.photo.ref))
        }
    }

    private suspend fun execute(goal: String, model: Counter): AgentCheckpoint {
        val sessions = InMemoryAgentSessions()
        sessions.create("s",goal,AgentScope(setOf("1"),"scope"))
        return MemoryAgent(model,model.source,sessions,bootstrapSearch=true).run("s")
    }

    @Test fun exactOcrLookupSkipsDecisionAndVisualInference() = runTest {
        val model = Counter(Source(item.copy(text="OCR：体测分值表")))
        val result = execute("帮我找体测分值表的截图", model)
        assertEquals(AgentStatus.Completed, result.status)
        assertEquals(0,model.decisions)
        assertEquals(0,model.source.reads)
        assertEquals(1,model.answers)
        assertEquals(1,result.counters.tools)
    }

    @Test fun onlyPhotoIsReadOnceWithNoPlannerCall() = runTest {
        val model = Counter(Source(item))
        val result = execute("帮我找汽车的照片",model)
        assertEquals(AgentStatus.Completed,result.status)
        assertEquals(0,model.decisions)
        assertEquals(1,model.source.reads)
        assertEquals(1,model.answers)
        assertEquals(2,result.counters.tools)
    }

    @Test fun revocationDuringFastCompositionStillDiscardsAnswer() = runTest {
        val model = Counter(Source(item)).apply { revoke = true }
        val result = execute("找一下汽车",model)
        assertEquals(AgentStatus.Stale,result.status)
        assertNull(result.answer)
    }

    @Test fun planningKeepsModelLoopAndFullReadAcrossRepeatedHit() = runTest {
        val model = Counter(Source(item))
        val result = execute("结合资料规划旅行",model)
        assertEquals(AgentStatus.Completed,result.status)
        assertEquals(3,model.decisions)
        assertEquals("正文：现场原始记录",model.received)
    }

    @Test fun ambiguousCandidatesAndFollowupsKeepPlanner() {
        val seen = listOf(AgentObservation("search",listOf(item)))
        val other = item.copy(ref=EvidenceRef("2","v1"))
        assertNull(AgentRequestPolicy.directAction("找找汽车",listOf(item,other),seen))
        assertNull(AgentRequestPolicy.directAction("当前追问：找找汽车",listOf(item),seen))
        assertNull(AgentRequestPolicy.directAction("帮我汇总汽车",listOf(item),seen))
    }
}
