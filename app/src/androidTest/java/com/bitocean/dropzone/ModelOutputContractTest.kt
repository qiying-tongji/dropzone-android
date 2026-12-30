// 在 Android 的真实 JsonReader 上验证输出边界、来源编号与工具上下文；全程只用合成资料。
package com.bitocean.dropzone

import com.bitocean.dropzone.ai.*
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class ModelOutputContractTest {
    @Test fun simpleSummaryKeepsUsefulCachedCaptionsAndDoesNotForceManyReferences() {
        val rows=(1..10).map { AgentEvidence(EvidenceRef("$it","v1"),if(it==10) "AI视觉观察：合成食物照片" else "画面标签：食物","相册") }
        val prompt=AgentModelPrompts.answer(AgentContext("我吃过的美食",emptyList(),emptyList(),rows))
        assertTrue(prompt.evidence.size<=3)
        assertTrue(prompt.evidence.any { it.ref.id=="10" })
        assertEquals(prompt.evidence.map { it.ref }.toSet(),prompt.citations.values.toSet())
    }
    @Test fun insufficientEvidenceDoesNotForceAnInventedCitationOrPositiveClaim() {
        val answer=ModelJson.answer("""{"answer":"不应直接采用的模型断言","sources":[],"status":"insufficient"}""",emptyMap())
        assertTrue(answer.insufficient)
        assertTrue(answer.sources.isEmpty())
        assertFalse(answer.text.contains("模型断言"))
    }
    private val ref = EvidenceRef("real-synthetic-id", "v1")
    private val citations = mapOf("E1" to ref)
    private fun rejected(raw: String) {
        try { ModelJson.answer(raw, citations); fail("不合法输出不应通过") }
        catch (_: ModelContractException) { }
    }

    @Test fun wholeJsonFencesAreAcceptedWithoutChangingAnswerOrReferences() {
        val raw = """{"answer":"合成答案，含大括号{}与代码符号```","sources":["E1"]}"""
        val expected = ModelJson.answer(raw, citations)
        assertEquals(listOf(ref), expected.sources)
        for (fence in listOf("```json\n$raw\n```", "```JSON\r\n$raw\r\n```", "```\n$raw\n```")) {
            assertEquals(expected, ModelJson.answer(fence, citations))
        }
    }

    @Test fun prosePartialJsonDuplicateKeysAndWrongTypesAreRejected() {
        listOf(
            "说明：{\"answer\":\"答案\",\"sources\":[\"E1\"]}",
            "{\"answer\":\"答案\",\"sources\":[\"E1\"]} 后续说明",
            "{\"answer\":\"答案\",\"sources\":[\"E1\"]}{}",
            "```json\n{\"answer\":\"答案\",\"sources\":[\"E1\"]}",
            "{\"answer\":\"答案\",\"sources\":[\"E1\"]",
            "{\"answer\":\"a\",\"answer\":\"b\",\"sources\":[\"E1\"]}",
            "{\"answer\":3,\"sources\":[\"E1\"]}",
            "{\"answer\":\"答案\",\"sources\":[1]}",
            "{\"answer\":\"答案\",\"sources\":null}",
            "{\"answer\":\"答案\"}",
            "{\"answer\":\"答案\",\"sources\":[\"E1\"],\"extra\":\"x\"}",
            "{answer:'答案',sources:['E1']}"
        ).forEach(::rejected)
    }

    @Test fun onlyExactCurrentCitationAliasesCanBecomeSources() {
        for (ids in listOf("[]", "[\"unknown\"]", "[\"合成便签\"]", "[\"real-synthetic-id\"]",
            "[\"E1\",\"E1\"]", "[\"E1\",\"E2\"]")) {
            rejected("{\"answer\":\"答案\",\"sources\":$ids}")
        }
    }

    @Test fun visualFieldsStayRequiredAndTyped() {
        val observation = ModelJson.visual("```json\n{\"description\":\"合成图片\",\"uncertainties\":[]}\n```")
        assertEquals("合成图片", observation.description)
        val structured = ModelJson.visual("""{"description":"湖边","entities":["鸟"],"facts":["鸟站在石头上"],"uncertainties":["地点"]}""")
        assertEquals(listOf("鸟"), structured.entities)
        assertEquals(listOf("鸟站在石头上"), structured.facts)
        assertEquals(listOf("地点"), structured.uncertainties)
        for (raw in listOf("{\"description\":\"合成图片\"}", "{\"description\":\"\",\"uncertainties\":[]}",
            "{\"description\":\"合成图片\",\"uncertainties\":[true]}")) {
            try { ModelJson.visual(raw); fail("视觉契约不能被默认字段掩盖") }
            catch (_: ModelContractException) { }
        }
    }

    @Test fun promptsExposeReadsAndOnlyMapActuallyProvidedEvidence() {
        val item = AgentEvidence(ref, "合成内容", "合成便签", "2026-05-12")
        val context = AgentContext("合成问题", emptyList(), listOf(AgentObservation("read", listOf(item))), listOf(item))
        val decision = AgentModelPrompts.decision(context)
        val json = JSONObject(decision.text.substringAfter('\n'))
        assertTrue(json.getJSONArray("evidence").getJSONObject(0).getBoolean("read_done"))
        assertEquals("read", json.getJSONArray("observations").getJSONObject(0).getString("tool"))
        assertEquals(ref.id, json.getJSONArray("observations").getJSONObject(0).getJSONArray("ids").getString(0))
        val many = context.copy(evidence = (1..20).map { item.copy(ref = EvidenceRef("合成编号$it", "v1"), text = "长内容".repeat(100)) })
        for (correction in listOf(false, true)) {
            val prompt = AgentModelPrompts.answer(many, correction)
            assertTrue(prompt.text.toByteArray().size <= 2200)
            assertTrue(prompt.evidence.size < 20)
            assertEquals(prompt.evidence.map { it.ref }.toSet(), prompt.citations.values.toSet())
            val payload = JSONObject(prompt.text.substringAfter('\n')).getJSONArray("evidence")
            assertEquals(prompt.citations.keys, (0 until payload.length()).map { payload.getJSONObject(it).getString("id") }.toSet())
        }
    }
}
