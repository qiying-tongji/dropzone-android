// 应用级对话任务与页面状态：追问复用会话，切页继续运行，显式停止才取消。
package com.bitocean.dropzone.ai

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*

internal data class ConversationLine(val user: Boolean, val text: String,
    val sources: List<EvidenceRef> = emptyList(),
    val dependencies: List<EvidenceRef> = sources,
    val candidates: List<EvidenceRef> = emptyList(), val key:String=java.util.UUID.randomUUID().toString())
internal data class ConversationThread(val id: String?, val lines: List<ConversationLine>)
internal data class AgentConversationState(val id: String? = null, val draft: String = "",
    val lines: List<ConversationLine> = emptyList(), val running: Boolean = false,
    val message: String? = null, val checking: Boolean = false,
    val progress: List<AgentProgress> = emptyList(), val restoring:Boolean=true)

internal interface ConversationBackend {
    suspend fun restore(id: String?): ConversationThread
    suspend fun submit(id: String?, text: String): String
    suspend fun run(id: String): AgentCheckpoint
    suspend fun runWithProgress(id: String, progress: suspend (AgentProgress) -> Unit): AgentCheckpoint = run(id)
    suspend fun save(thread: ConversationThread)
    suspend fun valid(refs: List<EvidenceRef>): Boolean
    fun cancel(id: String)
    suspend fun remove(id: String)
}

