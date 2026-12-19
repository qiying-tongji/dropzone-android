// 管理搜索条件和任务生命周期；只发布最新请求的结果，不持有视图。
package com.bitocean.dropzone

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import java.time.LocalDate
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal enum class SearchPhase { Loading, Ready, Error }

internal data class SearchUiState(
    val request: SearchRequest,
    val draft: String,
    val phase: SearchPhase = SearchPhase.Loading,
    val result: SearchResult? = null,
    val message: String? = null,
    val shown: Int = 30,
    val offset: Int = 0
)

@OptIn(kotlinx.coroutines.FlowPreview::class)
internal class SearchViewModel(
    private val saved: SavedStateHandle,
    private val service: SearchOperations,
    private val dispatcher: CoroutineDispatcher = Dispatchers.IO,
    changes: kotlinx.coroutines.flow.Flow<Long> = kotlinx.coroutines.flow.emptyFlow()
) : ViewModel() {
    private fun restoredDate(key: String) = saved.get<String>(key)?.let(LocalDate::parse)
    private val restoredFrom = restoredDate("from")
    private val restoredTo = restoredDate("to")
    private val initialRequest = SearchRequest(
        saved["text"] ?: "", saved["kind"], saved["tag"] ?: "",
        if (restoredFrom != null && restoredTo != null) restoredFrom..restoredTo else null,
        saved["ignoreDate"] ?: false
    )
    private val mutableState = MutableStateFlow(SearchUiState(initialRequest, saved["draft"] ?: initialRequest.text))
    val state = mutableState.asStateFlow()
    private var generation = 0L
    private var task: Job? = null
    private var active = false
    init {
        viewModelScope.launch {
            changes.drop(1).debounce(200).collect { if (active) refresh() }
        }
    }

    fun draft(value: String) {
        saved["draft"] = value
        mutableState.value = state.value.copy(draft = value)
    }

    // 新输入取消显式日期覆盖；仅切换类型时保留用户选定的日期。
    fun submit(kind: String? = state.value.request.kind) {
        val current = state.value
        val text = current.draft.trim()
        update(current.request.copy(text = text, kind = kind,
            dates = current.request.dates.takeIf { text == current.request.text },
            ignoreParsedDate = current.request.ignoreParsedDate && text == current.request.text))
    }

    fun filters(dates: ClosedRange<LocalDate>?, tag: String) =
        update(state.value.request.copy(dates = dates, tag = tag.trim(), ignoreParsedDate = true))

    private fun update(request: SearchRequest) {
        saved["listIndex"]=0
        saved["listOffset"]=0
        saved["text"] = request.text
        saved["kind"] = request.kind
        saved["tag"] = request.tag
        saved["from"] = request.dates?.start?.toString()
        saved["to"] = request.dates?.endInclusive?.toString()
        saved["ignoreDate"] = request.ignoreParsedDate
        mutableState.value = state.value.copy(request = request, result = null,
            phase = SearchPhase.Loading, shown = 30, offset = 0)
        if (active) refresh()
    }

    fun activate() { active = true; refresh() }

    // 页面离开或宿主停止时立即丢弃结果；重新进入必须复核数据库与授权。
    fun deactivate() {
        active = false
        generation++
        task?.cancel()
        mutableState.value = state.value.copy(result = null, phase = SearchPhase.Loading)
    }

    fun refresh() = execute { request -> service.search(request) }

    fun visualEnabled(enabled: Boolean) = execute { request ->
        service.setVisualEnabled(enabled)
        service.search(request)
    }

    private fun execute(operation: suspend (SearchRequest) -> SearchResult) {
        task?.cancel()
        val version = ++generation
        val request = state.value.request
        mutableState.value = state.value.copy(result = null, phase = SearchPhase.Loading, message = null)
        task = viewModelScope.launch {
            try {
                val result = withContext(dispatcher) { operation(request) }
                if (active && generation == version && state.value.request == request) {
                    mutableState.value = state.value.copy(phase = SearchPhase.Ready, result = result)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                if (active && generation == version) {
                    mutableState.value = state.value.copy(phase = SearchPhase.Error, message = "搜索未完成，请重试")
                }
            }
        }
    }

    fun position(offset: Int, shown: Int) {
        mutableState.value = state.value.copy(offset = offset, shown = shown)
    }
    val listAnchor get() = (saved.get<Int>("listIndex") ?: 0) to (saved.get<Int>("listOffset") ?: 0)
    fun viewport(index: Int, offset: Int) {
        saved["listIndex"]=index
        saved["listOffset"]=offset
    }

    // 点击前重新搜索，使删除、关系变化和权限撤销在导航前生效。
    fun open(id: Long, related: Boolean, navigate: (Search.Match, List<Memory>) -> Unit) {
        val version = ++generation
        val request = state.value.request
        task?.cancel()
        task = viewModelScope.launch {
            try {
                val latest = withContext(dispatcher) { service.search(request) }
                if (!active || version != generation) return@launch
                mutableState.value = state.value.copy(result = latest, phase = SearchPhase.Ready)
                val hit = latest.hits.firstOrNull { it.item.id == id }
                if (hit == null || related && latest.events[id].isNullOrEmpty()) {
                    mutableState.value = state.value.copy(message = "资料或关联已变更，请重新选择")
                } else navigate(hit, latest.events[id].orEmpty())
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                if (active && version == generation) {
                    mutableState.value = state.value.copy(result = null, phase = SearchPhase.Error,
                        message = "无法读取资料，请重试")
                }
            }
        }
    }
}
