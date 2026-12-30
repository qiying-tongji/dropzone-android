// 顺序执行本地 Agent，限制循环与资源；不连接数据库。
package com.bitocean.dropzone.ai

import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeout

internal class MemoryAgent(
    private val model: AgentDecisionModel,
    private val source: AgentMemorySource,
    private val sessions: AgentSessions,
    private val bootstrapSearch: Boolean = false,
    private val nowMillis: () -> Long = { System.nanoTime() / 1_000_000 }
) {
    private class Stopped(val reason: AgentStop) : Exception()
    private class Superseded : Exception()

    // 一次调用对应一次显式启动/重试；等待用户时返回，不轮询模型。
    suspend fun run(sessionId: String, progress: suspend (AgentProgress) -> Unit = {}): AgentCheckpoint {
        val (token, session) = sessions.begin(sessionId)
        var state = session.checkpoint
        val started = nowMillis()
        val previousElapsed = state.elapsedMillis
        var stage = "agent.begin"
        fun elapsed() = previousElapsed + (nowMillis() - started).coerceAtLeast(0)
        suspend fun active() {
            currentCoroutineContext().ensureActive()
            if (!sessions.isActive(token)) throw Superseded()
        }
        suspend fun save() {
            active()
            state = state.copy(elapsedMillis = elapsed())
            if (!sessions.publish(token, state)) throw Superseded()
        }
        suspend fun fresh() {
            active()
            for (item in state.evidence) {
                if (item.ref.id !in session.scope.ids || !source.isCurrent(item.ref, session.scope)) {
                    throw Stopped(AgentStop.EvidenceChanged)
                }
            }
        }
        // 正文有总字符预算，观察只传来源元数据，避免同一 OCR 正文在上下文重复出现。
        // 真实模型适配器仍须按对应 tokenizer 再校验 Token 上限。
        fun context(): AgentContext {
            var remaining = session.limits.maxContextChars - session.goal.length
            val messages = session.messages.filter { it != session.goal }.asReversed().map {
                it.take(remaining).also { text -> remaining -= text.length }
            }.asReversed()
            val evidence = state.evidence.map {
                it.copy(text = it.text.take(remaining)).also { item -> remaining -= item.text.length }
            }
            val observations = state.observations.map { observation ->
                observation.copy(evidence = observation.evidence.map { it.copy(text = "") })
            }
            return AgentContext(session.goal, messages, observations, evidence)
        }

        try {
            val remaining = session.limits.elapsedMillis - previousElapsed
            if (remaining <= 0) throw Stopped(AgentStop.Timeout)
            withTimeout(remaining) {
                // 上轮指定的图片已不可用时，不扩展到全库，也不让模型凭旧对话推断。
                if (session.turn != null && session.scope.ids.isEmpty()) {
                    state = state.copy(status=AgentStatus.WaitingUser, stop=AgentStop.AskedUser,
                        question="当前范围内没有可用资料，请核对授权或重新选择照片。",answer=null)
                    save()
                    return@withTimeout
                }
                while (true) {
                    fresh()
                    if (state.counters.decisions >= session.limits.decisions) {
                        throw Stopped(AgentStop.DecisionLimit)
                    }
                    state = state.copy(counters = state.counters.copy(decisions = state.counters.decisions + 1))
                    save() // 调用前先记账，失败或取消不能抹掉这次尝试。
                    stage = "agent.decide"
                    progress(AgentProgress(AgentStep.Deciding))
                    val budgetReserve=minOf(75_000L,session.limits.elapsedMillis*2/3)
                    val hasRead=state.observations.any { it.action=="read" && it.evidence.isNotEmpty() }
                    val direct = if (bootstrapSearch && state.observations.isNotEmpty())
                        AgentRequestPolicy.directAction(session.goal, state.evidence, state.observations) else null
                    val decision = when {
                        bootstrapSearch && state.counters.decisions==1 && state.observations.isEmpty() ->
                            AgentDecision.Search(AgentQuery(SearchDocumentBuilder.bound(
                                session.turn?.query()?.ifBlank { session.goal } ?: session.goal,400)))
                        direct != null -> direct
                        hasRead && session.limits.elapsedMillis-elapsed()<=budgetReserve -> AgentDecision.Finish
                        else -> AiDiagnostics.trace(stage) { model.decide(context()) }
                    }
                    active()
                    fresh()
                    when (decision) {
                        is AgentDecision.AskUser -> {
                            if (decision.question.isBlank() || decision.question.length > 2_000) {
                                throw Stopped(AgentStop.InvalidAction)
                            }
                            state = state.copy(status = AgentStatus.WaitingUser, stop = AgentStop.AskedUser,
                                question = decision.question)
                            save()
                            return@withTimeout
                        }
                        AgentDecision.Finish -> {
                            val material = VisualEvidencePolicy.forAnswer(context())
                            if (material.evidence.isEmpty() && (bootstrapSearch || state.evidence.isNotEmpty())) {
                                // 无证据或仅部分符合时不调用生成模型，不声称整座图库都不存在。
                                val question = if (state.evidence.isEmpty()) "这次没有找到相关资料。能补充时间或地点吗？"
                                    else "找到了相似资料，但还不能确认同一张照片满足全部条件。能补充拍摄时间、地点或其他线索吗？"
                                state = state.copy(status = AgentStatus.WaitingUser, stop = AgentStop.AskedUser,
                                    question = question, answer = null)
                                save()
                                return@withTimeout
                            }
                            if (state.counters.compose >= 1) throw Stopped(AgentStop.ComposeLimit)
                            state = state.copy(counters = state.counters.copy(compose = 1))
                            save()
                            stage = "agent.compose"
                            progress(AgentProgress(AgentStep.Composing,material.evidence.size))
                            val answer = AiDiagnostics.trace(stage) { model.compose(material) }
                            active()
                            fresh()
                            if(answer.insufficient) {
                                if(answer.sources.isNotEmpty())throw Stopped(AgentStop.InvalidAction)
                                state=state.copy(status=AgentStatus.WaitingUser,stop=AgentStop.AskedUser,question=answer.text,answer=null)
                                save();return@withTimeout
                            }
                            val known = material.evidence.map { it.ref }.toSet()
                            if (answer.text.isBlank() || answer.text.length > 8_000 ||
                                answer.sources.size > session.limits.maxEvidence ||
                                answer.sources.any { it !in known } ||
                                (state.evidence.isNotEmpty() && answer.sources.isEmpty())) {
                                throw Stopped(AgentStop.InvalidAction)
                            }
                            // 引用编号合法仍可能编造号码或时间，只在本次引用的资料中核对。
                            if (!AnswerEvidencePolicy.supports(material, answer)) {
                                state = state.copy(status = AgentStatus.WaitingUser, stop = AgentStop.AskedUser,
                                    question = "现有来源无法核实回答中的号码或时间。能补充更清晰的资料或其他线索吗？",
                                    answer = null)
                                save()
                                return@withTimeout
                            }
                            state = state.copy(status = AgentStatus.Completed, stop = AgentStop.Finished,
                                answer = answer.copy(sources = answer.sources.distinct()))
                            save()
                            return@withTimeout
                        }
                        else -> {
                            if (state.counters.tools >= session.limits.tools) throw Stopped(AgentStop.ToolLimit)
                            val key = when (decision) {
                                is AgentDecision.Search -> {
                                    val query = decision.query
                                    if (query.text.isBlank() || query.text.length > 1_000 ||
                                        (query.source?.length ?: 0) > 100 || (query.date?.length ?: 0) > 40) {
                                        throw Stopped(AgentStop.InvalidAction)
                                    }
                                    ContentFingerprint.strings(listOf("search",
                                        query.text.trim().lowercase(Locale.ROOT).replace(Regex("\\s+"), " "),
                                        query.source.orEmpty(), query.date.orEmpty(), session.scope.revision))
                                }
                                is AgentDecision.Read -> {
                                    if (decision.refs.isEmpty() || decision.refs.size > session.limits.maxRead ||
                                        decision.refs.any { it !in state.evidence.map { e -> e.ref } }) {
                                        throw Stopped(AgentStop.InvalidAction)
                                    }
                                    ContentFingerprint.strings(listOf("read") +
                                        decision.refs.distinct().sortedBy { it.id }.flatMap { listOf(it.id, it.revision) })
                                }
                                else -> throw Stopped(AgentStop.InvalidAction)
                            }
                            if (key in state.fingerprints) {
                                state = state.copy(counters = state.counters.copy(noProgress = state.counters.noProgress + 1))
                                save()
                            } else {
                                val searchCount = state.counters.searches +
                                    if (decision is AgentDecision.Search) 1 else 0
                                if (searchCount > session.limits.searches) throw Stopped(AgentStop.SearchLimit)
                                state = state.copy(
                                    counters = state.counters.copy(tools = state.counters.tools + 1, searches = searchCount))
                                save()
                                stage = if(decision is AgentDecision.Search) "agent.search" else "agent.read"
                                progress(AgentProgress(if(decision is AgentDecision.Search) AgentStep.Searching else AgentStep.Reading,
                                    if(decision is AgentDecision.Read) decision.refs.size else 0))
                                var changedRead = false
                                var completedReads = 0
                                val found = AiDiagnostics.trace(stage) { when (decision) {
                                    is AgentDecision.Search -> source.search(decision.query, session.scope)
                                        .asSequence().filter { it.ref.id in session.scope.ids }
                                        .take(session.limits.maxHits).toList()
                                    is AgentDecision.Read -> decision.refs.distinct().mapNotNull {
                                        source.readForTask(it, session.scope,
                                            (session.goal + "\n" + session.messages.last()).take(1000))?.also { read ->
                                            if (read.ref != it) changedRead = true
                                            else {
                                                completedReads++
                                                progress(AgentProgress(AgentStep.Read,completedReads))
                                            }
                                        }
                                    }
                                    else -> emptyList()
                                } }
                                // 业务停止信号在诊断包装外处理，不能误归类为模型异常。
                                if (changedRead) {
                                    throw Stopped(AgentStop.EvidenceChanged)
                                }
                                active()
                                fresh()
                                val valid = mutableListOf<AgentEvidence>()
                                for (item in found) {
                                    if (item.ref.id in session.scope.ids && source.isCurrent(item.ref, session.scope)) {
                                        valid += item.copy(text = item.text.take(session.limits.maxTextChars),
                                            source = item.source.take(100), date = item.date.take(40))
                                    }
                                }
                                val oldRefs = state.evidence.map { it.ref }.toSet()
                                val previouslyRead = state.observations.filter { it.action == "read" }
                                    .flatMap { it.evidence }.map { it.ref }.toSet()
                                // 后续检索的短摘要不能覆盖已经读过的同版本正文。
                                val updates = if (decision is AgentDecision.Search)
                                    valid.filterNot { it.ref in previouslyRead } else valid
                                val merged = (state.evidence + updates).associateBy { it.ref.id }.values
                                    .take(session.limits.maxEvidence)
                                // 首次成功阅读已有命中也是进展；无结果或重复动作仍受无进展限额保护。
                                val madeProgress = merged.any { it.ref !in oldRefs } ||
                                    (decision is AgentDecision.Read && valid.any { it.ref !in previouslyRead && it.ref in merged.map { e -> e.ref } })
                                state = state.copy(
                                    fingerprints = state.fingerprints + key,
                                    evidence = merged,
                                    observations = (state.observations + AgentObservation(
                                        if (decision is AgentDecision.Search) "search" else "read",
                                        valid.filter { it.ref in merged.map { e -> e.ref } }))
                                        .takeLast(session.limits.tools),
                                    counters = state.counters.copy(noProgress =
                                        if (madeProgress) 0 else state.counters.noProgress + 1))
                                save()
                                progress(AgentProgress(if(decision is AgentDecision.Search) AgentStep.Found else AgentStep.Read,valid.size))
                            }
                            if (state.counters.noProgress >= session.limits.noProgress) {
                                throw Stopped(AgentStop.NoProgress)
                            }
                        }
                    }
                }
            }
        } catch (_: TimeoutCancellationException) {
            state = state.copy(status = AgentStatus.Limited, stop = AgentStop.Timeout,
                failure = AiFailure(stage,"超时","TimeoutCancellationException"))
        } catch (cancelled: CancellationException) {
            state = state.copy(status = AgentStatus.Cancelled, stop = AgentStop.Cancelled,
                elapsedMillis = elapsed(), answer = null)
            sessions.publish(token, state)
            throw cancelled
        } catch (_: Superseded) {
            return AgentCheckpoint(status = AgentStatus.Cancelled, stop = AgentStop.Cancelled)
        } catch (stopped: Stopped) {
            state = if (stopped.reason == AgentStop.EvidenceChanged) {
                state.copy(status = AgentStatus.Stale, stop = stopped.reason,
                    evidence = emptyList(), observations = emptyList(), answer = null)
            } else if (bootstrapSearch && stopped.reason == AgentStop.NoProgress && state.evidence.isEmpty()) {
                // 多次检索均无证据时诚实询问线索，不把“没找到”显示成模型运行失败。
                state.copy(status = AgentStatus.WaitingUser, stop = AgentStop.AskedUser, answer = null,
                    question = "目前没有找到符合条件的资料，可以补充时间、地点或更具体的线索。")
            } else state.copy(status = AgentStatus.Limited, stop = stopped.reason, answer = null)
        } catch (error: Exception) {
            state = state.copy(status = AgentStatus.Failed, stop = AgentStop.ModelFailure, answer = null,
                failure = AiDiagnostics.failure(stage,error))
        }
        state = state.copy(elapsedMillis = elapsed())
        if (sessions.isActive(token)) sessions.publish(token, state)
        return state
    }
}
