// 独立对话状态与任务生命周期：固定输入区，追问复用会话，页面离开立即停止任务。
package com.bitocean.dropzone.ai

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*

internal data class ConversationLine(val user: Boolean, val text: String,
    val sources: List<EvidenceRef> = emptyList(), val cloud: Boolean = false,
    val dependencies: List<EvidenceRef> = sources)
internal data class ConversationThread(val id: String?, val lines: List<ConversationLine>)
internal data class AgentConversationState(val id: String? = null, val draft: String = "",
    val lines: List<ConversationLine> = emptyList(), val running: Boolean = false,
    val message: String? = null, val cloudRunning: Boolean = false, val checking: Boolean = false)

internal interface ConversationBackend {
    suspend fun restore(id: String?): ConversationThread
    suspend fun submit(id: String?, text: String): String
    suspend fun run(id: String): AgentCheckpoint
    suspend fun save(thread: ConversationThread)
    suspend fun valid(refs: List<EvidenceRef>): Boolean
    fun cancel(id: String)
    suspend fun remove(id: String)
}

internal class AgentConversationViewModel(private val saved: SavedStateHandle,
    private val backend: ConversationBackend, private val io: CoroutineDispatcher = Dispatchers.IO,
    changes: Flow<Long> = emptyFlow()) : ViewModel() {
    private val mutable = MutableStateFlow(AgentConversationState(draft = saved["agent_draft"] ?: ""))
    val state = mutable.asStateFlow()
    private var job: Job? = null
    private var generation = 0L
    init {
        job = viewModelScope.launch {
            val thread = withContext(io) { backend.restore(saved["agent_thread"]) }
            saved["agent_thread"] = thread.id
            mutable.value = state.value.copy(id = thread.id, lines = thread.lines)
        }
        viewModelScope.launch { changes.collect { revalidate() } }
    }

    fun draft(value: String) {
        saved["agent_draft"] = value
        mutable.value = state.value.copy(draft = value)
    }

    fun send() {
        val text = state.value.draft.trim()
        if (text.isBlank() || state.value.running || state.value.cloudRunning) return
        if (text.length > 4000) { mutable.value = state.value.copy(message = "问题过长，请简化后发送"); return }
        job?.cancel()
        val token = ++generation
        draft("")
        mutable.value = state.value.copy(running = true, message = "正在本机检索、阅读与整理…",
            lines = (state.value.lines + ConversationLine(true, text)).takeLast(20))
        job = viewModelScope.launch {
            try {
                val id = withContext(io) { backend.submit(state.value.id, text) }
                ensureActive()
                saved["agent_thread"] = id
                mutable.value = state.value.copy(id = id)
                withContext(io) { backend.save(ConversationThread(id, state.value.lines)) }
                val result = withContext(io) { backend.run(id) }
                ensureActive()
                if (generation != token) return@launch
                val answer = result.answer
                val content = answer?.text ?: result.question ?: when(result.stop) {
                    AgentStop.Timeout -> "本机处理超时。可以简化问题，或选择资料后使用云端增强。"
                    AgentStop.EvidenceChanged -> "资料发生变化，请重新拾取。"
                    AgentStop.ModelFailure -> "本地模型暂未完成回答。你可以重试，或使用精准搜索查找资料。"
                    else -> "本轮检索已停止。可以补充条件继续拾取。"
                }
                mutable.value = state.value.copy(running = false, message = null,
                    lines = (state.value.lines + ConversationLine(false, content, answer?.sources.orEmpty(),
                        dependencies = (result.evidence.map { it.ref } + answer?.sources.orEmpty()).distinct())).takeLast(20))
                withContext(io) { backend.save(ConversationThread(id, state.value.lines)) }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) {
                if (generation == token) mutable.value = state.value.copy(running = false,
                    message = "拾取暂未完成，请在隐私设置中开启本机智能整理，确认资源已准备好后重试。")
            }
        }
    }

    fun stop() {
        generation++
        job?.cancel()
        state.value.id?.let(backend::cancel)
        mutable.value = state.value.copy(running = false, cloudRunning = false,
            message = if(state.value.running || state.value.cloudRunning) "已停止本次拾取" else state.value.message)
    }

    fun newThread() {
        stop()
        val old = state.value.id
        saved["agent_thread"] = null
        draft("")
        mutable.value = AgentConversationState()
        viewModelScope.launch { withContext(io) { old?.let { backend.remove(it) } } }
    }

    fun beginCloud(): Long {
        check(!state.value.running && !state.value.cloudRunning)
        mutable.value = state.value.copy(cloudRunning = true, message = "正在阅读本次批准的资料…")
        return ++generation
    }

    fun cloudFinished(token: Long) {
        if(generation == token) mutable.value = state.value.copy(cloudRunning = false, message = null)
    }

    fun appendCloud(answer: CloudAnswer, expectedId: String, token: Long) {
        viewModelScope.launch {
            if (withContext(io) { backend.valid(answer.origins) } && generation == token && state.value.id == expectedId) {
                mutable.value = state.value.copy(lines = (state.value.lines +
                    ConversationLine(false, answer.text, answer.sources, cloud = true, dependencies = answer.origins)).takeLast(20))
                withContext(io) { backend.save(ConversationThread(state.value.id, state.value.lines)) }
            }
            cloudFinished(token)
        }
    }

    // 返回前台及资料变更时校验全部历史引用；不保留已失效证据派生的回答。
    fun revalidate() {
        mutable.value = state.value.copy(checking = true)
        viewModelScope.launch {
            val refs = state.value.lines.flatMap { it.dependencies }.distinct()
            if (refs.isNotEmpty() && !withContext(io) { backend.valid(refs) }) {
                stop()
                mutable.value = state.value.copy(lines = state.value.lines.filter { it.user },
                    message = "引用资料已修改、删除或撤权，旧回答已移除，请重新拾取。")
                withContext(io) { backend.save(ConversationThread(state.value.id, state.value.lines)) }
            }
            mutable.value = state.value.copy(checking = false)
        }
    }
    fun hide() { mutable.value = state.value.copy(checking = true) }
    override fun onCleared() { stop() }
}