internal class AgentConversationTask(private val saved: SavedStateHandle,
    private val backend: ConversationBackend, private val io: CoroutineDispatcher = Dispatchers.IO,
    changes: Flow<Long> = emptyFlow(), private val scope: CoroutineScope,
    private val runningChanged: (Boolean)->Unit = {}) {
    private val mutable = MutableStateFlow(AgentConversationState(draft = saved["agent_draft"] ?: ""))
    val state = mutable.asStateFlow()
    private var job: Job? = null
    private var generation = 0L
    init {
        job = scope.launch {
            val thread = withContext(io) { backend.restore(saved["agent_thread"]) }
            saved["agent_thread"] = thread.id
            mutable.value = state.value.copy(id = thread.id, lines = thread.lines,restoring=false,
                message=if(thread.lines.lastOrNull()?.user==true) "上次任务被中断，已保留对话和检查点；可以继续提问。" else null)
        }
        scope.launch { changes.debounce(400).collect { revalidate() } }
    }

    fun draft(value: String) {
        saved["agent_draft"] = value
        mutable.value = state.value.copy(draft = value)
    }

    fun send() {
        val text = state.value.draft.trim()
        if (text.isBlank() || state.value.running || state.value.restoring) return
        if (text.length > 4000) { mutable.value = state.value.copy(message = "问题过长，请简化后发送"); return }
        job?.cancel()
        val token = ++generation
        draft("")
        mutable.value = state.value.copy(running = true, message = null, progress = listOf(AgentProgress(AgentStep.Deciding)),
            lines = (state.value.lines + ConversationLine(true, text)).takeLast(20))
        try { runningChanged(true) } catch(error:RuntimeException) {
            mutable.value=state.value.copy(running=false,message="无法启动后台任务，请重试。")
            AiDiagnostics.record("service","agent.background",System.nanoTime()/1_000_000,"失败",error.javaClass.simpleName)
            return
        }
        job = scope.launch {
            try {
                val id = withContext(io) { AiDiagnostics.trace("agent.prepare") { backend.submit(state.value.id, text) } }
                ensureActive()
                saved["agent_thread"] = id
                mutable.value = state.value.copy(id = id)
                withContext(io) { backend.save(ConversationThread(id, state.value.lines)) }
                val result = withContext(io) {
                    AiDiagnostics.trace("agent.run", { checkpoint ->
                        "status=${checkpoint.status};stop=${checkpoint.stop};decisions=${checkpoint.counters.decisions};" +
                            "tools=${checkpoint.counters.tools};searches=${checkpoint.counters.searches};compose=${checkpoint.counters.compose}"
                    }) { backend.runWithProgress(id) { event ->
                        withContext(Dispatchers.Main.immediate) {
                            ensureActive()
                            if(generation==token && state.value.running) mutable.value=state.value.copy(
                                progress=(state.value.progress + event).distinctUntilChangedProgress().takeLast(12))
                        }
                    } }
                }
                ensureActive()
                if (generation != token) return@launch
                val answer = result.answer
                val content = answer?.text ?: result.question ?: when(result.stop) {
                    AgentStop.Timeout -> "本机处理超时。可以简化问题，或使用资料搜索。"
                    AgentStop.EvidenceChanged -> "资料发生变化，请重新拾取。"
                    AgentStop.NoProgress -> "本机检索重复读取资料，暂未取得新进展，已停止本轮。可以补充条件后重试。"
                    AgentStop.ModelFailure -> "这次整理没有完成，你可以重试。具体原因已记录在本机诊断中。"
                    else -> "本轮检索已停止。可以补充条件继续拾取。"
                }
                val refs=(answer?.sources ?: result.evidence.map { it.ref }.take(3)).distinct()
                // 生成完成和页面发布之间仍可能撤权。正文和来源必须一起失效，避免保存无依赖的旧回答。
                val stale=refs.isNotEmpty() && !withContext(io) { backend.valid(refs) }
                val valid=if(stale) emptyList() else refs
                val sources=if(answer!=null) valid else emptyList()
                val candidates=if(answer==null) valid else emptyList()
                ensureActive()
                if(generation!=token)return@launch
                mutable.value = state.value.copy(running = false, message = null,
                    lines = (state.value.lines + ConversationLine(false,
                        if (stale) "资料发生变化或不可访问，请重新拾取。"
                        else content + if(candidates.isNotEmpty()) " 下方是尚待确认的相关候选。" else "", sources,
                        dependencies = valid,candidates=candidates)).takeLast(20))
                withContext(io) { backend.save(ConversationThread(id, state.value.lines)) }
            } catch (cancelled: CancellationException) {
                if(generation==token)mutable.value=state.value.copy(running=false,message="本次整理已停止，已有资料保留。")
                throw cancelled
            }
            catch (error: Exception) {
                val failure=AiDiagnostics.failure("agent.dispatch",error)
                AiDiagnostics.record("dispatch","agent.dispatch",System.nanoTime()/1_000_000,"失败",failure.code)
                if (generation == token) mutable.value = state.value.copy(running = false,
                    message = "暂时未能完成查找，请重试，或在本机诊断中查看原因。")
            } finally { if(generation==token)runningChanged(false) }
        }
    }

    fun stop() {
        generation++
        job?.cancel()
        runningChanged(false)
        state.value.id?.let(backend::cancel)
        mutable.value = state.value.copy(running = false,
            message = if(state.value.running) "已停止本次拾取" else state.value.message)
    }

    fun newThread() {
        stop()
        val old = state.value.id
        saved["agent_thread"] = null
        draft("")
        mutable.value = AgentConversationState(restoring=false)
        scope.launch { withContext(io) { old?.let { backend.remove(it) } } }
    }

    private var validation:Job?=null
    var scrollOffset=0
    // 仅替换确认失效的回答；校验不改变可见消息，不覆盖同时新增的消息。
    fun revalidate() {
        validation?.cancel()
        val thread=state.value.id
        val lines=state.value.lines
        validation=scope.launch {
            val invalid=withContext(io) { lines.filter { !it.user && it.dependencies.isNotEmpty() && !backend.valid(it.dependencies) }.map { it.key }.toSet() }
            ensureActive()
            if(state.value.id!=thread || invalid.isEmpty())return@launch
            mutable.value=state.value.copy(lines=state.value.lines.map { line ->
                if(line.key in invalid)line.copy(text="这条回答引用的资料已变化或不可访问，请重新查找。",sources=emptyList(),dependencies=emptyList(),candidates=emptyList()) else line })
            withContext(io) { backend.save(ConversationThread(thread,state.value.lines)) }
        }
    }    fun hide() = Unit

}

// 仅合并相邻相同阶段，不抹去后续再次检索等真实步骤。
private fun List<AgentProgress>.distinctUntilChangedProgress() = filterIndexed { index, item -> index==0 || item!=this[index-1] }

// 页面只订阅应用级任务；默认私有任务用于隔离单测，不影响既有调用方式。
internal class AgentConversationViewModel(saved: SavedStateHandle, backend: ConversationBackend,
    io: CoroutineDispatcher = Dispatchers.IO, changes: Flow<Long> = emptyFlow(),
    shared: AgentConversationTask? = null) : ViewModel() {
    private val ownsTask=shared==null
    private val task=shared ?: AgentConversationTask(saved,backend,io,changes,viewModelScope)
    var scrollOffset:Int
        get()=task.scrollOffset
        set(value) { task.scrollOffset=value }
    val state get()=task.state
    fun draft(text:String)=task.draft(text)
    fun send()=task.send()
    fun stop()=task.stop()
    fun newThread()=task.newThread()
    fun revalidate()=task.revalidate()
    fun hide()=task.hide()
    override fun onCleared() { if(ownsTask)task.stop() }
}
