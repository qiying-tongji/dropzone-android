// 定义不依赖 Android、SQLite 或模型 SDK 的 Agent 输入、动作和状态。
package com.bitocean.dropzone.ai

internal data class EvidenceRef(val id: String, val revision: String) {
    init { require(id.isNotBlank() && id.length <= 256 && revision.isNotBlank() && revision.length <= 256) }
}

internal class AgentScope(ids: Set<String>, val revision: String) {
    val ids: Set<String> = ids.toSet()
    init { require(revision.isNotBlank()) }
}

internal data class AgentEvidence(
    val ref: EvidenceRef,
    val text: String,
    val source: String,
    val date: String = "",
    val sourceKind: String = "",
    val sourceRef: String = "",
    val sourceMeta: String = ""
)

internal data class AgentQuery(
    val text: String,
    val source: String? = null,
    val date: String? = null
)

internal sealed interface AgentDecision {
    data class Search(val query: AgentQuery) : AgentDecision
    data class Read(val refs: List<EvidenceRef>) : AgentDecision
    data class AskUser(val question: String) : AgentDecision
    data object Finish : AgentDecision
}

internal data class AgentAnswer(val text: String, val sources: List<EvidenceRef>, val insufficient:Boolean=false)
internal data class AgentObservation(val action: String, val evidence: List<AgentEvidence>)

// 只描述实际执行阶段与数量，不包含模型内部思考或资料正文。
internal enum class AgentStep { Deciding, Searching, Found, Reading, Read, Composing }
internal data class AgentProgress(val step: AgentStep, val count: Int = 0)

// 资料实现决定如何读取数据；核心只接收有版本的证据，不解释数据库字段。
internal interface AgentMemorySource {
    suspend fun search(query: AgentQuery, scope: AgentScope): List<AgentEvidence>
    suspend fun read(ref: EvidenceRef, scope: AgentScope): AgentEvidence?
    // 图片证据可按当前任务复核；替换实现未提供视觉能力时仍使用原有读取契约。
    suspend fun readForTask(ref: EvidenceRef, scope: AgentScope, question: String): AgentEvidence? = read(ref, scope)
    suspend fun isCurrent(ref: EvidenceRef, scope: AgentScope): Boolean
}

internal data class AgentContext(
    val goal: String,
    val messages: List<String>,
    val observations: List<AgentObservation>,
    val evidence: List<AgentEvidence>
)

// 真实模型适配器负责解析、约束解码；模型只能提出动作，不能直接执行工具。
internal interface AgentDecisionModel {
    suspend fun decide(context: AgentContext): AgentDecision
    suspend fun compose(context: AgentContext): AgentAnswer
}

internal data class AgentLimits(
    val decisions: Int = 5,
    val tools: Int = 8,
    val searches: Int = 5,
    val noProgress: Int = 2,
    val elapsedMillis: Long = 120_000,
    val maxHits: Int = 30,
    val maxRead: Int = 5,
    val maxEvidence: Int = 50,
    val maxTextChars: Int = 2_000,
    val maxContextChars: Int = 12_000
) {
    init {
        require(decisions > 0 && tools > 0 && searches > 0 && noProgress > 0)
        require(elapsedMillis > 0 && maxHits > 0 && maxRead > 0 && maxEvidence > 0 && maxTextChars > 0)
        require(maxContextChars >= 8_000)
    }
}

internal enum class AgentStatus {
    Created, Running, WaitingUser, Completed, Limited, Stale, Cancelled, Failed
}

internal enum class AgentStop {
    None, AskedUser, Finished, DecisionLimit, ToolLimit, SearchLimit, ComposeLimit,
    NoProgress, Timeout, EvidenceChanged, InvalidAction, Cancelled, ModelFailure
}

internal data class AgentCounters(
    val decisions: Int = 0, val tools: Int = 0, val searches: Int = 0,
    val noProgress: Int = 0, val compose: Int = 0
)

internal data class AgentCheckpoint(
    val status: AgentStatus = AgentStatus.Created,
    val stop: AgentStop = AgentStop.None,
    val counters: AgentCounters = AgentCounters(),
    val elapsedMillis: Long = 0,
    val observations: List<AgentObservation> = emptyList(),
    val evidence: List<AgentEvidence> = emptyList(),
    val fingerprints: Set<String> = emptySet(),
    val question: String? = null,
    val answer: AgentAnswer? = null,
    val failure: AiFailure? = null
)

internal data class AgentSession(
    val id: String,
    val goal: String,
    val scope: AgentScope,
    val limits: AgentLimits,
    val messages: List<String>,
    val generation: Long = 0,
    val checkpoint: AgentCheckpoint = AgentCheckpoint(),
    val turn: TurnContext? = null
)
