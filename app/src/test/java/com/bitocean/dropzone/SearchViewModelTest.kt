// 使用受控调度器验证请求竞争、恢复和错误状态。
package com.bitocean.dropzone

import androidx.lifecycle.SavedStateHandle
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
}
