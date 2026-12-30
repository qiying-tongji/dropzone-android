// 暂存会话与运行检查点；代次校验阻止旧任务覆盖新回合，进程退出即丢失。
package com.bitocean.dropzone.ai

internal data class AgentRunToken(val sessionId: String, val generation: Long)

internal open class InMemoryAgentSessions : AgentSessions {
    protected val sessions = mutableMapOf<String, AgentSession>()
    @Synchronized fun create(id: String, goal: String, scope: AgentScope): AgentSession =
        create(id, goal, scope, AgentLimits())

    @Synchronized override fun create(id: String, goal: String, scope: AgentScope, limits: AgentLimits): AgentSession {
        require(id.isNotBlank() && goal.isNotBlank() && goal.length <= 8_000)
        require(id !in sessions)
        return AgentSession(id, goal, scope, limits, listOf(goal)).also { sessions[id] = it }
    }

    @Synchronized override fun get(id: String): AgentSession = requireNotNull(sessions[id])
    // 一次性替换目标、授权范围和检查点，不持久化半更新的追问。
    @Synchronized open fun follow(old: AgentSession, text: String, scope: AgentScope, prior: String) {
        check(get(old.id) === old && old.checkpoint.status in
            setOf(AgentStatus.Completed, AgentStatus.Limited, AgentStatus.WaitingUser))
        require(text.isNotBlank() && text.length <= 8000)
        val turn = (old.turn ?: TurnContext.from(old.goal)).next(text)
        val history = listOfNotNull(prior.takeIf { it.isNotBlank() }?.let {
            "上一轮助手：" + SearchDocumentBuilder.bound(it,240)
        }, text)
        sessions[old.id] = old.copy(goal=turn.goal(text), turn=turn, messages=history, scope=scope,
            generation=old.generation+1, checkpoint=AgentCheckpoint())
    }

    @Synchronized override fun isActive(token: AgentRunToken): Boolean = sessions[token.sessionId]?.let {
        it.generation == token.generation && it.checkpoint.status == AgentStatus.Running
    } == true

    // 开始或显式重试沿用原计数和耗时，不能靠返回页面获得新的预算。
    @Synchronized override fun begin(id: String): Pair<AgentRunToken, AgentSession> {
        val old = get(id)
        check(old.checkpoint.status in setOf(AgentStatus.Created, AgentStatus.Cancelled, AgentStatus.Failed))
        val next = old.copy(generation = old.generation + 1,
            checkpoint = old.checkpoint.copy(status = AgentStatus.Running, stop = AgentStop.None))
        sessions[id] = next
        return AgentRunToken(id, next.generation) to next
    }

    @Synchronized override fun publish(token: AgentRunToken, checkpoint: AgentCheckpoint): Boolean {
        val old = sessions[token.sessionId] ?: return false
        if (old.generation != token.generation || old.checkpoint.status != AgentStatus.Running) return false
        sessions[token.sessionId] = old.copy(checkpoint = checkpoint)
        return true
    }

    // 用户补充是新回合；只保留目标和有界用户消息，证据必须重新检索。
    @Synchronized override fun reply(id: String, message: String) {
        require(message.isNotBlank() && message.length <= 8_000)
        val old = get(id)
        check(old.checkpoint.status == AgentStatus.WaitingUser ||
            old.checkpoint.status == AgentStatus.Completed || old.checkpoint.status == AgentStatus.Limited)
        sessions[id] = old.copy(generation = old.generation + 1,
            messages = (old.messages + message).takeLast(4), checkpoint = AgentCheckpoint())
    }

    // 先失效代次；即使模型 SDK 不响应取消，迟到结果也不能发布。
    @Synchronized override fun cancel(id: String) {
        val old = get(id)
        // 返回页面不是取消已经结束的任务，保留原失败与已完成检查点。
        if(old.checkpoint.status !in setOf(AgentStatus.Created,AgentStatus.Running)) return
        sessions[id] = old.copy(generation = old.generation + 1,
            checkpoint = old.checkpoint.copy(status = AgentStatus.Cancelled, stop = AgentStop.Cancelled))
    }

    @Synchronized override fun remove(id: String) { sessions.remove(id) }
}
