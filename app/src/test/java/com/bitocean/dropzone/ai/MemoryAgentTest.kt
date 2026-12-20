// 用合成资料与脚本模型验证多跳检索、证据失效、取消和执行限额；不需要数据库或 API Key。
package com.bitocean.dropzone.ai

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.*
import kotlinx.coroutines.withContext
import org.junit.Assert.*
import org.junit.Test

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class MemoryAgentTest {
    private val chat = AgentEvidence(EvidenceRef("chat", "1"),
        "日本攻略：京都可以按区域游览。", "chat", "2026-05-12")
    private val screenshot = AgentEvidence(EvidenceRef("shot", "1"),
        "京都清水寺与祇园路线", "xiaohongshu", "2026-05-12")

    private class Source(items: List<AgentEvidence>) : AgentMemorySource {
        val items = items.associateBy { it.ref.id }.toMutableMap()
        val denied = mutableSetOf<String>()
        val queries = mutableListOf<AgentQuery>()
        var searches = 0
        var failed = false
        var injected: List<AgentEvidence>? = null
        override suspend fun search(query: AgentQuery, scope: AgentScope): List<AgentEvidence> {
            searches++
            queries += query
            if (failed) error("资料暂不可用")
            return injected ?: items.values.filter {
                query.text in it.text && (query.source == null || it.source == query.source) &&
                    (query.date == null || it.date == query.date)
            }
        }
        override suspend fun read(ref: EvidenceRef, scope: AgentScope) =
            items[ref.id]?.takeIf { isCurrent(ref, scope) }
        override suspend fun isCurrent(ref: EvidenceRef, scope: AgentScope) =
            ref.id !in denied && items[ref.id]?.ref == ref
    }

    private class Model(
        var next: suspend (AgentContext) -> AgentDecision
    ) : AgentDecisionModel {
        var decisions = 0
        var compositions = 0
        var answer: suspend (AgentContext) -> AgentAnswer = {
            AgentAnswer("根据已找到的攻略安排五日草案，具体日期仍需确认。", it.evidence.map { e -> e.ref })
        }
        override suspend fun decide(context: AgentContext): AgentDecision { decisions++; return next(context) }
        override suspend fun compose(context: AgentContext): AgentAnswer { compositions++; return answer(context) }
    }

    private fun sessions(ids: Set<String> = setOf("chat", "shot"), limits: AgentLimits = AgentLimits()) =
        InMemoryAgentSessions().apply { create("s", "请结合聊天和同日截图规划日本五日游", AgentScope(ids, "scope1"), limits) }

    @Test fun readsChatDateThenBuildsASecondQueryAndAnswers() = runTest {
        val source = Source(listOf(chat, screenshot))
        var step = 0
        val model = Model { context ->
            when (step++) {
                0 -> AgentDecision.Search(AgentQuery("日本", source = "chat"))
                1 -> AgentDecision.Read(listOf(context.evidence.single().ref))
                2 -> AgentDecision.Search(AgentQuery("京都", source = "xiaohongshu",
                    date = context.evidence.first { it.ref.id == "chat" }.date))
                3 -> AgentDecision.Read(listOf(context.evidence.first { it.ref.id == "shot" }.ref))
                else -> AgentDecision.Finish
            }
        }
        val result = MemoryAgent(model, source, sessions()).run("s")
        assertEquals(AgentStatus.Completed, result.status)
        assertEquals("2026-05-12", source.queries[1].date)
        assertEquals(setOf(chat.ref, screenshot.ref), result.answer!!.sources.toSet())
        assertEquals(2, result.counters.searches)
        assertEquals(1, model.compositions)
    }

    @Test fun waitingForUserDoesNotPollAndReplyRetainsTheGoal() = runTest {
        val store = sessions()
        val model = Model { AgentDecision.AskUser("从哪个城市抵达？") }
        val agent = MemoryAgent(model, Source(emptyList()), store)
        assertEquals(AgentStatus.WaitingUser, agent.run("s").status)
        advanceUntilIdle()
        assertEquals(1, model.decisions)
        store.reply("s", "大阪进出，不想太赶")
        model.next = { context ->
            assertTrue(context.goal.contains("五日游"))
            assertEquals("大阪进出，不想太赶", context.messages.last())
            AgentDecision.Finish
        }
        assertEquals(AgentStatus.Completed, agent.run("s").status)
        assertEquals(1, store.get("s").checkpoint.counters.decisions)
    }

    @Test fun duplicateQueriesAreNotExecutedAgain() = runTest {
        val source = Source(listOf(chat))
        val model = Model { AgentDecision.Search(AgentQuery("日本")) }
        val result = MemoryAgent(model, source, sessions()).run("s")
        assertEquals(AgentStop.NoProgress, result.stop)
        assertEquals(1, source.searches)
        assertEquals(3, model.decisions)
    }

    @Test fun firstSuccessfulReadIsProgressAndItsObservationReachesTheNextDecision() = runTest {
        val source=Source(listOf(chat))
        var step=0
        val model=Model { context ->
            when(step++) {
                0 -> AgentDecision.Search(AgentQuery("日本"))
                1 -> AgentDecision.Read(listOf(chat.ref))
                else -> {
                    assertTrue(context.observations.any { it.action=="read" && it.evidence.single().ref==chat.ref })
                    AgentDecision.Finish
                }
            }
        }
        val result=MemoryAgent(model,source,sessions(limits=AgentLimits(noProgress=1))).run("s")
        assertEquals(AgentStatus.Completed,result.status)
        assertEquals(0,result.counters.noProgress)
    }

    @Test fun repeatedReadsNeverRunTheSourceTwiceAndStillHitTheLoopLimit() = runTest {
        var reads=0
        val source=object:AgentMemorySource {
            override suspend fun search(query:AgentQuery,scope:AgentScope)=listOf(chat)
            override suspend fun read(ref:EvidenceRef,scope:AgentScope):AgentEvidence { reads++;return chat }
            override suspend fun isCurrent(ref:EvidenceRef,scope:AgentScope)=ref==chat.ref
        }
        val model=Model { if(it.evidence.isEmpty()) AgentDecision.Search(AgentQuery("日本")) else AgentDecision.Read(listOf(chat.ref)) }
        val result=MemoryAgent(model,source,sessions()).run("s")
        assertEquals(AgentStop.NoProgress,result.stop)
        assertEquals(1,reads)
        assertEquals(2,result.counters.tools)
    }

    @Test fun emptyResultsStopInsteadOfRepeatedlyRewordingForever() = runTest {
        var query = 0
        val model = Model { AgentDecision.Search(AgentQuery("无匹配-${query++}")) }
        val result = MemoryAgent(model, Source(emptyList()), sessions()).run("s")
        assertEquals(AgentStop.NoProgress, result.stop)
        assertEquals(2, result.counters.tools)
    }

    @Test fun decisionBudgetStopsBeforeAnotherModelCall() = runTest {
        val store = sessions(limits = AgentLimits(decisions = 1))
        val model = Model { AgentDecision.Search(AgentQuery("日本")) }
        val result = MemoryAgent(model, Source(listOf(chat)), store).run("s")
        assertEquals(AgentStop.DecisionLimit, result.stop)
        assertEquals(1, model.decisions)
        assertEquals(0, model.compositions)
    }

    @Test fun aFailedSearchCanRetryWithoutResettingItsCounters() = runTest {
        val source = Source(listOf(chat)).apply { failed = true }
        val store = sessions()
        val model = Model { context ->
            if (context.evidence.isEmpty()) AgentDecision.Search(AgentQuery("日本")) else AgentDecision.Finish
        }
        val agent = MemoryAgent(model, source, store)
        assertEquals(AgentStatus.Failed, agent.run("s").status)
        source.failed = false
        val result = agent.run("s")
        assertEquals(AgentStatus.Completed, result.status)
        assertEquals(3, result.counters.decisions)
        assertEquals(2, result.counters.searches)
        assertEquals(2, source.searches)
    }

    @Test fun toolBudgetCannotBeBypassedWithAnotherTool() = runTest {
        val model = Model { context ->
            if (context.evidence.isEmpty()) AgentDecision.Search(AgentQuery("日本"))
            else AgentDecision.Read(listOf(chat.ref))
        }
        val result = MemoryAgent(model, Source(listOf(chat)), sessions(limits = AgentLimits(tools = 1))).run("s")
        assertEquals(AgentStop.ToolLimit, result.stop)
        assertEquals(1, result.counters.tools)
    }

    @Test fun forgedReadsNeverReachTheSource() = runTest {
        val model = Model { AgentDecision.Read(listOf(EvidenceRef("secret", "1"))) }
        val result = MemoryAgent(model, Source(listOf(chat)), sessions()).run("s")
        assertEquals(AgentStop.InvalidAction, result.stop)
    }

    @Test fun scopeFiltersEvenAnOverbroadSourceResult() = runTest {
        val source = Source(listOf(chat, screenshot)).apply { injected = listOf(chat, screenshot) }
        val model = Model { context ->
            if (context.evidence.isEmpty()) AgentDecision.Search(AgentQuery("日本")) else AgentDecision.Finish
        }
        val result = MemoryAgent(model, source, sessions(setOf("chat"))).run("s")
        assertEquals(listOf(chat.ref), result.answer!!.sources)
        assertTrue(result.observations.flatMap { it.evidence }.none { it.ref.id == "shot" })
    }

    @Test fun deletionDuringCompositionDiscardsAnswerAndDerivedSnippets() = runTest {
        val source = Source(listOf(chat))
        val model = Model { if (it.evidence.isEmpty()) AgentDecision.Search(AgentQuery("日本")) else AgentDecision.Finish }
        model.answer = { context ->
            source.denied += "chat"
            AgentAnswer("不能再显示的内容", context.evidence.map { it.ref })
        }
        val result = MemoryAgent(model, source, sessions()).run("s")
        assertEquals(AgentStatus.Stale, result.status)
        assertNull(result.answer)
        assertTrue(result.evidence.isEmpty())
        assertTrue(result.observations.isEmpty())
    }

    @Test fun fabricatedAnswerSourcesAreRejected() = runTest {
        val model = Model { AgentDecision.Finish }
        model.answer = { AgentAnswer("虚构来源", listOf(EvidenceRef("unknown", "1"))) }
        assertEquals(AgentStop.InvalidAction,
            MemoryAgent(model, Source(emptyList()), sessions()).run("s").stop)
    }

    @Test fun lateModelResponseCannotOverwriteCancelledSession() = runTest {
        val gate = CompletableDeferred<Unit>()
        val store = sessions()
        val model = Model { withContext(NonCancellable) { gate.await() }; AgentDecision.Finish }
        val task = async { MemoryAgent(model, Source(emptyList()), store).run("s") }
        runCurrent()
        store.cancel("s")
        gate.complete(Unit)
        assertEquals(AgentStatus.Cancelled, task.await().status)
        assertEquals(AgentStatus.Cancelled, store.get("s").checkpoint.status)
        assertEquals(0, model.compositions)
    }

    @Test fun coroutineCancellationNeverBecomesAModelFailure() = runTest {
        val store = sessions()
        val model = Model { delay(10_000); AgentDecision.Finish }
        val task = launch { MemoryAgent(model, Source(emptyList()), store).run("s") }
        runCurrent()
        task.cancel()
        task.join()
        assertEquals(AgentStatus.Cancelled, store.get("s").checkpoint.status)
        assertEquals(1, store.get("s").checkpoint.counters.decisions)
    }

    @Test fun timeoutReturnsPartialStateWithoutAnotherGeneration() = runTest {
        val model = Model { delay(1_000); AgentDecision.Finish }
        val store = sessions(limits = AgentLimits(elapsedMillis = 100))
        val result = MemoryAgent(model, Source(emptyList()), store) { testScheduler.currentTime }.run("s")
        assertEquals(AgentStop.Timeout, result.stop)
        assertEquals(100L, result.elapsedMillis)
        assertEquals(0, model.compositions)
    }

    @Test fun removedSessionRejectsAnOldCheckpoint() {
        val store = sessions()
        val (token, _) = store.begin("s")
        store.remove("s")
        assertFalse(store.publish(token, AgentCheckpoint(status = AgentStatus.Completed)))
    }

    @Test fun searchBudgetStopsDistinctQueriesBeforeAnotherRead() = runTest {
        val source = Source(listOf(chat, screenshot))
        var step = 0
        val model = Model { AgentDecision.Search(AgentQuery(if (step++ == 0) "日本" else "京都")) }
        val result = MemoryAgent(model, source,
            sessions(limits = AgentLimits(searches = 1))).run("s")
        assertEquals(AgentStop.SearchLimit, result.stop)
        assertEquals(1, source.searches)
    }

    @Test fun contextDoesNotRepeatLargeEvidenceBodiesOrExceedItsBudget() = runTest {
        val rows = (1..10).map { AgentEvidence(EvidenceRef("doc$it", "1"), "长正文".repeat(1_000), "test") }
        val source = Source(rows).apply { injected = rows }
        val model = Model { context ->
            if (context.evidence.isEmpty()) AgentDecision.Search(AgentQuery("长正文"))
            else {
                val chars = context.goal.length + context.messages.sumOf { it.length } +
                    context.evidence.sumOf { it.text.length } +
                    context.observations.sumOf { it.evidence.sumOf { item -> item.text.length } }
                assertTrue(chars <= 12_000)
                assertTrue(context.observations.flatMap { it.evidence }.all { it.text.isEmpty() })
                AgentDecision.Finish
            }
        }
        val store = sessions(rows.map { it.ref.id }.toSet())
        assertEquals(AgentStatus.Completed, MemoryAgent(model, source, store).run("s").status)
    }

    @Test fun retryDoesNotGrantAnotherFinalCompositionAttempt() = runTest {
        val model = Model { AgentDecision.Finish }
        model.answer = { error("本地生成失败") }
        val store = sessions()
        val agent = MemoryAgent(model, Source(emptyList()), store)
        assertEquals(AgentStatus.Failed, agent.run("s").status)
        assertEquals(AgentStop.ComposeLimit, agent.run("s").stop)
        assertEquals(1, model.compositions)
        assertEquals(1, store.get("s").checkpoint.counters.compose)
    }
}
