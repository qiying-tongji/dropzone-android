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
            val lines = (0 until rows.length()).map { i ->
                val row = rows.getJSONObject(i)
                val refs = row.getJSONArray("sources")
                val dependencies = row.optJSONArray("dependencies") ?: refs
                ConversationLine(row.getBoolean("user"), row.getString("text"),
                    (0 until refs.length()).map { r -> refs.getJSONObject(r).let {
                        EvidenceRef(it.getString("id"), it.getString("revision"))
                    } }, row.optBoolean("cloud"),
                    (0 until dependencies.length()).map { r -> dependencies.getJSONObject(r).let {
                        EvidenceRef(it.getString("id"),it.getString("revision"))
                    } })
            }.takeLast(20)
            ConversationThread(key, if (valid(lines.flatMap { it.dependencies })) lines else lines.filter { it.user })
        }.getOrElse { ConversationThread(null, emptyList()) }
    }

    override suspend fun submit(id: String?, text: String): String {
        val old = id?.let { runCatching { sessions.get(it) }.getOrNull() }
        if (old?.checkpoint?.status in setOf(AgentStatus.Completed, AgentStatus.Limited, AgentStatus.WaitingUser)) {
            sessions.reply(old!!.id, text)
            return old.id
        }
        val items = feature.memories.snapshot().items.filter { !it.hidden && feature.memories.readable(it) }
        val scope = AgentScope(items.map { it.id.toString() }.toSet(),
            ContentFingerprint.strings(items.map { feature.memories.revision(it) }))
        val next = UUID.randomUUID().toString()
        val goal = if(old == null) text else SearchDocumentBuilder.bound(
            (listOf(old.goal) + old.messages.filter { it != old.goal }.takeLast(3) + "用户补充：$text")
                .joinToString("\n"), 7000)
        old?.let { sessions.remove(it.id) }
        sessions.create(next, goal, scope)
        return next
    }
    override suspend fun run(id: String): AgentCheckpoint {
        // 本地资源不足时仍保留会话供用户手工选择资料申请云端；绝不静默联网。
        if(!feature.enabled || !feature.runtime.present(ModelKind.Generation))
            return AgentCheckpoint(status=AgentStatus.Failed,stop=AgentStop.ModelFailure,
                question="本机智能整理尚未开启或资源未准备好。你可以开启本机能力，或手动选择资料、预览并申请云端增强。")
        val result = agent.run(id)
        return if(result.stop == AgentStop.ModelFailure && feature.runtime.state.value.message.contains("存储空间不足"))
            result.copy(question="本机可用空间不足，暂时无法运行模型。请释放空间，或手动选择资料、预览并申请云端增强。")
        else result
    }

    override suspend fun save(thread: ConversationThread) {
        val id = thread.id ?: return
        val rows = JSONArray()
        thread.lines.takeLast(20).forEach { line ->
            rows.put(JSONObject().put("user", line.user).put("text", line.text).put("cloud", line.cloud)
                .put("sources", JSONArray(line.sources.map {
                    JSONObject().put("id", it.id).put("revision", it.revision)
                })).put("dependencies",JSONArray(line.dependencies.map {
                    JSONObject().put("id",it.id).put("revision",it.revision)
                })))
        }
        // 当前产品只保留一个拾取会话，避免后台无限积累敏感记录。
        preferences.edit().clear().putString("latest", id).putString(id, rows.toString()).apply()
    }
    override suspend fun valid(refs: List<EvidenceRef>): Boolean {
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
