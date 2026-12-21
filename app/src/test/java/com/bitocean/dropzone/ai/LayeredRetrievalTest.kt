// 验证动态候选、已有描述快速路径和应用级任务跨页面共享；不需要真实资料或模型。
package com.bitocean.dropzone.ai

import androidx.lifecycle.SavedStateHandle
import kotlinx.coroutines.*
import kotlinx.coroutines.test.*
import org.junit.Assert.*
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class LayeredRetrievalTest {
    @Test fun emptyBootstrapSearchAsksForCluesWithoutInventingAnAnswer()=runTest {
        var searches=0
        val source=object:AgentMemorySource {
            override suspend fun search(query:AgentQuery,scope:AgentScope):List<AgentEvidence> { searches++;return emptyList() }
            override suspend fun read(ref:EvidenceRef,scope:AgentScope):AgentEvidence?=error("没有资料可读")
            override suspend fun isCurrent(ref:EvidenceRef,scope:AgentScope)=true
        }
        val model=object:AgentDecisionModel {
            override suspend fun decide(context:AgentContext)=AgentDecision.Search(AgentQuery("合影 $searches"))
            override suspend fun compose(context:AgentContext):AgentAnswer=error("无证据不编造回答")
        }
        val sessions=InMemoryAgentSessions().apply { create("empty","我上周有和朋友的合影吗",AgentScope(emptySet(),"r")) }
        val result=MemoryAgent(model,source,sessions,bootstrapSearch=true).run("empty")
        assertEquals(AgentStatus.WaitingUser,result.status)
        assertEquals(AgentStop.AskedUser,result.stop)
        assertTrue(result.question.orEmpty().contains("没有找到"))
        assertTrue(searches in 1..3)
        assertNull(result.answer)
    }
    @Test fun weakCandidatesDropOutAndIdenticalImagesDoNotFillTheQuota() {
        val selected=CandidatePolicy.select(listOf(ScoredCandidate(1,0.95,"same"),ScoredCandidate(2,0.94,"same"),
            ScoredCandidate(3,0.90,"other"),ScoredCandidate(4,0.70,"weak"),ScoredCandidate(5,Double.NaN)))
        assertEquals(listOf(1L,3L),selected)
        assertTrue(CandidatePolicy.select(listOf(ScoredCandidate(1,0.5))).isEmpty())
        assertEquals(12,CandidatePolicy.select((1..100).map { ScoredCandidate(it.toLong(),0.9) }).size)
    }
    @Test fun cachedCaptionAllowsLookupWithoutAnotherPlanningOrVisualCall()=runTest {
        val item=AgentEvidence(EvidenceRef("1","v1"),"AI视觉观察：一碗面条","照片",sourceKind="photo.album")
        val source=object:AgentMemorySource {
            override suspend fun search(query:AgentQuery,scope:AgentScope)=listOf(item)
            override suspend fun read(ref:EvidenceRef,scope:AgentScope):AgentEvidence?=error("缓存概览不应重复看图")
            override suspend fun isCurrent(ref:EvidenceRef,scope:AgentScope)=ref==item.ref
        }
        val model=object:AgentDecisionModel {
            override suspend fun decide(context:AgentContext):AgentDecision=error("简单检索无须额外规划")
            override suspend fun compose(context:AgentContext)=AgentAnswer("照片中有面条，不能确认是否吃过。",listOf(item.ref))
        }
        val sessions=InMemoryAgentSessions().apply { create("s","我吃过的美食",AgentScope(setOf("1"),"r")) }
        val result=MemoryAgent(model,source,sessions,bootstrapSearch=true).run("s")
        assertEquals(AgentStatus.Completed,result.status)
        assertEquals(1,result.counters.tools)
        assertFalse(AgentRequestPolicy.canSummarize("结合聊天规划日本行程",listOf(item),emptyList()))
    }
    @Test fun twoPageModelsShareOneJobAndAnExplicitStopStillCancelsIt()=runTest {
        val dispatcher=StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        val wait=CompletableDeferred<Unit>()
        var runs=0;var cancelled=0
        val backend=object:ConversationBackend {
            override suspend fun restore(id:String?)=ConversationThread(null,emptyList())
            override suspend fun submit(id:String?,text:String)="s"
            override suspend fun run(id:String):AgentCheckpoint { runs++;wait.await();return AgentCheckpoint(status=AgentStatus.Completed,answer=AgentAnswer("合成回答",emptyList())) }
            override suspend fun save(thread:ConversationThread)=Unit
            override suspend fun valid(refs:List<EvidenceRef>)=true
            override fun cancel(id:String) { cancelled++ }
            override suspend fun remove(id:String)=Unit
        }
        val task=AgentConversationTask(SavedStateHandle(),backend,dispatcher,scope=backgroundScope)
        try {
            val first=AgentConversationViewModel(SavedStateHandle(),backend,dispatcher,shared=task)
            runCurrent();first.draft("测试");first.send();runCurrent()
            first.hide()
            val second=AgentConversationViewModel(SavedStateHandle(),backend,dispatcher,shared=task)
            assertTrue(second.state.value.running)
            assertEquals(1,runs)
            second.stop();wait.complete(Unit);runCurrent()
            assertFalse(first.state.value.running)
            assertEquals(1,cancelled)
        } finally { task.stop();Dispatchers.resetMain() }
    }
}
