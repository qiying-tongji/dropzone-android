// 将一次用户批准绑定到实际上传字节、目的、来源版本与接收方。
package com.bitocean.dropzone.ai

import java.util.UUID
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

internal enum class CloudPurpose { ImageReview, Planning, Embedding }
internal enum class CloudPrivacy { RequireApproval, NeverCloud }

internal data class EvidenceAccess(val ref: EvidenceRef, val privacy: CloudPrivacy)

// 调用者必须提供完整来源依赖；守卫不能从任意文本自动证明没有隐私信息。
internal class CloudPayload(
    val sessionId: String,
    val generation: Long,
    val recipient: String,
    val purpose: CloudPurpose,
    encodedBody: ByteArray,
    origins: Set<EvidenceRef>
) {
    private val body = encodedBody.copyOf()
    val origins: Set<EvidenceRef> = origins.toSet()
    init {
        require(sessionId.isNotBlank() && generation >= 0 && recipient.isNotBlank())
        require(body.isNotEmpty() && body.size <= 5 * 1024 * 1024)
        require(this.origins.size <= 100)
    }
    fun bytes(): ByteArray = body.copyOf()
    val fingerprint: String = ContentFingerprint.fields(
        listOf(sessionId.toByteArray(), generation.toString().toByteArray(),
            recipient.toByteArray(), purpose.name.toByteArray(), body) +
            this.origins.sortedWith(compareBy<EvidenceRef> { it.id }.thenBy { it.revision })
                .flatMap { listOf(it.id.toByteArray(), it.revision.toByteArray()) })
}

internal class CloudGrant internal constructor(
    val id: String, val fingerprint: String, val expiresAtMillis: Long
)

internal class OutboundConsentGuard(
    private val access: (String) -> EvidenceAccess?,
    private val currentGeneration: (String) -> Long?,
    private val nowMillis: () -> Long = System::currentTimeMillis,
    private val ttlMillis: Long = 10 * 60_000
) {
    private val grants = mutableMapOf<String, CloudGrant>()
    init { require(ttlMillis in 1..10 * 60_000L) }

    private fun validate(payload: CloudPayload) {
        check(currentGeneration(payload.sessionId) == payload.generation) { "会话已变化，请重新确认" }
        for (origin in payload.origins) {
            val latest = access(origin.id)
            check(latest?.ref == origin && latest.privacy == CloudPrivacy.RequireApproval) {
                "来源已变化、不可访问或被标记为仅本地"
            }
        }
    }

    // 仅在 UI 展示这份精确上传包并收到用户明确同意之后调用。
    @Synchronized fun approve(payload: CloudPayload): CloudGrant {
        validate(payload)
        val now = nowMillis()
        grants.entries.removeAll { it.value.expiresAtMillis <= now }
        return CloudGrant(UUID.randomUUID().toString(), payload.fingerprint, now + ttlMillis)
            .also { grants[it.id] = it }
    }

    // 一次授权只准入一次发送尝试；重试和新内容都不能自动扩大批准范围。
    @Synchronized fun consume(grant: CloudGrant?, payload: CloudPayload) {
        check(grant != null && grants[grant.id] == grant) { "需要用户批准上传" }
        check(nowMillis() < grant.expiresAtMillis) { "批准已过期" }
        check(payload.fingerprint == grant.fingerprint) { "上传内容、用途或接收方已变化" }
        validate(payload)
        grants.remove(grant.id)
    }

    @Synchronized fun revoke(grant: CloudGrant) { grants.remove(grant.id) }
    @Synchronized fun revokeAll() { grants.clear() }

    // 响应显示前再次复核，资料在网络等待期间发生变化时丢弃答案。
    @Synchronized fun revalidate(payload: CloudPayload) { validate(payload) }
}

internal fun interface CloudTransport {
    suspend fun send(payload: CloudPayload): ByteArray
}

internal class ConsentCheckedCloudGateway(
    private val guard: OutboundConsentGuard,
    private val transport: CloudTransport
) {
    // 这里是唯一传输入口；未批准时 transport 不应被触及。
    suspend fun send(payload: CloudPayload, grant: CloudGrant?): ByteArray {
        currentCoroutineContext().ensureActive()
        guard.consume(grant, payload)
        currentCoroutineContext().ensureActive()
        return transport.send(payload)
    }
}
