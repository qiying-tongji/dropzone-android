// 编排文本匹配、画面合并和事件关联，不持有 Activity 或界面控件。
package com.bitocean.dropzone

import java.time.LocalDate
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

internal data class SearchRequest(
    val text: String = "",
    val kind: String? = null,
    val tag: String = "",
    val dates: ClosedRange<LocalDate>? = null,
    val ignoreParsedDate: Boolean = false
) {
    fun query(today: LocalDate): Search.Query {
        val parsed = Search.parse(text, today)
        return parsed.copy(dates = dates ?: parsed.dates.takeUnless { ignoreParsedDate })
    }
    val landing get() = text.isBlank() && kind == null && tag.isBlank() && dates == null
}

internal data class VisualSearchState(
    val message: String? = null, val canEnable: Boolean = false, val enabled: Boolean = false
)

internal interface VisualSearchGateway {
    fun state(): VisualSearchState
    fun merge(hits: List<Search.Match>, snapshot: MemorySnapshot, query: Search.Query,
              request: SearchRequest): List<Search.Match>
    fun setEnabled(enabled: Boolean)
}

internal data class SearchResult(
    val hits: List<Search.Match>,
    val events: Map<Long, List<Memory>>,
    val visual: VisualSearchState,
    val warning: String? = null
)

internal interface SearchOperations {
    suspend fun search(request: SearchRequest): SearchResult
    fun setVisualEnabled(enabled: Boolean)
}

internal class SearchService(
    private val repository: MemoryRepository,
    private val visual: VisualSearchGateway,
    private val tokenizer: SearchTokenizer,
    private val today: () -> LocalDate = LocalDate::now
) : SearchOperations {
    override suspend fun search(request: SearchRequest): SearchResult {
        return searchStable(request, 0)
    }

    // 持续写入时最多重试两次，避免无限递归或返回不一致的关联。
    private suspend fun searchStable(request: SearchRequest, attempt: Int): SearchResult {
        currentCoroutineContext().ensureActive()
        val snapshot = repository.snapshot()
        val query = request.query(today())
        val textHits = if (request.landing) emptyList() else
            Search.find(snapshot.items, snapshot.attachments, query, request.kind, request.tag, tokenizer)
        var warning: String? = null
        val hits = try {
            if (request.landing) textHits else visual.merge(textHits, snapshot, query, request)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            warning = "画面匹配暂不可用，已显示文字检索结果"
            textHits
        }
        currentCoroutineContext().ensureActive()
        // 以最新快照校验内容和关系；变化时重算，不能只过滤已删除的编号。
        val latest = repository.snapshot()
        if (latest != snapshot) {
            check(attempt < 2) { "检索期间资料持续变化，请重试" }
            return searchStable(request, attempt + 1)
        }
        val context = currentCoroutineContext()
        val readable = latest.items.filter {
            context.ensureActive()
            repository.readable(it)
        }.associateBy { it.id }
        val visible = hits.filter { readable[it.item.id] == it.item && readable[it.source.id] == it.source }
            .distinctBy { it.item.id }
        val ids = visible.filter { it.item.kind != "event" }.mapTo(hashSetOf()) { it.item.id }
        val events = EventLinks(readable.values.toList(), latest.attachments).eventsFor(ids)
        return SearchResult(visible, events, visual.state(), warning)
    }

    override fun setVisualEnabled(enabled: Boolean) = visual.setEnabled(enabled)
}
