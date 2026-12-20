// 在隔离测试库验证云端审批与百炼真链路；真实请求须显式传 cloudSmoke=true。
package com.bitocean.dropzone

import android.content.ContentValues
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.bitocean.dropzone.ai.*
import kotlinx.coroutines.runBlocking
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class CloudBailianPlatformTest {
    private lateinit var context: TestDataContext
    private lateinit var store: Store
    private lateinit var feature: AiFeature
    private lateinit var sessions: PersistentAgentSessions
    private lateinit var service: CloudEnhancementService
    private lateinit var ref: EvidenceRef
    private var id = 0L

    @Before fun setup() {
        context = TestDataContext(ApplicationProvider.getApplicationContext())
        store = Store(context)
        feature = AiFeature(context,store,PhotoLibrary(context,store))
        sessions = PersistentAgentSessions(context)
        id = store.save("text","合成日本攻略","虚构行程：东京两天、京都两天、大阪一天。")
        ref = EvidenceRef(id.toString(),feature.memories.revision(store.get(id)!!))
        sessions.create("synthetic-session","按虚构资料安排五日日本旅行",AgentScope(setOf(ref.id),"fixture"))
        val token = sessions.begin("synthetic-session").first
        sessions.publish(token,AgentCheckpoint(status=AgentStatus.Completed,
            counters=AgentCounters(decisions=2,tools=2,searches=1),
            evidence=listOf(AgentEvidence(ref,"虚构行程：东京两天、京都两天、大阪一天。","合成测试资料")),
            answer=AgentAnswer("合成回答",listOf(ref))))
        val guard = OutboundConsentGuard(access = { key ->
            store.get(key.toLong())?.let { EvidenceAccess(EvidenceRef(key,feature.memories.revision(it)),CloudPrivacy.RequireApproval) }
        },currentGeneration=sessions::generation)
        service = CloudEnhancementService(feature,sessions,LocalCloudPayloadBuilder,guard)
        feature.setCloudEnhanced(true)
    }
    @After fun cleanup() { service.revokeAll(); store.close(); context.clean() }

    @Test fun unapprovedRequestNeverReachesTransport() = runBlocking {
        val preview = service.prepare("synthetic-session","合成五日行程",setOf(ref.id))
        assertTrue(preview.content.contains("虚构行程"))
        try { service.send(preview.id); fail("未同意不得联网") } catch(_: IllegalArgumentException) { }
    }

    @Test fun editedEvidenceInvalidatesApproval() {
        val preview = service.prepare("synthetic-session","合成五日行程",setOf(ref.id))
        store.update(id,ContentValues().apply { put("body","资料已修改") })
        try { service.approve(preview.id); fail("资料变更后不得批准旧包") } catch(_: IllegalStateException) { }
    }

    @Test fun closedCloudInvalidatesPendingUpload() {
        val preview = service.prepare("synthetic-session","合成五日行程",setOf(ref.id))
        feature.setCloudEnhanced(false)
        try { service.approve(preview.id); fail("关闭后不得批准") } catch(_: IllegalStateException) { }
    }

    @Test fun checkpointRestoresEvidenceAndCounters() {
        val restored = PersistentAgentSessions(context).get("synthetic-session")
        assertEquals(listOf(ref),restored.checkpoint.evidence.map { it.ref })
        assertEquals(2,restored.checkpoint.counters.decisions)
        assertEquals(1,restored.checkpoint.counters.searches)
    }

    @Test fun missingLocalModelEvidenceCanBeSelectedManuallyWithoutUpload() {
        sessions.create("manual-session","手动选择合成资料",AgentScope(setOf(ref.id),"manual"))
        val choices=service.choices("manual-session")
        assertEquals(listOf(ref),choices.map { it.ref })
        val preview=service.prepare("manual-session","根据这份合成资料给建议",setOf(ref.id))
        assertTrue(preview.content.contains("虚构行程"))
        service.revoke(preview.id)
    }

    @Test fun approvedSyntheticEvidenceReturnsBailianAnswer() = runBlocking {
        Assume.assumeTrue("仅显式本机网关联调执行",
            InstrumentationRegistry.getArguments().getString("cloudSmoke") == "true")
        val preview = service.prepare("synthetic-session","这是虚构测试，请按资料简短建议五日行程并标明来源。",setOf(ref.id))
        service.approve(preview.id)
        val answer = service.send(preview.id)
        assertTrue(answer.text.isNotBlank())
        assertTrue(answer.sources.all { it == ref })
        assertEquals(listOf(ref),answer.origins)
        println("BAILIAN_ANDROID_PASS citations=" + answer.sources.size + " characters=" + answer.text.length)
    }
}
