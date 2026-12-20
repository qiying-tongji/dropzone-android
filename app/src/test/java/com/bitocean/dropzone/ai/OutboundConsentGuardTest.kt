// 验证未批准零传输、精确内容绑定、仅本地资料和撤回；所有传输均为内存替身。
package com.bitocean.dropzone.ai

import kotlinx.coroutines.launch
import kotlinx.coroutines.test.*
import org.junit.Assert.*
import org.junit.Test

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class OutboundConsentGuardTest {
    private val ref = EvidenceRef("shot", "v1")
    private var clock = 1_000L
    private var generation = 1L
    private var latest: EvidenceAccess? = EvidenceAccess(ref, CloudPrivacy.RequireApproval)
    private var sends = 0
    private fun guard() = OutboundConsentGuard({ latest }, { generation }, { clock }, ttlMillis = 100)
    private fun payload(
        body: String = "已裁剪的图片字节", recipient: String = "dropzone+bailian",
        purpose: CloudPurpose = CloudPurpose.ImageReview, revision: EvidenceRef = ref
    ) = CloudPayload("s", generation, recipient, purpose, body.toByteArray(), setOf(revision))
    private fun gateway(guard: OutboundConsentGuard) = ConsentCheckedCloudGateway(guard) {
        sends++; "response".toByteArray()
    }
    private suspend fun denied(block: suspend () -> Unit) {
        try { block(); fail("应拒绝传输") } catch (_: IllegalStateException) { }
    }

    @Test fun noGrantNeverTouchesTransport() = runTest {
        val guard = guard()
        denied { gateway(guard).send(payload(), null) }
        assertEquals(0, sends)
    }

    @Test fun exactApprovedPayloadCanBeSentOnlyOnce() = runTest {
        val guard = guard()
        val payload = payload()
        val grant = guard.approve(payload)
        assertEquals("response", gateway(guard).send(payload, grant).toString(Charsets.UTF_8))
        denied { gateway(guard).send(payload, grant) }
        assertEquals(1, sends)
    }

    @Test fun changingTheActualBytesNeedsAnotherApproval() = runTest {
        val guard = guard()
        val grant = guard.approve(payload())
        denied { gateway(guard).send(payload(body = "另一张图片"), grant) }
        assertEquals(0, sends)
    }

    @Test fun changingPurposeCannotReuseImageReviewApproval() = runTest {
        val guard = guard()
        val grant = guard.approve(payload())
        denied { gateway(guard).send(payload(purpose = CloudPurpose.Planning), grant) }
        assertEquals(0, sends)
    }

    @Test fun changingRecipientCannotReuseApproval() = runTest {
        val guard = guard()
        val grant = guard.approve(payload())
        denied { gateway(guard).send(payload(recipient = "another-provider"), grant) }
        assertEquals(0, sends)
    }

    @Test fun neverCloudBlocksEvenExplicitApproval() = runTest {
        latest = EvidenceAccess(ref, CloudPrivacy.NeverCloud)
        val guard = guard()
        denied { guard.approve(payload()) }
        assertEquals(0, sends)
    }

    @Test fun missingAccessFailsClosed() = runTest {
        latest = null
        denied { guard().approve(payload()) }
        assertEquals(0, sends)
    }

    @Test fun becomingPrivateAfterApprovalBlocksTheSend() = runTest {
        val guard = guard()
        val payload = payload()
        val grant = guard.approve(payload)
        latest = EvidenceAccess(ref, CloudPrivacy.NeverCloud)
        denied { gateway(guard).send(payload, grant) }
        assertEquals(0, sends)
    }

    @Test fun aDerivedPayloadMustCheckEveryDeclaredOrigin() = runTest {
        val privateRef = EvidenceRef("chat", "v1")
        val guard = OutboundConsentGuard(
            { id -> if (id == "shot") EvidenceAccess(ref, CloudPrivacy.RequireApproval)
                else EvidenceAccess(privateRef, CloudPrivacy.NeverCloud) },
            { generation }, { clock })
        val summary = CloudPayload("s", generation, "dropzone+bailian", CloudPurpose.Planning,
            "图片和聊天生成的摘要".toByteArray(), setOf(ref, privateRef))
        denied { guard.approve(summary) }
        assertEquals(0, sends)
    }

    @Test fun updatedEvidenceInvalidatesOldApproval() = runTest {
        val guard = guard()
        val payload = payload()
        val grant = guard.approve(payload)
        latest = EvidenceAccess(ref.copy(revision = "v2"), CloudPrivacy.RequireApproval)
        denied { gateway(guard).send(payload, grant) }
        assertEquals(0, sends)
    }

    @Test fun aNewSessionGenerationInvalidatesApproval() = runTest {
        val guard = guard()
        val payload = payload()
        val grant = guard.approve(payload)
        generation++
        denied { gateway(guard).send(payload, grant) }
        assertEquals(0, sends)
    }

    @Test fun approvalExpiresAtItsBoundary() = runTest {
        val guard = guard()
        val payload = payload()
        val grant = guard.approve(payload)
        clock += 100
        denied { gateway(guard).send(payload, grant) }
        assertEquals(0, sends)
    }

    @Test fun revokingApprovalBlocksTransmission() = runTest {
        val guard = guard()
        val payload = payload()
        val grant = guard.approve(payload)
        guard.revoke(grant)
        denied { gateway(guard).send(payload, grant) }
        assertEquals(0, sends)
    }

    @Test fun closingCloudAccessRevokesAllOutstandingApprovals() = runTest {
        val guard = guard()
        val payload = payload()
        val grant = guard.approve(payload)
        guard.revokeAll()
        denied { gateway(guard).send(payload, grant) }
        assertEquals(0, sends)
    }

    @Test fun payloadTakesItsOwnByteAndOriginCopies() = runTest {
        val guard = guard()
        val bytes = byteArrayOf(1, 2)
        val refs = mutableSetOf(ref)
        val payload = CloudPayload("s", generation, "dropzone+bailian", CloudPurpose.ImageReview, bytes, refs)
        val grant = guard.approve(payload)
        bytes[0] = 9
        refs.clear()
        payload.bytes()[0] = 8
        assertArrayEquals(byteArrayOf(1, 2), payload.bytes())
        assertEquals(setOf(ref), payload.origins)
        gateway(guard).send(payload, grant)
        assertEquals(1, sends)
    }

    @Test fun aCancelledCoroutineDoesNotConsumeOrSend() = runTest {
        val guard = guard()
        val payload = payload()
        val grant = guard.approve(payload)
        val task = launch { gateway(guard).send(payload, grant) }
        task.cancel()
        task.join()
        assertEquals(0, sends)
        gateway(guard).send(payload, grant)
        assertEquals(1, sends)
    }

    @Test fun lengthPrefixedFingerprintSeparatesAmbiguousInputs() {
        assertNotEquals(ContentFingerprint.strings(listOf("ab", "c")),
            ContentFingerprint.strings(listOf("a", "bc")))
    }

    @Test fun payloadBuilderProducesBoundedDraftForApprovalPreview() {
        val evidence = listOf(
            AgentEvidence(ref, "这是截图内容", "聊天记录", sourceKind = "chat.note", sourceRef = "chat-1"),
            AgentEvidence(EvidenceRef("p2", "v1"), "这是照片描述", "相册照片", sourceKind = "photo.album", sourceRef = "asset-2")
        )
        val draft = LocalCloudPayloadBuilder.build(
            sessionId = "s", generation = generation, recipient = "dropzone+bailian",
            purpose = CloudPurpose.Planning, evidence = evidence, query = "帮我总结旅行计划"
        )
        assertTrue(draft.bytes > 0)
        assertTrue(draft.summary.contains("资料:2") || draft.summary.contains("资料：2"))
        assertEquals(setOf(ref, EvidenceRef("p2", "v1")), draft.payload.origins)
    }
}
