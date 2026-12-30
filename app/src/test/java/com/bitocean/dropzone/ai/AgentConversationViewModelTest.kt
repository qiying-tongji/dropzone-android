// 验证独立对话的追问、取消、引用撤销，不依赖真实模型。
package com.bitocean.dropzone.ai

import androidx.lifecycle.SavedStateHandle
import kotlinx.coroutines.*
import kotlinx.coroutines.test.*
import org.junit.*
import org.junit.Assert.*

@OptIn(ExperimentalCoroutinesApi::class)
class AgentConversationViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private val ref = EvidenceRef("1", "r1")
    private val backend = object : ConversationBackend {
        var runs = 0
        var valid = true
        var cancelled = 0
        var waiting: CompletableDeferred<Unit>? = null
        var failed=false
        var gate:CompletableDeferred<Unit>?=null
        var sourceRef=ref
        val invalidIds=mutableSetOf<String>()
        override suspend fun runWithProgress(id:String, progress:suspend (AgentProgress)->Unit):AgentCheckpoint {
            progress(AgentProgress(AgentStep.Searching))
            progress(AgentProgress(AgentStep.Found,1))
            return run(id)
        }
        override suspend fun restore(id: String?) = ConversationThread(null, emptyList())
        override suspend fun submit(id: String?, text: String) = id ?: "thread"
        override suspend fun run(id: String): AgentCheckpoint {
            runs++; waiting?.await()
            if(failed) return AgentCheckpoint(status=AgentStatus.Failed,stop=AgentStop.ModelFailure,
                evidence=listOf(AgentEvidence(ref,"合成资料","测试")))
            return AgentCheckpoint(status = AgentStatus.Completed,
                answer = AgentAnswer("本机回答", listOf(sourceRef)))
        }
        var savedThread: ConversationThread? = null
        override suspend fun save(thread: ConversationThread) { savedThread = thread }
        override suspend fun valid(refs: List<EvidenceRef>):Boolean { gate?.await();return valid && refs.none { it.id in invalidIds } }
        override fun cancel(id: String) { cancelled++ }
        override suspend fun remove(id: String) = Unit
    }
    private lateinit var model: AgentConversationViewModel
    @Before fun setup() { Dispatchers.setMain(dispatcher); model = AgentConversationViewModel(SavedStateHandle(),backend,dispatcher) }
    @After fun cleanup() { model.stop(); Dispatchers.resetMain() }

    @Test fun revokedBeforePublicationHidesContentAndSourcesInSavedThread() = runTest(dispatcher) {
        advanceUntilIdle()
        backend.gate = CompletableDeferred()
        model.draft("查看照片"); model.send(); runCurrent()
        assertEquals(1,backend.runs)
        backend.valid = false
        backend.gate!!.complete(Unit)
        advanceUntilIdle()
        val line = model.state.value.lines.last()
        assertTrue(line.text.contains("不可访问"))
        assertTrue(line.sources.isEmpty() && line.candidates.isEmpty())
        assertEquals(line,backend.savedThread!!.lines.last())
    }

    @Test fun followupKeepsChatAndUsesSameThread() = runTest(dispatcher) {
        advanceUntilIdle()
        model.draft("日本攻略"); model.send(); advanceUntilIdle()
        model.draft("安排五天"); model.send(); advanceUntilIdle()
        assertEquals("thread", model.state.value.id)
        assertEquals(4, model.state.value.lines.size)
        assertEquals(2, backend.runs)
        assertEquals("", model.state.value.draft)
    }

    @Test fun cancellationNeverPublishesLateAnswer() = runTest(dispatcher) {
        advanceUntilIdle(); backend.waiting = CompletableDeferred()
        model.draft("日本攻略"); model.send(); runCurrent()
        model.stop(); backend.waiting!!.complete(Unit); advanceUntilIdle()
        assertFalse(model.state.value.running)
        assertTrue(model.state.value.lines.all { it.user })
    }

    @Test fun revocationRemovesDerivedAnswer() = runTest(dispatcher) {
        advanceUntilIdle(); model.draft("日本攻略"); model.send(); advanceUntilIdle()
        backend.valid = false; model.revalidate(); advanceUntilIdle()
        assertTrue(model.state.value.lines.last().sources.isEmpty())
        assertTrue(model.state.value.lines.last().text.contains("资料已变化"))
    }

    @Test fun progressArrivesWhileGenerationIsStillWaiting() = runTest(dispatcher) {
        advanceUntilIdle(); backend.waiting=CompletableDeferred()
        model.draft("我吃过的美食");model.send();runCurrent()
        assertTrue(model.state.value.running)
        assertEquals(AgentProgress(AgentStep.Found,1),model.state.value.progress.last())
        assertTrue(model.state.value.lines.all { it.user })
        model.stop();backend.waiting!!.complete(Unit);advanceUntilIdle()
        assertTrue(model.state.value.lines.all { it.user })
    }
    @Test fun validationKeepsAnswersVisibleAndOnlyReplacesTheAffectedMessage()=runTest(dispatcher) {
        advanceUntilIdle();model.draft("一");model.send();advanceUntilIdle()
        backend.sourceRef=EvidenceRef("2","r2");model.draft("二");model.send();advanceUntilIdle()
        val before=model.state.value.lines
        backend.gate=CompletableDeferred();backend.invalidIds.add("1")
        model.revalidate();runCurrent()
        assertEquals(before,model.state.value.lines)
        backend.gate!!.complete(Unit);advanceUntilIdle()
        assertEquals(before.map { it.key },model.state.value.lines.map { it.key })
        assertTrue(model.state.value.lines[1].sources.isEmpty())
        assertEquals(before.last(),model.state.value.lines.last())
    }
    @Test fun failedCompositionKeepsOnlyStillAuthorizedCandidateLinks() = runTest(dispatcher) {
        advanceUntilIdle();backend.failed=true
        model.draft("美食");model.send();advanceUntilIdle()
        assertTrue(model.state.value.lines.last().sources.isEmpty())
        assertEquals(listOf(ref),model.state.value.lines.last().candidates)
        backend.valid=false
        model.draft("继续");model.send();advanceUntilIdle()
        assertTrue(model.state.value.lines.last().candidates.isEmpty())
    }

}
