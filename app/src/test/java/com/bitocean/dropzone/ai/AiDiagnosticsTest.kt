// 回归故障阶段、隐私元数据和终态保留，不依赖模型权重。
package com.bitocean.dropzone.ai

import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class AiDiagnosticsTest {
    @Test fun failureKeepsStageButNeverRecordsPrivateErrorMessage() = runBlocking {
        val secret="PRIVATE_FIXTURE_DO_NOT_LOG"
        try { AiDiagnostics.trace<Unit>("test.parse") { throw IllegalArgumentException(secret) };fail() }
        catch(error:AiStageException) {
            assertEquals("test.parse",error.failure.stage)
            assertEquals("IllegalArgumentException",error.failure.type)
            assertFalse(AiDiagnostics.snapshot().any { it.toString().contains(secret) })
        }
    }
    @Test fun agentFailureSurvivesPageExitCancellation() = runBlocking {
        val sessions=InMemoryAgentSessions()
        sessions.create("s","合成测试",AgentScope(emptySet(),"r"))
        val model=object:AgentDecisionModel {
            override suspend fun decide(context:AgentContext):AgentDecision = throw IllegalArgumentException("private")
            override suspend fun compose(context:AgentContext):AgentAnswer = error("不应执行")
        }
        val source=object:AgentMemorySource {
            override suspend fun search(query:AgentQuery,scope:AgentScope)=emptyList<AgentEvidence>()
            override suspend fun read(ref:EvidenceRef,scope:AgentScope):AgentEvidence?=null
            override suspend fun isCurrent(ref:EvidenceRef,scope:AgentScope)=false
        }
        val result=MemoryAgent(model,source,sessions).run("s")
        sessions.cancel("s")
        assertEquals(result,sessions.get("s").checkpoint)
        assertEquals("agent.decide",result.failure!!.stage)
        assertEquals(AgentStatus.Failed,result.status)
    }
    @Test fun changedReadRemainsEvidenceChangedRatherThanModelFailure() = runBlocking {
        val evidence=AgentEvidence(EvidenceRef("synthetic","v1"),"合成资料","测试")
        val sessions=InMemoryAgentSessions()
        sessions.create("s","合成测试",AgentScope(setOf(evidence.ref.id),"r"))
        var decisions=0
        val model=object:AgentDecisionModel {
            override suspend fun decide(context:AgentContext):AgentDecision =
                if(decisions++==0) AgentDecision.Search(AgentQuery("合成")) else AgentDecision.Read(listOf(evidence.ref))
            override suspend fun compose(context:AgentContext):AgentAnswer = error("不应执行")
        }
        val source=object:AgentMemorySource {
            override suspend fun search(query:AgentQuery,scope:AgentScope)=listOf(evidence)
            override suspend fun read(ref:EvidenceRef,scope:AgentScope)=evidence.copy(ref=ref.copy(revision="v2"))
            override suspend fun isCurrent(ref:EvidenceRef,scope:AgentScope)=true
        }
        val result=MemoryAgent(model,source,sessions).run("s")
        assertEquals(AgentStatus.Stale,result.status)
        assertEquals(AgentStop.EvidenceChanged,result.stop)
        assertNull(result.failure)
    }
}
