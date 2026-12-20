// 验证独立对话的追问、取消、引用撤销和云端迟到结果，不依赖真实模型。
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
        override suspend fun restore(id: String?) = ConversationThread(null, emptyList())
        override suspend fun submit(id: String?, text: String) = id ?: "thread"
        override suspend fun run(id: String): AgentCheckpoint {
            runs++; waiting?.await()
            return AgentCheckpoint(status = AgentStatus.Completed,
                answer = AgentAnswer("本机回答", listOf(ref)))
        }
        override suspend fun save(thread: ConversationThread) = Unit
        override suspend fun valid(refs: List<EvidenceRef>) = valid
        override fun cancel(id: String) { cancelled++ }
        override suspend fun remove(id: String) = Unit
    }
    private lateinit var model: AgentConversationViewModel
    @Before fun setup() { Dispatchers.setMain(dispatcher); model = AgentConversationViewModel(SavedStateHandle(),backend,dispatcher) }
    @After fun cleanup() { model.stop(); Dispatchers.resetMain() }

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
        assertTrue(model.state.value.lines.all { it.user })
        assertTrue(model.state.value.message!!.contains("旧回答已移除"))
    }

    @Test fun newConversationDiscardsLateCloudResult() = runTest(dispatcher) {
        advanceUntilIdle(); model.draft("日本攻略"); model.send(); advanceUntilIdle()
        val token = model.beginCloud()
        model.newThread()
        model.appendCloud(CloudAnswer("旧云端回答",listOf(ref)),"thread",token)
        advanceUntilIdle()
        assertTrue(model.state.value.lines.isEmpty())
        assertFalse(model.state.value.cloudRunning)
    }
}
