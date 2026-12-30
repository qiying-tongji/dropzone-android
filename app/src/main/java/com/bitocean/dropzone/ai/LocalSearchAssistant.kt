// 本地助手适配：将持久会话与受控 Agent 暴露给可替换的页面接口。
package com.bitocean.dropzone.ai

import com.bitocean.dropzone.SearchAssistant
import java.util.UUID

internal class LocalSearchAssistant(
    private val feature: AiFeature,
    private val sessions: AgentSessions,
    private val agent: MemoryAgent
) : SearchAssistant {
    override fun available(): Boolean = feature.chatReady

    override fun checkpoint(sessionId: String): AgentCheckpoint? =
        runCatching { sessions.get(sessionId).checkpoint }.getOrNull()

    override suspend fun create(goal: String, scope: AgentScope): String {
        check(available()) { "本地 AI 助手不可用" }
        val id = UUID.randomUUID().toString()
        sessions.create(id, goal, scope)
        return id
    }

    override suspend fun run(sessionId: String): AgentCheckpoint = feature.foreground { agent.run(sessionId) }

    override suspend fun reply(sessionId: String, message: String) {
        sessions.reply(sessionId, message)
    }

    override fun cancel(sessionId: String) {
        runCatching { sessions.cancel(sessionId) }
        feature.runtime.cancelGeneration()
    }

    override fun drop(sessionId: String) {
        sessions.remove(sessionId)
    }
}
