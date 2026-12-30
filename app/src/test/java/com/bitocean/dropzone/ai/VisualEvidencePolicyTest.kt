// 对照完整、部分、冲突和空证据，验证拒答不会占用生成预算。
package com.bitocean.dropzone.ai

import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

class VisualEvidencePolicyTest {
    private fun photo(id: String, text: String) = AgentEvidence(EvidenceRef(id, "1"),
        "AI视觉观察（未经核实）：$text", "相册照片", sourceKind = "photo.album")
    private val bird = photo("1", "天空中飞过一只鸟")
    private val bank = photo("2", "河边停着汽车")
    private val both = photo("3", "一只鸟站在河边")
    private fun select(goal: String, vararg photos: AgentEvidence) =
        VisualEvidencePolicy.forAnswer(AgentContext(goal, emptyList(), emptyList(), photos.toList())).evidence

    @Test fun visualConditionsMustBeSupportedByTheSamePicture() {
        assertEquals(listOf(both), select("帮我找一下水边的鸟的照片", bird, bank, both))
        assertTrue(select("水边的鸟", photo("4", "一只鸟不在水边")).isEmpty())
        assertTrue(select("水边的鸟", photo("4","一只鸟\nOCR：水边的鸟")).isEmpty())
    }

    @Test fun attributeAndExclusionAreChecked() {
        val portrait = photo("5", "黑白人像")
        assertEquals(listOf(portrait), select("黑白照片中的人物", portrait, photo("6", "彩色人物")))
        assertTrue(select("狗而不是猫", photo("7", "一只狗和一只猫")).isEmpty())
    }

    @Test fun explicitPhotoRequestCannotUseASeparateNoteAsProof() {
        val note = bank.copy(sourceKind = "text", text = "正文：水边的鸟")
        assertEquals(listOf(both), select("帮我找水边的鸟的照片", note, bird, both))
        assertTrue(select("水边的鸟", photo("8","水边有树。另一幅图有鸟。")).isEmpty())
        assertTrue(select("水边的鸟", photo("9","水边没有一只鸟")).isEmpty())
    }

    @Test fun explicitAbsenceIsNotAConflictButPositiveMentionsAre() {
        val dog = photo("6","画面有一只狗，没有猫")
        val conflict = photo("7","左边有一只狗，没有猫。右边有一只猫")
        assertEquals(listOf(dog), select("狗而不是猫", dog, conflict))
    }

    @Test fun ordinarySearchAndPlanningKeepTheirContext() {
        for (goal in listOf("我吃过的美食", "结合水边的鸟规划行程", "那张呢", "水边的鸟或猫"))
            assertEquals(listOf(bird), select(goal, bird))
    }

    @Test fun partialResultsAskForCluesBeforeComposition() = runTest {
        val sessions = InMemoryAgentSessions()
        sessions.create("s", "水边的鸟", AgentScope(setOf("1", "2"), "r"))
        val model = object : AgentDecisionModel {
            override suspend fun decide(context: AgentContext) = AgentDecision.Finish
            override suspend fun compose(context: AgentContext): AgentAnswer = error("不应调用生成")
        }
        val source = object : AgentMemorySource {
            override suspend fun search(query: AgentQuery, scope: AgentScope) = listOf(bird, bank)
            override suspend fun read(ref: EvidenceRef, scope: AgentScope) = null
            override suspend fun isCurrent(ref: EvidenceRef, scope: AgentScope) = true
        }
        val result = MemoryAgent(model, source, sessions, bootstrapSearch = true).run("s")
        assertEquals(AgentStatus.WaitingUser, result.status)
        assertEquals(0, result.counters.compose)
        assertNull(result.answer)
    }
}
