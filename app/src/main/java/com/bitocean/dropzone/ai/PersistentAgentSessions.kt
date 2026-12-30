// 持久化有界 Agent 检查点；重启后不自动恢复运行中的模型或网络请求。
package com.bitocean.dropzone.ai

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

internal class PersistentAgentSessions(context: Context) : InMemoryAgentSessions() {
    private val preferences = context.getSharedPreferences("local_ai_sessions", 0)
    private val key = "sessions_json"

    private fun encodeEvidence(evidence: List<AgentEvidence>) = JSONArray(evidence.map {
        JSONObject().put("id", it.ref.id).put("revision", it.ref.revision).put("text", it.text)
            .put("source", it.source).put("date", it.date).put("sourceKind", it.sourceKind)
            .put("sourceRef", it.sourceRef).put("sourceMeta", it.sourceMeta)
    })
    private fun decodeEvidence(array: JSONArray?): List<AgentEvidence> =
        (0 until (array?.length() ?: 0)).take(50).map { index ->
            val row = array!!.getJSONObject(index)
            AgentEvidence(EvidenceRef(row.getString("id"),row.getString("revision")),
                row.getString("text").take(2000),row.getString("source"),row.optString("date"),
                row.optString("sourceKind"),row.optString("sourceRef"),row.optString("sourceMeta"))
        }

    init { restore() }

    @Synchronized override fun create(id: String, goal: String, scope: AgentScope, limits: AgentLimits): AgentSession {
        while(sessions.size >= 20) {
            val removable = sessions.values.firstOrNull { it.checkpoint.status != AgentStatus.Running }
            check(removable != null) { "活动会话过多，请先停止旧会话" }
            sessions.remove(removable.id)
        }
        return super.create(id, goal, scope, limits).also { persist() }
    }
    @Synchronized override fun begin(id: String): Pair<AgentRunToken, AgentSession> {
        return super.begin(id).also { persist() }
    }
    @Synchronized override fun publish(token: AgentRunToken, checkpoint: AgentCheckpoint): Boolean {
        return super.publish(token, checkpoint).also { if (it) persist() }
    }
    @Synchronized override fun reply(id: String, message: String) { super.reply(id, message); persist() }
    @Synchronized override fun follow(old: AgentSession, text: String, scope: AgentScope, prior: String) {
        super.follow(old,text,scope,prior)
        persist()
    }
    @Synchronized override fun cancel(id: String) { super.cancel(id); persist() }
    @Synchronized override fun remove(id: String) { super.remove(id); persist() }

    @Synchronized fun generation(id: String): Long? = sessions[id]?.generation
    @Synchronized fun all(): List<AgentSession> = sessions.values.toList()
    @Synchronized fun clearAll() { sessions.clear(); preferences.edit().clear().apply() }

    private fun persist() {
        val root = JSONArray()
        for (session in sessions.values) {
            val obj = JSONObject()
            obj.put("id", session.id)
            obj.put("goal", session.goal)
            session.turn?.let { turn ->
                obj.put("turn", JSONObject().put("topic",turn.topic).put("period",turn.period)
                    .put("clues",JSONArray(turn.clues)))
            }
            obj.put("generation", session.generation)
            obj.put("scope_revision", session.scope.revision)
            obj.put("scope_ids", JSONArray(session.scope.ids.toList()))
            obj.put("messages", JSONArray(session.messages))
            val cp = session.checkpoint
            val checkpoint = JSONObject()
            checkpoint.put("status", cp.status.name)
            checkpoint.put("stop", cp.stop.name)
            checkpoint.put("elapsed", cp.elapsedMillis)
            checkpoint.put("question", cp.question ?: "")
            cp.failure?.let { checkpoint.put("failure",JSONObject().put("stage",it.stage).put("category",it.category).put("type",it.type).put("code",it.code)) }
            checkpoint.put("evidence", encodeEvidence(cp.evidence))
            checkpoint.put("observations", JSONArray(cp.observations.map {
                JSONObject().put("action",it.action).put("evidence",encodeEvidence(it.evidence))
            }))
            checkpoint.put("fingerprints", JSONArray(cp.fingerprints.toList()))
            checkpoint.put("counters", JSONObject().put("decisions",cp.counters.decisions)
                .put("tools",cp.counters.tools).put("searches",cp.counters.searches)
                .put("noProgress",cp.counters.noProgress).put("compose",cp.counters.compose))
            cp.answer?.let { answer ->
                val answerObj = JSONObject()
                answerObj.put("text", answer.text)
                answerObj.put("sources", JSONArray(answer.sources.map {
                    JSONObject().put("id", it.id).put("revision", it.revision)
                }))
                checkpoint.put("answer", answerObj)
            }
            obj.put("checkpoint", checkpoint)
            root.put(obj)
        }
        preferences.edit().putString(key, root.toString()).apply()
    }

