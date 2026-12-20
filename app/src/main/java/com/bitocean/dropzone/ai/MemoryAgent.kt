// 顺序执行本地 Agent，限制循环与资源；不连接数据库，也不包含隐式云端回退。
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
    private val nowMillis: () -> Long = { System.nanoTime() / 1_000_000 }
) {
    private class Stopped(val reason: AgentStop) : Exception()
    private class Superseded : Exception()

    // 一次调用对应一次显式启动/重试；等待用户时返回，不轮询模型。
    suspend fun run(sessionId: String): AgentCheckpoint {
        val (token, session) = sessions.begin(sessionId)
        var state = session.checkpoint
        val started = nowMillis()
        val previousElapsed = state.elapsedMillis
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
                while (true) {
                    fresh()
                    if (state.counters.decisions >= session.limits.decisions) {
                        throw Stopped(AgentStop.DecisionLimit)
                    }
                    state = state.copy(counters = state.counters.copy(decisions = state.counters.decisions + 1))
                    save() // 调用前先记账，失败或取消不能抹掉这次尝试。
                    val decision = model.decide(context())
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
                            if (state.counters.compose >= 1) throw Stopped(AgentStop.ComposeLimit)
                            state = state.copy(counters = state.counters.copy(compose = 1))
                            save()
                            val answer = model.compose(context())
                            active()
                            fresh()
                            val known = state.evidence.map { it.ref }.toSet()
                            if (answer.text.isBlank() || answer.text.length > 8_000 ||
                                answer.sources.size > session.limits.maxEvidence ||
                                answer.sources.any { it !in known } ||
                                (state.evidence.isNotEmpty() && answer.sources.isEmpty())) {
                                throw Stopped(AgentStop.InvalidAction)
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
                                val found = when (decision) {
                                    is AgentDecision.Search -> source.search(decision.query, session.scope)
                                        .asSequence().filter { it.ref.id in session.scope.ids }
                                        .take(session.limits.maxHits).toList()
                                    is AgentDecision.Read -> decision.refs.distinct().mapNotNull {
                                        source.readForTask(it, session.scope,
                                            (session.goal + "\n" + session.messages.last()).take(1000))?.also { read ->
                                            if (read.ref != it) throw Stopped(AgentStop.EvidenceChanged)
                                        }
                                    }
                                    else -> emptyList()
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
                                val merged = (state.evidence + valid).associateBy { it.ref.id }.values
                                    .take(session.limits.maxEvidence)
                                val progress = merged.any { it.ref !in oldRefs }
                                state = state.copy(
                                    fingerprints = state.fingerprints + key,
                                    evidence = merged,
                                    observations = (state.observations + AgentObservation(
                                        if (decision is AgentDecision.Search) "search" else "read",
                                        valid.filter { it.ref in merged.map { e -> e.ref } }))
                                        .takeLast(session.limits.tools),
                                    counters = state.counters.copy(noProgress =
                                        if (progress) 0 else state.counters.noProgress + 1))
                                save()
                            }
                            if (state.counters.noProgress >= session.limits.noProgress) {
                                throw Stopped(AgentStop.NoProgress)
                            }
                        }
                    }
                }
            }
        } catch (_: TimeoutCancellationException) {
            state = state.copy(status = AgentStatus.Limited, stop = AgentStop.Timeout)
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
            } else state.copy(status = AgentStatus.Limited, stop = stopped.reason, answer = null)
        } catch (_: Exception) {
            state = state.copy(status = AgentStatus.Failed, stop = AgentStop.ModelFailure, answer = null)
        }
        state = state.copy(elapsedMillis = elapsed())
        if (sessions.isActive(token)) sessions.publish(token, state)
        return state
    }
}
