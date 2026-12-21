// 用新向量模型合并本地关键词/描述/图像/文本候选；类型、时间、授权始终是硬约束。
package com.bitocean.dropzone.ai

import com.bitocean.dropzone.*
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

internal data class AiSearchStatus(val message: String, val coverage: AiCoverage?=null,
    val scores: Map<Long,Double> = emptyMap(), val duplicateKeys:Map<Long,String> = emptyMap())
internal data class AiMerged(val hits: List<Search.Match>,val status: AiSearchStatus)

internal class AiSearchGateway(
    private val enabled:()->Boolean,
    private val statusMessage:()->String,
    private val index:SqliteAiIndexRepository,
    private val queryEmbedding:suspend (String)->FloatArray,
    private val readable:(Memory)->Boolean,
    private val imageFingerprint:(Memory)->String,
    private val schedule:(Boolean)->Unit
) {
    constructor(feature:AiFeature):this(
        {feature.enabled},
        {
            when {
                !feature.runtime.present(ModelKind.Embedding) -> "本地 AI 搜索正在准备中：请在设置中开启“本地 AI”"
                !feature.enabled -> "本地 AI 搜索未开启：请先在设置中打开“本地 AI”"
                else -> "本地 AI 搜索未开启"
            }
        },
        feature.index,
        feature.embedding::query,feature.memories::readable,
        {feature.images.fingerprint(feature.images.read(it))},feature::schedule) {
        feature.onCacheReset { synchronized(queryCache) { queryCache.clear() } }
    }
    private val queryCache=java.util.LinkedHashMap<String,FloatArray>()
    private suspend fun queryVector(text:String):FloatArray {
        val key=ContentFingerprint.strings(listOf(text))
        synchronized(queryCache) { queryCache[key]?.let { return it } }
        val vector=queryEmbedding(text)
        synchronized(queryCache) { if(queryCache.size>=16)queryCache.remove(queryCache.keys.first());queryCache[key]=vector }
        return vector
    }
    suspend fun merge(hits:List<Search.Match>,snapshot:MemorySnapshot,query:Search.Query,request:SearchRequest):AiMerged {
        if(!enabled())return AiMerged(hits,AiSearchStatus(statusMessage()))
        schedule(false)
        val coverage=index.coverage()
        if(query.terms.isEmpty())return AiMerged(hits,AiSearchStatus("仅按条件筛选",coverage))
        val allowed=Search.find(snapshot.items.filter{!it.hidden},snapshot.attachments,query.copy(terms=emptyList()),
            request.kind,request.tag,AndroidSearchTokenizer()).associateBy{it.item.id}
        val queryVector=queryVector(query.terms.joinToString(" "))
        val vectors=index.vectors().filter { vector ->
            allowed[vector.id]?.item?.let { SearchDocumentBuilder.revision(it)==vector.revision } == true
        }
        val imageRanks=rank(vectors.filter{it.modality=="image"},queryVector)
        val textRanks=rank(vectors.filter{it.modality=="text"},queryVector)
        val storedDescriptions=index.descriptions()
        val descriptions=allowed.values.mapNotNull { match ->
            val description=storedDescriptions[match.item.id].orEmpty()
            if(description.isNotBlank() && query.terms.any { description.contains(it,ignoreCase=true) })
                Search.Match(match.item,"AI观察（未经核实）：${description.take(160)}",0) else null
        }
        val originals=hits.associateBy{it.item.id}
        val descriptionHits=descriptions.associateBy{it.item.id}
        val fused=VectorMath.fuse(listOf(hits.map{it.item.id},descriptions.map{it.item.id},imageRanks.keys.toList(),textRanks.keys.toList()))
        val vectorById=vectors.groupBy{it.id}
        val confidence=fused.associateWith { id -> if(id in originals || id in descriptionHits) 1.0 else maxOf(imageRanks[id] ?: 0.0,textRanks[id] ?: 0.0) }
        val selected=CandidatePolicy.select(fused.map { id -> ScoredCandidate(id,confidence.getValue(id),vectorById[id]?.firstOrNull()?.imageFingerprint.orEmpty()) })
        val result=mutableListOf<Search.Match>()
        for(id in (hits.map { it.item.id } + selected).distinct()) {
            currentCoroutineContext().ensureActive()
            // 原本的关键词命中不因 AI 模型失败而消失；AI 候选还需当前像素和授权复核。
            val original=originals[id]
            if(original!=null){result+=original;continue}
            val item=allowed[id]?.item ?: continue
            if(!readable(item))continue
            if(item.kind=="photo") {
                val known=vectorById[id]?.firstOrNull()?.imageFingerprint.orEmpty()
                if(known.isBlank() || runCatching { imageFingerprint(item) }.getOrNull()!=known) {
                    schedule(true);continue
                }
            }
            result+=descriptionHits[id] ?: Search.Match(item,"本地语义匹配 · ${if(id in imageRanks.keys)"图像" else "文字"}",0)
        }
        if(!enabled())return AiMerged(hits,AiSearchStatus(statusMessage()))
        return AiMerged(result,AiSearchStatus("本地 AI：文字 ${coverage.text}/${coverage.sources}，图片 ${coverage.images}，描述 ${coverage.descriptions}，失败阶段 ${coverage.failed}",coverage,confidence,
            vectorById.mapValues { it.value.firstOrNull()?.imageFingerprint.orEmpty() }))
    }
    private fun rank(vectors:List<IndexedVector>,query:FloatArray):Map<Long,Double> = vectors.map {
        it.id to VectorMath.cosine(query,it.vector)
    }.filter { it.second>=AiSearchConfig.SemanticThreshold }.groupBy { it.first }
        .map { (id,chunks)->id to chunks.maxOf { it.second } }
        .sortedByDescending { it.second }.take(AiSearchConfig.SemanticTopK).toMap()
}
