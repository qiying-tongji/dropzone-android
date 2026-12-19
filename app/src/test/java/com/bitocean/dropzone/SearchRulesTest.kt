// 固定日期与合成内容，锁定重构前的权重、筛选和关联规则。
package com.bitocean.dropzone

import java.time.LocalDate
import org.junit.Assert.*
import org.junit.Test

class SearchRulesTest {
    private val today = LocalDate.of(2026, 1, 5)
    private fun find(items: List<Memory>, text: String, kind: String? = null,
                     tag: String = "", attachments: Map<Long, List<Long>> = emptyMap()) =
        Search.find(items, attachments, Search.parse(text, today), kind, tag, testTokenizer)

    @Test fun relativeDatesCrossYearAndWeek() {
        assertEquals(LocalDate.of(2025, 12, 29)..LocalDate.of(2026, 1, 4), Search.parse("上周的票根", today).dates)
        assertEquals(listOf("票根"), Search.parse("上周的票根", today).terms)
        assertEquals(LocalDate.of(2025, 12, 1)..LocalDate.of(2025, 12, 31), Search.parse("上个月", today).dates)
        assertEquals(today..today, Search.parse("本周", today).dates)
        assertEquals(today.minusDays(1)..today.minusDays(1), Search.parse("昨天", today).dates)
    }

    @Test fun fieldWeightsAndTieOrderStayStable() {
        val results = find(listOf(memory(1, title = "咖啡"), memory(2, body = "咖啡"),
            memory(3, title = "咖啡")), "咖啡")
        assertEquals(listOf(3L, 1L, 2L), results.map { it.item.id })
        assertEquals(listOf(10, 10, 7), results.map { it.score })
        assertTrue(results.first().evidence.startsWith("标题："))
    }

    @Test fun duplicateLocalizedLabelsAreNotDoubleCounted() {
        val hit = find(listOf(memory(1, labels = "cat", labelsEn = "cat")), "cat").single()
        assertEquals(7, hit.score)
        assertEquals(1, Regex("图像标签：").findAll(hit.evidence).count())
    }

    @Test fun typeTagAndDateFiltersCombine() {
        val items = listOf(memory(1, kind = "photo", title = "票根", tags = "旅行"),
            memory(2, title = "票根", tags = "旅行"), memory(3, kind = "photo", title = "票根", tags = "工作"))
        assertEquals(listOf(1L), find(items, "今天票根", "photo", "旅行").map { it.item.id })
        assertTrue(find(items, "昨天票根", "photo", "旅行").isEmpty())
    }

    @Test fun attachmentMatchesExplainTheirActualSource() {
        val photo = memory(1, kind = "photo", ocr = "演出票根")
        val event = memory(2, kind = "event", title = "出游")
        val hit = find(listOf(photo, event), "票根", "event", attachments = mapOf(2L to listOf(1L))).single()
        assertEquals(2L, hit.item.id)
        assertEquals(1L, hit.source.id)
        assertEquals(7, hit.score)
        assertTrue(hit.evidence.startsWith("附件"))
    }

    @Test fun eventDateRangesOverlap() {
        val event = memory(1, kind = "event", date = "2026-01-01", end = "2026-01-08")
        assertEquals(1, find(listOf(event), "今天", "event").size)
    }

    @Test fun eventJournalIsNotDuplicated() {
        val photo = memory(1, kind = "photo")
        val journal = memory(2, kind = "journal", journalTarget = 1)
        val event = memory(3, kind = "event")
        val links = EventLinks(listOf(photo, journal, event), mapOf(3L to listOf(1L, 2L)))
        assertEquals(listOf(1L, 2L), links.contents(3).map { it.id })
        assertEquals(listOf(3L), links.eventsFor(setOf(2L))[2L]!!.map { it.id })
    }

    @Test fun explicitDatesOverrideAndClearedDatesStayCleared() {
        val custom = today.minusYears(1)..today.minusYears(1)
        assertEquals(custom, SearchRequest("昨天", dates = custom).query(today).dates)
        assertNull(SearchRequest("昨天", ignoreParsedDate = true).query(today).dates)
    }

    @Test fun fullWidthAndCaseNormalizationRemainEquivalent() {
        assertEquals("abc", SearchTextRules.normalize("ＡＢＣ"))
        assertEquals(listOf(1L), find(listOf(memory(1, title = "ＡＢＣ")), "abc").map { it.item.id })
    }
}
