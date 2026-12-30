// 对话仓储：保存有界本机记录，检索范围来自授权快照，恢复时重新校验引用。
package com.bitocean.dropzone.ai

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

internal class LocalConversationBackend(context: Context, private val feature: AiFeature,
    private val sessions: PersistentAgentSessions, private val agent: MemoryAgent) : ConversationBackend {
    private val preferences = context.getSharedPreferences("agent_conversations", 0)

    override suspend fun restore(id: String?): ConversationThread {
        val key = id ?: preferences.getString("latest", null) ?: return ConversationThread(null, emptyList())
        return runCatching {
            sessions.get(key)
            val rows = JSONArray(preferences.getString(key, "[]"))
            val lines = (0 until rows.length()).mapNotNull { i ->
                val row = rows.getJSONObject(i)
                if (row.optBoolean("cloud")) return@mapNotNull null
                val refs = row.getJSONArray("sources")
                val verified=row.optBoolean("verified_sources",false)
                val candidateRefs=if(verified)row.optJSONArray("candidates") ?: JSONArray() else refs
                val dependencies = row.optJSONArray("dependencies") ?: refs
                ConversationLine(row.getBoolean("user"), row.getString("text"),
                    (0 until if(verified)refs.length() else 0).map { r -> refs.getJSONObject(r).let {
                        EvidenceRef(it.getString("id"), it.getString("revision"))
                    } },
                    (0 until dependencies.length()).map { r -> dependencies.getJSONObject(r).let {
                        EvidenceRef(it.getString("id"),it.getString("revision"))
                    } }, (0 until candidateRefs.length()).take(3).map { r -> candidateRefs.getJSONObject(r).let {
                        EvidenceRef(it.getString("id"),it.getString("revision"))
                    } },key=row.optString("key").ifBlank { "$key:$i" })
            }.takeLast(20)
            ConversationThread(key,lines.map { line -> if(!line.user && !valid(line.dependencies))line.copy(text="这条回答引用的资料已变化或不可访问，请重新查找。",sources=emptyList(),dependencies=emptyList(),candidates=emptyList()) else line })
        }.getOrElse { ConversationThread(null, emptyList()) }
    }

    override suspend fun submit(id: String?, text: String): String {
        val old = id?.let { runCatching { sessions.get(it) }.getOrNull() }
        val items = feature.memories.snapshot().items.filter { !it.hidden && feature.memories.readable(it) }
        val scope = AgentScope(items.map { it.id.toString() }.toSet(),
            ContentFingerprint.strings(items.map { SearchDocumentBuilder.revision(it) }))
        val followup=old!=null && ConversationTurnPolicy.followup(text,old.checkpoint.status==AgentStatus.WaitingUser)
        if (followup && old != null && old.checkpoint.status in setOf(AgentStatus.Completed, AgentStatus.Limited, AgentStatus.WaitingUser)) {
            val previous = old.checkpoint
            val refs = previous.answer?.sources ?: previous.evidence.take(3).map { it.ref }
            val current = refs.filter { ref -> items.any { it.id.toString() == ref.id &&
                feature.memories.revision(it) == ref.revision } }
            val prior = if (current.size == refs.size) previous.answer?.text ?: previous.question.orEmpty() else ""
            val nextScope = ConversationTurnPolicy.scopeFor(text, scope, refs, current)
            sessions.follow(old,text,nextScope,prior)
            return old.id
        }
        val next = UUID.randomUUID().toString()
        val goal = text
        sessions.create(next, goal, scope)
        return next
    }
    override suspend fun run(id: String) = runWithProgress(id) {}
    override suspend fun runWithProgress(id: String, progress: suspend (AgentProgress) -> Unit): AgentCheckpoint {
        if (feature.tier != AiTier.Assistant)
            return AgentCheckpoint(status=AgentStatus.Failed,stop=AgentStop.ModelFailure,question=feature.tierNotice)
        if(!feature.chatReady)
            return AgentCheckpoint(status=AgentStatus.Failed,stop=AgentStop.ModelFailure,
                question="请在「设置 → 智能搜索与对话」下载两项内容并开启智能搜索，或直接使用精准搜索。")
        val result = feature.foreground { agent.run(id,progress) }
        if (result.failure?.code == DeviceAiPolicy.TEMPORARY)
            return result.copy(question=DeviceAiPolicy.retryMessage)
        return if(result.stop == AgentStop.ModelFailure && feature.runtime.state.value.message.contains("存储空间不足"))
            result.copy(question="本机可用空间不足，暂时无法运行模型。请释放空间后再试。")
        else result
    }

    override suspend fun save(thread: ConversationThread) {
        val id = thread.id ?: return
        val rows = JSONArray()
        thread.lines.takeLast(20).forEach { line ->
            rows.put(JSONObject().put("key",line.key).put("user", line.user).put("text", line.text)
                .put("verified_sources",true)
                .put("candidates",JSONArray(line.candidates.map { JSONObject().put("id",it.id).put("revision",it.revision) }))
                .put("sources", JSONArray(line.sources.map {
                    JSONObject().put("id", it.id).put("revision", it.revision)
                })).put("dependencies",JSONArray(line.dependencies.map {
                    JSONObject().put("id",it.id).put("revision",it.revision)
                })))
        }
        // 每段显示记录最多二十条；切换检索目标保留旧记录，不在后台清除用户对话。
        preferences.edit().putString("latest", id).putString(id, rows.toString()).apply()
    }
    override suspend fun valid(refs: List<EvidenceRef>): Boolean {
        if(refs.isEmpty())return true
        val items = feature.memories.snapshot().items.associateBy { it.id.toString() }
        return refs.all { ref -> items[ref.id]?.let {
            !it.hidden && feature.memories.readable(it) && feature.memories.revision(it) == ref.revision
        } == true }
    }
    override fun cancel(id: String) {
        runCatching { sessions.cancel(id) }
        feature.runtime.cancelGeneration()
    }
    override suspend fun remove(id: String) { sessions.remove(id); preferences.edit().clear().apply() }
    fun clear() { preferences.edit().clear().apply() }
}
