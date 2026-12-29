// 验证中文查询拆分为对象、属性/场景/动作子条件与否定排除项。
package com.bitocean.dropzone.ai

import org.junit.Assert.*
import org.junit.Test

class QueryConditionsTest {
    private fun conditions(query: String) = QueryConditionParser.parse(query).conditions
    private fun exclusions(query: String) = QueryConditionParser.parse(query).exclusions

    @Test fun singleObjectQueryNeedsNoDecomposition() {
        val parsed = QueryConditionParser.parse("狮子")
        assertEquals("狮子", parsed.positive)
        assertEquals(listOf("狮子"), parsed.conditions)
        assertTrue(parsed.exclusions.isEmpty())
        assertFalse(parsed.rerank)
    }

    @Test fun attributesAndScenesSplitIntoKeyConditions() {
        assertEquals(listOf("黑白", "照片", "人物"), conditions("黑白照片中的人物"))
        assertEquals(listOf("水边", "鸟"), conditions("水边的鸟"))
        assertEquals(listOf("花朵", "蝴蝶"), conditions("花朵上的蝴蝶"))
        assertEquals(listOf("正在转弯", "赛车"), conditions("正在转弯的赛车"))
        assertEquals(listOf("红色", "花"), conditions("红色的花"))
        assertEquals(listOf("草地", "棕色", "马"), conditions("草地上的棕色马"))
        assertEquals(listOf("海边", "落日", "剪影"), conditions("海边落日的剪影"))
        assertEquals(listOf("桥", "河水"), conditions("桥旁边的河水"))
        assertEquals(listOf("尖顶", "城堡"), conditions("带尖顶的城堡"))
        assertEquals(listOf("深色背景", "动物"), conditions("深色背景下的动物"))
        assertEquals(listOf("飞在蓝天", "飞机"), conditions("飞在蓝天上的飞机"))
        assertEquals(listOf("停在站台", "火车"), conditions("停在站台的火车"))
        assertEquals(listOf("狮子", "老虎"), conditions("狮子和老虎"))
    }

    @Test fun negationSeparatesPositiveAndExcludedTerms() {
        val dog = QueryConditionParser.parse("狗而不是猫")
        assertEquals("狗", dog.positive)
        assertEquals(listOf("狗"), dog.conditions)
        assertEquals(listOf("猫"), dog.exclusions)
        assertTrue(dog.rerank)
        assertEquals(listOf("船帆"), conditions("船帆而不是船身"))
        assertEquals(listOf("船身"), exclusions("船帆而不是船身"))
        assertEquals(listOf("瀑布"), conditions("瀑布而不是海浪"))
        assertEquals(listOf("海浪"), exclusions("瀑布而不是海浪"))
        assertEquals(listOf("公交车"), conditions("公交车而不是火车"))
        assertEquals(listOf("火车"), exclusions("公交车而不是火车"))
    }

    @Test fun leadingNegationKeepsOnlyExcludedTerms() {
        val parsed = QueryConditionParser.parse("而不是猫")
        assertEquals("", parsed.positive)
        assertTrue(parsed.conditions.isEmpty())
        assertEquals(listOf("猫"), parsed.exclusions)
        assertTrue(parsed.rerank)
    }

    @Test fun emptyOrPunctuationOnlyQueryIsSafe() {
        val parsed = QueryConditionParser.parse("  ， ")
        assertEquals("", parsed.positive)
        assertTrue(parsed.conditions.isEmpty())
        assertTrue(parsed.exclusions.isEmpty())
        assertFalse(parsed.rerank)
    }
}
