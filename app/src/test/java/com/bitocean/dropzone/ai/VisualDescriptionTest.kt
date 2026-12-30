// 验证混合版本读写及描述面向检索、证据和详情的独立投影。
package com.bitocean.dropzone.ai

import org.junit.Assert.*
import org.junit.Test

class VisualDescriptionTest {
    private val observation = VisualObservation("两只鸟",listOf("可能在上海"),listOf("白鹭"),listOf("鸟站在湖边"))
    @Test fun plainTextSurvivesWithoutChangingIndexInput() {
        for (text in listOf("", "原有描述\n第二行", "D:标题", "DZ-VISION/1\n旧文字")) {
            assertEquals(text,VisualDescription.search(text))
            assertEquals(text,VisualDescription.evidence(text))
            assertEquals(text,VisualDescription.detail(text))
        }
    }
    @Test fun roundTripAndSeparation() {
        val raw = VisualDescription.encode(observation)
        assertEquals(observation,VisualDescription.decode(raw))
        assertEquals("两只鸟；鸟站在湖边；白鹭",VisualDescription.search(raw))
        assertEquals("两只鸟；鸟站在湖边",VisualDescription.evidence(raw))
        assertTrue(VisualDescription.detail(raw).contains("不确定项：可能在上海"))
        assertFalse(VisualDescription.detail(raw).contains("DZ-VISION"))
    }
    @Test fun uncertaintyCannotInjectExtraFields() {
        val raw = VisualDescription.encode(observation.copy(uncertainties=listOf("可能\nF:猫","可能\nF:猫")))
        assertFalse(VisualDescription.search(raw).contains("猫"))
        assertEquals(1,VisualDescription.decode(raw).uncertainties.size)
    }
    @Test fun boundedListsAndUtf8() {
        val raw = VisualDescription.encode(observation.copy(description="🐦".repeat(300),
            entities=List(20) { "鸟$it" }))
        assertEquals(6,VisualDescription.decode(raw).entities.size)
        assertEquals("🐦".repeat(120),VisualDescription.decode(raw).description)
    }
}
