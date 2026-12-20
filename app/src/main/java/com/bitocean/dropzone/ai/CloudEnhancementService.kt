// 百炼增强客户端：冻结精确上传包，一次授权一次请求，返回后再次复核来源。
package com.bitocean.dropzone.ai

import android.util.Base64
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID
import kotlinx.coroutines.*
import org.json.JSONObject

internal data class CloudPreview(val id: String, val summary: String, val bytes: Int,
    val content: String, val images: List<ByteArray> = emptyList())

internal class CloudEnhancementService(
    private val feature: AiFeature,
    private val sessions: PersistentAgentSessions,
    private val payloadBuilder: CloudPayloadBuilder,
    private val guard: OutboundConsentGuard
) {
    private val drafts = mutableMapOf<String, CloudRequestDraft>()
    private val grants = mutableMapOf<String, CloudGrant>()
    private val history = ArrayDeque<String>()

    @Synchronized private fun record(line: String) {
        history.addFirst(System.currentTimeMillis().toString() + ": " + line)
        while (history.size > 30) history.removeLast()
    }
    @Synchronized fun historySnapshot(): List<String> = history.toList()

    /** 只列举当前可读证据供逐条选择，尚不创建授权；须在 IO 调用。 */
    fun choices(sessionId: String): List<AgentEvidence> {
        val session = sessions.get(sessionId)
        val evidence = session.checkpoint.evidence.distinctBy { it.ref.id }
            .filter { runCatching { current(it.ref) }.isSuccess }.take(30)
        if(evidence.isNotEmpty()) return evidence
        // 模型不可用/没有命中时，由用户在本机选择资料，不能因此自动上传全库。
        return feature.memories.snapshot().items.asSequence()
            .filter { !it.hidden && it.id.toString() in session.scope.ids && feature.memories.readable(it) }
            .sortedByDescending { it.date }.take(1000).map { item ->
                val source = SearchDocumentBuilder.source(item)
                AgentEvidence(EvidenceRef(item.id.toString(),feature.memories.revision(item)),
                    SearchDocumentBuilder.bound(SearchDocumentBuilder.text(item),2000),source.display)
            }.toList()
    }

    fun prepare(sessionId: String, query: String, selected: Set<String>? = null,
                includeImages: Boolean = false): CloudPreview {
        check(feature.cloudEnhanced) { "请先在隐私设置中允许云端增强" }
        check(feature.cloudEndpoint.isNotBlank()) { "云端服务暂未开放，仍可使用本地拾取" }
        val session = sessions.get(sessionId)
        val evidence = choices(sessionId).filter { selected == null || it.ref.id in selected }
        check(evidence.isNotEmpty()) { "请选择至少一份可用资料" }
        check(evidence.size <= 10) { "一次最多选择 10 份资料" }
        val draft = payloadBuilder.build(sessionId, session.generation, feature.cloudEndpoint,
            CloudPurpose.Planning, evidence, query)
        val body = JSONObject(draft.payload.bytes().toString(Charsets.UTF_8))
        val rows = body.getJSONArray("evidence")
        val pixels = mutableMapOf<Long, String>()
        val pictures = mutableListOf<ByteArray>()
        for (index in 0 until rows.length()) {
            val row = rows.getJSONObject(index)
            val item = current(evidence[index].ref)
            if (includeImages && item.kind == "photo") {
                check(pictures.size < 5) { "一次最多选择 5 张图片" }
                val bytes = feature.images.read(item)
                pictures += bytes
                check(pictures.sumOf { it.size } <= 4 * 1024 * 1024) { "所选图片过大，请减少数量" }
                pixels[item.id] = feature.images.fingerprint(bytes)
                row.put("image", "data:image/jpeg;base64," + Base64.encodeToString(bytes, Base64.NO_WRAP))
            }
        }
        val encoded = body.toString().toByteArray()
        check(encoded.size <= 5 * 1024 * 1024) { "上传包过大，请减少所选图片" }
        val payload = CloudPayload(sessionId, session.generation, feature.cloudEndpoint,
            CloudPurpose.Planning, encoded, draft.payload.origins)
        val id = UUID.randomUUID().toString()
        synchronized(this) {
            drafts.filterValues { System.currentTimeMillis() - it.created >= 600_000 }.keys.toList().forEach(::revoke)
            check(drafts.size < 3) { "请先关闭其他上传预览" }
            drafts[id] = CloudRequestDraft(payload, pixels)
        }
        val content = buildString {
            append("问题：\n" + body.getString("query") + "\n")
            for (index in 0 until rows.length()) {
                val row = rows.getJSONObject(index)
                append("\n[" + row.getString("id") + "] " + row.getString("source") + "\n" + row.getString("excerpt") + "\n")
                if (row.has("image")) append("附带下方压缩图片（已去除原 EXIF）\n")
            }
        }
        val summary = "接收方：DropZone 本机网关 → 阿里云百炼（北京）\n用途：图文语义排序、阅读资料与回答/规划\n" +
            "资料 " + evidence.size + " 条，图片 " + pictures.size + " 张\n包含所选资料的编号与版本标识。只上传下方内容，不上传整个相册或全部会话。"
        record("创建预览；资料 " + evidence.size + " 条，图片 " + pictures.size + " 张")
        return CloudPreview(id, summary, payload.bytes().size, content, pictures)
    }

    private fun current(ref: EvidenceRef): com.bitocean.dropzone.Memory {
        val item = feature.memories.snapshot().items.firstOrNull { it.id.toString() == ref.id }
        check(item != null && !item.hidden && feature.memories.readable(item) &&
            feature.memories.revision(item) == ref.revision) { "资料已变化或访问权限已失效，请重新拾取" }
        return item
    }

    private fun validate(pending: CloudRequestDraft) {
        check(feature.cloudEnhanced) { "云端授权已关闭" }
        check(System.currentTimeMillis() - pending.created < 600_000) { "预览已过期" }
        guard.revalidate(pending.payload)
        pending.payload.origins.forEach { ref ->
            val item = current(ref)
            pending.pixels[item.id]?.let { expected ->
                check(feature.images.fingerprint(feature.images.read(item)) == expected) { "图片内容已变化，请重新确认" }
            }
        }
    }

    fun approve(previewId: String): CloudGrant {
        val pending = synchronized(this) { requireNotNull(drafts[previewId]) { "预览已失效" } }
        validate(pending)
        return guard.approve(pending.payload).also { grant ->
            synchronized(this) { grants[previewId] = grant }
            record("已同意本次上传")
        }
    }

    suspend fun send(previewId: String): CloudAnswer = withContext(Dispatchers.IO) {
        val (pending, grant) = synchronized(this@CloudEnhancementService) {
            requireNotNull(drafts[previewId]) { "预览已失效" } to
                requireNotNull(grants[previewId]) { "需要先确认上传内容" }
        }
        try {
            validate(pending)
            val bytes = ConsentCheckedCloudGateway(guard, CloudTransport { payload ->
                postJson(payload, previewId)
            }).send(pending.payload, grant)
            currentCoroutineContext().ensureActive()
            validate(pending)
            val json = JSONObject(bytes.toString(Charsets.UTF_8))
            val text = json.getString("answer")
            check(text.isNotBlank() && text.length <= 16000) { "云端回答格式不正确" }
            val ids = json.getJSONArray("sources")
            val refs = (0 until ids.length()).map { i ->
                pending.payload.origins.firstOrNull { it.id == ids.getString(i) }
                    ?: error("云端引用了未批准的来源")
            }.distinct()
            record("本次云端增强完成")
            CloudAnswer(text, refs, pending.payload.origins.toList())
        } catch (cancelled: CancellationException) { throw cancelled }
        finally { revoke(previewId) }
    }

    @Synchronized fun revoke(previewId: String) {
        grants.remove(previewId)?.let(guard::revoke)
        drafts.remove(previewId)
    }
    @Synchronized fun revokeAll() {
        guard.revokeAll(); grants.clear(); drafts.clear()
        record("已撤回待发送的云端授权")
    }

    private suspend fun postJson(payload: CloudPayload, requestId: String): ByteArray {
        val connection = (URL(payload.recipient).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"; instanceFollowRedirects = false
            connectTimeout = 15_000; readTimeout = 160_000; doOutput = true
            setRequestProperty("Content-Type", "application/json; charset=utf-8")
            setRequestProperty("X-Request-ID", requestId)
        }
        // 取消主动断开连接；上游可能已开始计费，但 App 不发布迟到结果。
        return suspendCancellableCoroutine { continuation ->
            continuation.invokeOnCancellation { connection.disconnect() }
            try {
                connection.outputStream.use { it.write(payload.bytes()) }
                val status = connection.responseCode
                val stream = if (status in 200..299) connection.inputStream else connection.errorStream
                val bytes = stream?.use { input ->
                    java.io.ByteArrayOutputStream().use { output ->
                        val buffer = ByteArray(8192)
                        while(true) {
                            val count = input.read(buffer)
                            if(count < 0) break
                            check(output.size() + count <= 256 * 1024) { "云端响应过大" }
                            output.write(buffer,0,count)
                        }
                        output.toByteArray()
                    }
                } ?: byteArrayOf()
                if (status !in 200..299) {
                    val code = runCatching { JSONObject(bytes.toString(Charsets.UTF_8)).optString("error") }.getOrDefault("")
                    error(when(code) {
                        "provider_authentication_failed" -> "云端服务认证失败，请联系服务维护者"
                        "provider_permission_denied", "provider_model_unavailable" -> "云端模型暂不可用，请稍后重试"
                        "request_budget_exceeded", "provider_rate_limited" -> "云端请求较多，请稍后重试"
                        else -> "云端增强暂未完成，请重新确认后重试"
                    })
                }
                continuation.resumeWith(Result.success(bytes))
            } catch (failure: Exception) {
                continuation.resumeWith(Result.failure(IllegalStateException(
                    if(failure is IllegalStateException) failure.message else "无法连接云端服务，请稍后重试")))
            } finally { connection.disconnect() }
        }
    }
}
