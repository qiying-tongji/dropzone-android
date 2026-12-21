// 管理搜索条件和任务生命周期；只发布最新请求的结果，不持有视图。
package com.bitocean.dropzone

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.bitocean.dropzone.ai.AgentCheckpoint
import com.bitocean.dropzone.ai.AgentScope
import com.bitocean.dropzone.ai.AgentStatus
import com.bitocean.dropzone.ai.ContentFingerprint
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
    val shown: Int = 30, val offset: Int = 0,
    val assistant: SearchAssistantUiState = SearchAssistantUiState()
)

internal data class SearchAssistantUiState(
    val available: Boolean = false,
    val running: Boolean = false,
    val sessionId: String? = null,
    val prompt: String? = null,
    val answer: String? = null,
    val sources: List<Long> = emptyList()
)

internal interface SearchAssistant {
    fun available(): Boolean
    fun checkpoint(sessionId: String): AgentCheckpoint?
    suspend fun create(goal: String, scope: AgentScope): String
    suspend fun run(sessionId: String): AgentCheckpoint
    suspend fun reply(sessionId: String, message: String)
    fun cancel(sessionId: String)
    fun drop(sessionId: String)
}

@OptIn(kotlinx.coroutines.FlowPreview::class)
internal class SearchViewModel(
    private val saved: SavedStateHandle,
    private var service: SearchOperations,
    private val dispatcher: CoroutineDispatcher = Dispatchers.IO,
    changes: kotlinx.coroutines.flow.Flow<Long> = kotlinx.coroutines.flow.emptyFlow(),
    private val assistant: SearchAssistant? = null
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
    private val assistantSessionKey = "assistantSessionId"
    private val assistantScopeKey = "assistantScope"
    private var generation = 0L
    private var task: Job? = null
    private var active = false
    private var assistantTask: Job? = null
    init {
        restoreAssistant()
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

    fun resetSearch() {
        draft("")
        update(SearchRequest("",null,"",null,false))
    }

    fun filters(dates: ClosedRange<LocalDate>?, tag: String) =
        update(state.value.request.copy(dates = dates, tag = tag.trim(), ignoreParsedDate = true))

    private fun update(request: SearchRequest) {
        clearAssistantSession(drop = true)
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

    var semantic = false
        private set
    fun useSearch(next: SearchOperations, useSemantic: Boolean) {
        deactivate()
        service = next
        semantic = useSemantic
    }

    fun activate() { active = true; refresh() }

    // 页面离开或宿主停止时立即丢弃结果；重新进入必须复核数据库与授权。
    fun deactivate() {
        active = false
        generation++
        task?.cancel()
        assistantTask?.cancel()
        state.value.assistant.sessionId?.let { id -> assistant?.cancel(id) }
        mutableState.value = state.value.copy(result = null, phase = SearchPhase.Loading)
    }

    fun refresh() = execute(progress = true) { request -> service.search(request) }

    fun visualEnabled(enabled: Boolean) = execute { request ->
        service.setVisualEnabled(enabled)
        service.search(request)
    }

    private fun execute(progress: Boolean = false, operation: suspend (SearchRequest) -> SearchResult) {
        task?.cancel()
        val version = ++generation
        val request = state.value.request
        mutableState.value = state.value.copy(result = null, phase = SearchPhase.Loading, message = null)
        task = viewModelScope.launch {
            try {
                val result = withContext(dispatcher) {
                    if(!progress)operation(request) else service.searchWithProgress(request) { local ->
                        withContext(kotlinx.coroutines.Dispatchers.Main.immediate) {
                            if(active && generation==version && state.value.request==request)
                                mutableState.value=state.value.copy(result=local,phase=SearchPhase.Loading)
                        }
                    }
                }
                if (active && generation == version && state.value.request == request) {
                    mutableState.value = state.value.copy(phase = SearchPhase.Ready, result = result).withAssistantAvailability()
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

    fun assistantStart(newSession: Boolean = false) {
        if (assistant == null || !assistant.available()) {
            mutableState.value = state.value.copy(message = "本地 AI 助手不可用，请先在模型设置中开启并导入生成模型")
                .withAssistantAvailability()
            return
        }
        val current = state.value
        val result = current.result
        if (result == null || current.request.landing || result.hits.isEmpty()) {
            mutableState.value = current.copy(message = "先完成一次检索，再让 AI 助手基于结果总结")
            return
        }
        val scopeIds = result.hits.mapTo(linkedSetOf()) { "${it.item.id}" }
        val scopeRevision = assistantScope(current.request, scopeIds)
        val existingId = current.assistant.sessionId
        val reusable = !newSession && existingId != null && saved.get<String>(assistantScopeKey) == scopeRevision &&
            assistant.checkpoint(existingId) != null
        if (!reusable) clearAssistantSession(drop = true)
        mutableState.value = state.value.copy(assistant = state.value.assistant.copy(
            available = true, running = true, prompt = "AI 助手正在整理当前检索结果…", answer = null))
        assistantTask?.cancel()
        assistantTask = viewModelScope.launch {
            try {
                val sessionId = if (reusable) existingId!! else withContext(dispatcher) {
                    val goal = if (current.request.text.isBlank()) "请总结当前搜索结果并给出下一步建议。"
                    else "请围绕“${current.request.text}”总结当前搜索结果并给出下一步建议。"
                    assistant.create(goal, AgentScope(scopeIds, scopeRevision))
                }
                saved[assistantSessionKey] = sessionId
                saved[assistantScopeKey] = scopeRevision
                val checkpoint = withContext(dispatcher) { assistant.run(sessionId) }
                publishAssistantState(sessionId, checkpoint)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                mutableState.value = state.value.copy(assistant = state.value.assistant.copy(
                    available = true, running = false, prompt = "AI 助手执行失败，请重试"))
            }
        }
    }

    fun assistantReply(message: String) {
        val sessionId = state.value.assistant.sessionId ?: return
        val text = message.trim()
        if (text.isBlank()) return
        if (assistant == null || !assistant.available()) return
        mutableState.value = state.value.copy(assistant = state.value.assistant.copy(
            running = true, prompt = "AI 助手正在继续整理…", answer = null))
        assistantTask?.cancel()
        assistantTask = viewModelScope.launch {
            try {
                withContext(dispatcher) { assistant.reply(sessionId, text) }
                val checkpoint = withContext(dispatcher) { assistant.run(sessionId) }
                publishAssistantState(sessionId, checkpoint)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                mutableState.value = state.value.copy(assistant = state.value.assistant.copy(
                    running = false, prompt = "AI 助手追问失败，请重试"))
            }
        }
    }

    fun assistantCancel() {
        val sessionId = state.value.assistant.sessionId ?: return
        assistant?.cancel(sessionId)
        assistantTask?.cancel()
        val checkpoint = assistant?.checkpoint(sessionId)
        if (checkpoint != null) publishAssistantState(sessionId, checkpoint)
        else mutableState.value = state.value.copy(assistant = state.value.assistant.copy(running = false))
    }

    private fun publishAssistantState(sessionId: String, checkpoint: AgentCheckpoint) {
        val sources = checkpoint.answer?.sources.orEmpty().mapNotNull { it.id.toLongOrNull() }.distinct()
        val prompt = when {
            checkpoint.status == AgentStatus.WaitingUser && !checkpoint.question.isNullOrBlank() ->
                "AI 追问：${checkpoint.question}"
            checkpoint.status == AgentStatus.Limited -> "AI 助手已到本轮上限，可继续追问"
            checkpoint.status == AgentStatus.Stale -> "检索范围已变化，请重新总结"
            checkpoint.status == AgentStatus.Failed -> "AI 助手失败，可重试"
            checkpoint.stop != com.bitocean.dropzone.ai.AgentStop.None && checkpoint.answer == null ->
                "AI 状态：${checkpoint.stop}"
            else -> null
        }
        mutableState.value = state.value.copy(assistant = SearchAssistantUiState(
            available = assistant?.available() == true,
            running = checkpoint.status == AgentStatus.Running,
            sessionId = sessionId,
            prompt = prompt,
            answer = checkpoint.answer?.text,
            sources = sources
        ))
    }

    private fun assistantScope(request: SearchRequest, ids: Set<String>): String =
        ContentFingerprint.strings(listOf(
            request.text, request.kind.orEmpty(), request.tag,
            request.dates?.start.toString(), request.dates?.endInclusive.toString()
        ) + ids.sorted())

    private fun clearAssistantSession(drop: Boolean) {
        assistantTask?.cancel()
        val old = saved.get<String>(assistantSessionKey)
        if (drop && old != null) assistant?.drop(old)
        saved[assistantSessionKey] = null
        saved[assistantScopeKey] = null
        mutableState.value = state.value.copy(assistant = SearchAssistantUiState(available = assistant?.available() == true))
    }

    private fun restoreAssistant() {
        val sessionId = saved.get<String>(assistantSessionKey) ?: return
        val checkpoint = assistant?.checkpoint(sessionId) ?: return
        publishAssistantState(sessionId, checkpoint)
    }

    private fun SearchUiState.withAssistantAvailability(): SearchUiState {
        val controller = this@SearchViewModel.assistant ?: return copy(assistant = SearchAssistantUiState())
        val available = controller.available()
        return copy(assistant = this.assistant.copy(available = available))
    }
}
