// 验证降级、授权变化与事件解释，避免仅凭界面验证搜索。
package com.bitocean.dropzone

import java.time.LocalDate
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

class SearchServiceTest {
    private val photo = memory(1, kind = "photo", ocr = "票根")
    private val event = memory(2, kind = "event", title = "旅行")
    private val repo = FakeMemories(MemorySnapshot(listOf(photo, event), mapOf(2L to listOf(1L))))
    private val visual = FakeVisual()
    private val service = SearchService(repo, visual, testTokenizer) { LocalDate.of(2026, 1, 5) }

    @Test fun scopedSnapshotCannotMatchThroughAnExcludedAttachment() = runTest {
        assertTrue(service.search(SearchRequest("票根", accepts = { it.id == 2L })).hits.isEmpty())
        val scoped = service.search(SearchRequest("票根", accepts = { it.id == 1L }))
        assertEquals(listOf(1L), scoped.hits.map { it.item.id })
        assertTrue(scoped.events[1L].isNullOrEmpty())
    }

    @Test fun releaseOrMissingModelKeepsTextOrder() = runTest {
        val result = service.search(SearchRequest("票根"))
        assertEquals(listOf(1L, 2L), result.hits.map { it.item.id })
        assertNull(result.warning)
        assertEquals(listOf(2L), result.events[1L]!!.map { it.id })
    }

    @Test fun modelFailureFallsBackWithWarning() = runTest {
        visual.failure = IllegalStateException("模型不可用")
        val result = service.search(SearchRequest("票根"))
        assertEquals(2, result.hits.size)
        assertNotNull(result.warning)
    }

    @Test fun cancellationIsNeverReportedAsEmptyOrFallback() = runTest {
        visual.failure = CancellationException("取消")
        try {
            service.search(SearchRequest("票根"))
            fail("应传播取消")
        } catch (_: CancellationException) { }
    }

    @Test fun inaccessibleSourceCannotLeakThroughEventEvidence() = runTest {
        repo.denied.add(1)
        val result = service.search(SearchRequest("票根"))
        assertTrue(result.hits.isEmpty())
        assertTrue(result.events.isEmpty())
    }

    @Test fun deletedSourceDuringSearchTriggersNewSnapshot() = runTest {
        repo.onSnapshot = {
            if (repo.reads == 2) repo.data = MemorySnapshot(listOf(event), emptyMap())
        }
        assertTrue(service.search(SearchRequest("票根")).hits.isEmpty())
        assertEquals(4, repo.reads)
    }

    @Test fun changedContentDoesNotPublishOldExplanation() = runTest {
        repo.onSnapshot = {
            if (repo.reads == 2) repo.data = MemorySnapshot(listOf(photo.copy(ocr = ""), event), repo.data.attachments)
        }
        assertTrue(service.search(SearchRequest("票根")).hits.isEmpty())
    }

    @Test fun continuousChangesStopWithRetryableFailure() = runTest {
        repo.onSnapshot = {
            repo.data = repo.data.copy(items = listOf(photo.copy(title = repo.reads.toString())))
        }
        try {
            service.search(SearchRequest("票根"))
            fail("应终止不稳定快照")
        } catch (_: IllegalStateException) { }
        assertEquals(6, repo.reads)
    }

    @Test fun landingStillReportsCapabilityWithoutReturningEveryMemory() = runTest {
        assertTrue(service.search(SearchRequest()).hits.isEmpty())
    }

    @Test fun visualOverlapDoesNotDuplicateTextMatchOrReplaceExplanation() = runTest {
        visual.extra = listOf(Search.Match(photo, "画面相似", 0))
        val result = service.search(SearchRequest("票根"))
        assertEquals(listOf(1L, 2L), result.hits.map { it.item.id })
        assertTrue(result.hits.first().evidence.contains("图片文字"))
    }

    @Test fun changingAttachmentsDoesNotPublishAnOldEventLink() = runTest {
        repo.onSnapshot = {
            if (repo.reads == 2) repo.data = repo.data.copy(attachments = emptyMap())
        }
        val result = service.search(SearchRequest("票根"))
        assertEquals(listOf(1L), result.hits.map { it.item.id })
        assertTrue(result.events.isEmpty())
    }
}
