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
    val ignoreParsedDate: Boolean = false,
    // Agent 先限定本轮来源，再做关键词匹配及向量 Top-K；普通页面不传。
    val accepts: ((Memory) -> Boolean)? = null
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
    val warning: String? = null,
    val ai: com.bitocean.dropzone.ai.AiSearchStatus? = null
)

internal interface SearchOperations {
    suspend fun search(request: SearchRequest): SearchResult
    suspend fun searchWithProgress(request: SearchRequest, local: suspend (SearchResult) -> Unit): SearchResult = search(request)
    fun setVisualEnabled(enabled: Boolean)
}

internal class SearchService(
    private val repository: MemoryRepository,
    private val visual: VisualSearchGateway,
    private val tokenizer: SearchTokenizer,
    private val ai: com.bitocean.dropzone.ai.AiSearchGateway? = null,
    private val today: () -> LocalDate = LocalDate::now
) : SearchOperations {
    override suspend fun search(request: SearchRequest): SearchResult {
        return searchStable(request, 0, null)
    }
    override suspend fun searchWithProgress(request: SearchRequest, local: suspend (SearchResult) -> Unit) = searchStable(request,0,local)

    // 持续写入时最多重试两次，避免无限递归或返回不一致的关联。
    private suspend fun searchStable(request: SearchRequest, attempt: Int, local: (suspend (SearchResult) -> Unit)?): SearchResult {
        currentCoroutineContext().ensureActive()
        val original = repository.snapshot()
        val snapshot = request.accepts?.let { accepts ->
            val items = original.items.filter(accepts)
            val ids = items.mapTo(hashSetOf()) { it.id }
            MemorySnapshot(items, original.attachments.filterKeys { it in ids }
                .mapValues { (_, children) -> children.filter { it in ids } })
        } ?: original
        val query = request.query(today())
        val textHits = if (request.landing) emptyList() else
            Search.find(snapshot.items, snapshot.attachments, query, request.kind, request.tag, tokenizer)
        var warning: String? = null
        var hits = try {
            if (request.landing) textHits else visual.merge(textHits, snapshot, query, request)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            warning = "画面匹配暂不可用，已显示文字检索结果"
            textHits
        }
        // 先交付已复核的文字结果，模型加载期间页面仍可读；AI 失败不清空本地结果。
        val readableLocal = snapshot.items.filter { !it.hidden && repository.readable(it) }.associateBy { it.id }
        if (local != null && repository.snapshot() != original) {
            check(attempt < 2) { "检索期间资料持续变化，请重试" }
            return searchStable(request,attempt+1,local)
        }
        val localHits=hits.filter{readableLocal[it.item.id]==it.item && readableLocal[it.source.id]==it.source}
        local?.invoke(SearchResult(localHits,EventLinks(readableLocal.values.toList(),snapshot.attachments)
            .eventsFor(localHits.mapTo(hashSetOf()){it.item.id}),visual.state(),warning))
        var aiState: com.bitocean.dropzone.ai.AiSearchStatus? = null
        if(!request.landing && ai!=null) {
            try { ai.merge(localHits,snapshot,query,request).let { hits=it.hits; aiState=it.status } }
            catch(cancelled: CancellationException) { throw cancelled }
            catch(error:Exception) {
                hits=localHits
                warning=if ((error as? com.bitocean.dropzone.ai.AiStageException)?.failure?.code ==
                    com.bitocean.dropzone.ai.DeviceAiPolicy.TEMPORARY)
                    "当前可用内存不足，已保留文字搜索结果。释放内存后可重试语义搜索。"
                else "本地 AI 暂不可用，保留文字结果；可在模型设置中检查"
            }
        }
        currentCoroutineContext().ensureActive()
        // 以最新快照校验内容和关系；变化时重算，不能只过滤已删除的编号。
        val latest = repository.snapshot()
        if (latest != original) {
            check(attempt < 2) { "检索期间资料持续变化，请重试" }
            return searchStable(request, attempt + 1, local)
        }
        val context = currentCoroutineContext()
        val readable = snapshot.items.filter {
            context.ensureActive()
            !it.hidden && repository.readable(it)
        }.associateBy { it.id }
        val visible = hits.filter { readable[it.item.id] == it.item && readable[it.source.id] == it.source }
            .distinctBy { it.item.id }
        val ids = visible.filter { it.item.kind != "event" }.mapTo(hashSetOf()) { it.item.id }
        val events = EventLinks(readable.values.toList(), snapshot.attachments).eventsFor(ids)
        return SearchResult(visible, events, visual.state(), warning, aiState)
    }

    override fun setVisualEnabled(enabled: Boolean) = visual.setEnabled(enabled)
}