    private fun restore() {
        val raw = preferences.getString(key, null) ?: return
        runCatching {
            val array = JSONArray(raw)
            for (i in 0 until array.length()) {
                val obj = array.getJSONObject(i)
                val id = obj.getString("id")
                val goal = obj.getString("goal")
                val scopeIds = obj.getJSONArray("scope_ids")
                val ids = buildSet {
                    for (index in 0 until scopeIds.length()) add(scopeIds.getString(index))
                }
                val scope = AgentScope(ids, obj.getString("scope_revision"))
                val messagesJson = obj.getJSONArray("messages")
                val messages = buildList {
                    for (index in 0 until messagesJson.length()) add(messagesJson.getString(index))
                }
                val cpObj = obj.optJSONObject("checkpoint") ?: JSONObject()
                val counter = cpObj.optJSONObject("counters") ?: JSONObject()
                val observations = cpObj.optJSONArray("observations") ?: JSONArray()
                val fingerprints = cpObj.optJSONArray("fingerprints") ?: JSONArray()
                val answer = cpObj.optJSONObject("answer")?.let { answerObj ->
                    val refs = answerObj.optJSONArray("sources") ?: JSONArray()
                    AgentAnswer(answerObj.optString("text"), buildList {
                        for (r in 0 until refs.length()) {
                            val ref = refs.getJSONObject(r)
                            add(EvidenceRef(ref.getString("id"), ref.getString("revision")))
                        }
                    })
                }
                val checkpoint = AgentCheckpoint(
                    status = AgentStatus.valueOf(cpObj.optString("status", AgentStatus.Created.name)).let {
                        if(it == AgentStatus.Running) AgentStatus.Cancelled else it
                    },
                    stop = AgentStop.valueOf(cpObj.optString("stop", AgentStop.None.name)),
                    elapsedMillis = cpObj.optLong("elapsed", 0),
                    counters = AgentCounters(counter.optInt("decisions"),counter.optInt("tools"),
                        counter.optInt("searches"),counter.optInt("noProgress"),counter.optInt("compose")),
                    evidence = decodeEvidence(cpObj.optJSONArray("evidence")),
                    observations = (0 until observations.length()).take(8).map { index ->
                        observations.getJSONObject(index).let {
                            AgentObservation(it.getString("action"),decodeEvidence(it.optJSONArray("evidence")))
                        }
                    },
                    fingerprints = (0 until fingerprints.length()).map { fingerprints.getString(it) }.toSet(),
                    question = cpObj.optString("question").ifBlank { null },
                    answer = answer,
                    failure = cpObj.optJSONObject("failure")?.let {
                        AiFailure(it.getString("stage"),it.getString("category"),it.getString("type"),it.optString("code"))
                    }
                )
                sessions[id] = AgentSession(
                    id = id,
                    goal = goal,
                    turn = obj.optJSONObject("turn")?.let { row ->
                        val clues = row.optJSONArray("clues")
                        TurnContext(row.optString("topic"),row.optString("period"),
                            (0 until minOf(2,clues?.length() ?: 0)).map { clues!!.optString(it) })
                    },
                    scope = scope,
                    limits = AgentLimits(),
                    messages = messages.ifEmpty { listOf(goal) },
                    generation = obj.optLong("generation", 0),
                    checkpoint = checkpoint
                )
            }
        }.onFailure {
            sessions.clear()
            preferences.edit().remove(key).apply()
        }
    }
}
