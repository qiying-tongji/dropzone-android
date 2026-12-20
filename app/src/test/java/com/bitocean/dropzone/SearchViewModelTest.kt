// 使用受控调度器验证请求竞争、恢复和错误状态。
package com.bitocean.dropzone

import androidx.lifecycle.SavedStateHandle
import com.bitocean.dropzone.ai.AgentAnswer
import com.bitocean.dropzone.ai.AgentCheckpoint
import com.bitocean.dropzone.ai.AgentScope
import com.bitocean.dropzone.ai.AgentStatus
import com.bitocean.dropzone.ai.EvidenceRef
import java.time.LocalDate
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlinx.coroutines.test.*
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class SearchViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private val saved = SavedStateHandle()
    private var handler: suspend (SearchRequest) -> SearchResult = { result(it.text) }
    private val operations = object : SearchOperations {
        override suspend fun search(request: SearchRequest) = handler(request)
        override fun setVisualEnabled(enabled: Boolean) = Unit
    }
    private class FakeAssistant : SearchAssistant {
        var availableValue = true
        val checkpoints = mutableMapOf<String, AgentCheckpoint>()
        override fun available() = availableValue
        override fun checkpoint(sessionId: String) = checkpoints[sessionId]
        override suspend fun create(goal: String, scope: AgentScope): String {
            return "s1".also { checkpoints[it] = AgentCheckpoint() }
        }
        override suspend fun run(sessionId: String): AgentCheckpoint {
            val current = checkpoints.getValue(sessionId)
            val next = if (current.status != AgentStatus.WaitingUser || !current.question.isNullOrBlank())
                AgentCheckpoint(status = AgentStatus.WaitingUser, question = "要几天？")
            else AgentCheckpoint(status = AgentStatus.Completed,
                answer = AgentAnswer("已按条件整理路线", listOf(EvidenceRef("1", "r1"))))
            checkpoints[sessionId] = next
            return next
        }
        override suspend fun reply(sessionId: String, message: String) {
            checkpoints[sessionId] = checkpoints.getValue(sessionId)
                .copy(status = AgentStatus.WaitingUser, question = null)
        }
        override fun cancel(sessionId: String) = Unit
        override fun drop(sessionId: String) { checkpoints.remove(sessionId) }
    }
    private lateinit var model: SearchViewModel

    @Before fun setup() {
        Dispatchers.setMain(dispatcher)
        model = SearchViewModel(saved, operations, dispatcher)
    }
    @After fun cleanup() {
        model.deactivate()
        Dispatchers.resetMain()
    }

    private fun result(text: String) = SearchResult(
        listOf(Search.Match(memory(1, title = text), "标题：$text", 10)),
        emptyMap(), VisualSearchState()
    )

    @Test fun lateOldQueryNeverOverwritesNewQuery() = runTest(dispatcher) {
        val old = CompletableDeferred<Unit>()
        handler = {
            if (it.text == "旧查询") withContext(NonCancellable) { old.await() }
            result(it.text)
        }
        model.draft("旧查询")
        model.submit()
        model.activate()
        runCurrent()
        model.draft("新查询")
        model.submit()
        runCurrent()
        assertEquals("新查询", model.state.value.result!!.hits.single().item.title)
        old.complete(Unit)
        advanceUntilIdle()
        assertEquals("新查询", model.state.value.result!!.hits.single().item.title)
    }

    @Test fun failureAndRetryAreDifferentFromNoResults() = runTest(dispatcher) {
        handler = { throw IllegalStateException("数据库错误") }
        model.activate()
        advanceUntilIdle()
        assertEquals(SearchPhase.Error, model.state.value.phase)
        assertNull(model.state.value.result)
        handler = { SearchResult(emptyList(), emptyMap(), VisualSearchState()) }
        model.refresh()
        advanceUntilIdle()
        assertEquals(SearchPhase.Ready, model.state.value.phase)
        assertTrue(model.state.value.result!!.hits.isEmpty())
    }

    @Test fun dateOverridePersistsForTypeChangeButNotNewText() = runTest(dispatcher) {
        model.draft("昨天")
        model.submit()
        val date = LocalDate.of(2025, 12, 1)
        model.filters(date..date, "旅行")
        model.submit("photo")
        assertEquals(date..date, model.state.value.request.dates)
        model.draft("今天")
        model.submit()
        assertNull(model.state.value.request.dates)
        assertFalse(model.state.value.request.ignoreParsedDate)
    }

    @Test fun conditionsRestoreWithoutPersistingResults() = runTest(dispatcher) {
        model.draft("昨天")
        model.submit("photo")
        model.filters(null, "旅行")
        model.activate()
        advanceUntilIdle()
        val restored = SearchViewModel(saved, operations, dispatcher)
        assertEquals(model.state.value.request, restored.state.value.request)
        assertEquals("昨天", restored.state.value.draft)
        assertTrue(restored.state.value.request.ignoreParsedDate)
        assertNull(restored.state.value.result)
        restored.deactivate()
    }

    @Test fun stoppedPageDropsResultsAndRefreshesOnReturn() = runTest(dispatcher) {
        model.activate()
        advanceUntilIdle()
        model.deactivate()
        assertNull(model.state.value.result)
        handler = { result("更新后的资料") }
        model.activate()
        advanceUntilIdle()
        assertEquals("更新后的资料", model.state.value.result!!.hits.single().item.title)
    }

    @Test fun openingDeletedHitDoesNotNavigate() = runTest(dispatcher) {
        model.activate()
        advanceUntilIdle()
        handler = { SearchResult(emptyList(), emptyMap(), VisualSearchState()) }
        var opened = false
        model.open(1, false) { _, _ -> opened = true }
        advanceUntilIdle()
        assertFalse(opened)
        assertNotNull(model.state.value.message)
        assertTrue(model.state.value.result!!.hits.isEmpty())
    }

    @Test fun navigationFromCancelledOldReadIsDiscarded() = runTest(dispatcher) {
        val old = CompletableDeferred<Unit>()
        model.activate()
        advanceUntilIdle()
        handler = {
            withContext(NonCancellable) { old.await() }
            result("旧内容")
        }
        var opened = false
        model.open(1, false) { _, _ -> opened = true }
        runCurrent()
        model.deactivate()
        old.complete(Unit)
        advanceUntilIdle()
        assertFalse(opened)
        assertNull(model.state.value.result)
    }

    @Test fun activeSearchRefreshesAfterRepositoryNotification() = runTest(dispatcher) {
        val changes=kotlinx.coroutines.flow.MutableStateFlow(0L)
        val reactive=SearchViewModel(SavedStateHandle(),operations,dispatcher,changes)
        reactive.activate()
        advanceUntilIdle()
        handler={result("识别完成后的文字")}
        changes.value++
        advanceUntilIdle()
        assertEquals("识别完成后的文字",reactive.state.value.result!!.hits.single().item.title)
        reactive.deactivate()
    }

    @Test fun assistantSessionSurvivesViewModelRecreateWithinProcess() = runTest(dispatcher) {
        val assistant = FakeAssistant()
        val localSaved = SavedStateHandle()
        val withAssistant = SearchViewModel(localSaved, operations, dispatcher, assistant = assistant)
        withAssistant.draft("日本")
        withAssistant.submit()
        withAssistant.activate()
        advanceUntilIdle()
        withAssistant.assistantStart()
        advanceUntilIdle()
        assertEquals("AI 追问：要几天？", withAssistant.state.value.assistant.prompt)
        val restored = SearchViewModel(localSaved, operations, dispatcher, assistant = assistant)
        assertEquals(withAssistant.state.value.assistant.sessionId, restored.state.value.assistant.sessionId)
        assertEquals("AI 追问：要几天？", restored.state.value.assistant.prompt)
        withAssistant.deactivate()
        restored.deactivate()
    }

    @Test fun assistantReplyContinuesExistingSession() = runTest(dispatcher) {
        val assistant = FakeAssistant()
        val withAssistant = SearchViewModel(SavedStateHandle(), operations, dispatcher, assistant = assistant)
        withAssistant.draft("日本")
        withAssistant.submit()
        withAssistant.activate()
        advanceUntilIdle()
        withAssistant.assistantStart()
        advanceUntilIdle()
        withAssistant.assistantReply("五天，预算五千")
        advanceUntilIdle()
        assertEquals("已按条件整理路线", withAssistant.state.value.assistant.answer)
        assertEquals(listOf(1L), withAssistant.state.value.assistant.sources)
        withAssistant.deactivate()
    }
}
