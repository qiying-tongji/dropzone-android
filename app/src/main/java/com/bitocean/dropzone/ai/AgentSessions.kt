package com.bitocean.dropzone.ai

internal interface AgentSessions {
    fun create(id: String, goal: String, scope: AgentScope, limits: AgentLimits = AgentLimits()): AgentSession
    fun get(id: String): AgentSession
    fun isActive(token: AgentRunToken): Boolean
    fun begin(id: String): Pair<AgentRunToken, AgentSession>
    fun publish(token: AgentRunToken, checkpoint: AgentCheckpoint): Boolean
    fun reply(id: String, message: String)
    fun cancel(id: String)
    fun remove(id: String)
}
