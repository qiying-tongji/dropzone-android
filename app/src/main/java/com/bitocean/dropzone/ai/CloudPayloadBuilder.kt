// 构建有来源依赖的精确文本上传包；图片由增强服务按用户选择追加后整体批准。
package com.bitocean.dropzone.ai

internal data class CloudPayloadDraft(
    val payload: CloudPayload,
    val summary: String,
    val bytes: Int
)

internal interface CloudPayloadBuilder {
    fun build(
        sessionId: String,
        generation: Long,
        recipient: String,
        purpose: CloudPurpose,
        evidence: List<AgentEvidence>,
        query: String
    ): CloudPayloadDraft
}

internal object LocalCloudPayloadBuilder : CloudPayloadBuilder {
    private fun jsonEscape(text: String): String = buildString(text.length + 8) {
        for (ch in text) when (ch) {
            '\\' -> append("\\\\")
            '"' -> append("\\\"")
            '\n' -> append("\\n")
            '\r' -> append("\\r")
            '\t' -> append("\\t")
            else -> if(ch < ' ') append("\\u%04x".format(ch.code)) else append(ch)
        }
    }
    override fun build(
        sessionId: String,
        generation: Long,
        recipient: String,
        purpose: CloudPurpose,
        evidence: List<AgentEvidence>,
        query: String
    ): CloudPayloadDraft {
        require(query.isNotBlank())
        require(evidence.isNotEmpty() && evidence.size <= 10)
        val scoped = evidence.distinctBy { it.ref.id }
        val rows = scoped.joinToString(",") {
            """{"id":"${jsonEscape(it.ref.id)}","revision":"${jsonEscape(it.ref.revision)}","source":"${jsonEscape(it.source.take(64))}","excerpt":"${jsonEscape(SearchDocumentBuilder.bound(it.text, 2000))}"}"""
        }
        val body = """{"query":"${jsonEscape(SearchDocumentBuilder.bound(query, 4000))}","evidence":[$rows]}"""
            .toByteArray()
        val origins = scoped.map { it.ref }.toSet()
        val payload = CloudPayload(sessionId, generation, recipient, purpose, body, origins)
        val summary = "用途:${purpose.name}，资料:${origins.size} 条，接收方:${recipient}"
        return CloudPayloadDraft(payload, summary, body.size)
    }
}
