// 把现有检索与一致快照适配给 Agent；每次读/引用都重新核对范围、权限和内容版本。
package com.bitocean.dropzone.ai

import com.bitocean.dropzone.*
import java.time.LocalDate

internal class SearchAgentMemorySource(private val search:SearchOperations,private val repository:MemoryRepository,
    private val photoReview:(suspend (Memory,String,()->Unit)->String)? = null,
    private val photoDescription:(suspend (Memory)->String)? = null):AgentMemorySource {
    override suspend fun search(query:AgentQuery,scope:AgentScope):List<AgentEvidence> {
        val day=query.date?.let(LocalDate::parse)
        fun accepts(item: Memory) = !item.hidden && item.id.toString() in scope.ids &&
            (query.source == null || query.source in sourceKeys(item))
        val result=search.search(SearchRequest(query.text,dates=day?.let{it..it},ignoreParsedDate=day!=null,
            accepts = ::accepts))
        // 即使替换检索实现没有执行过滤，也不能让范围外的高分项决定分差。
        val allowed = result.hits.filter { accepts(it.item) && accepts(it.source) }.associateBy { it.item.id }
        val selected=CandidatePolicy.select(allowed.values.map {
            val score=result.ai?.scores?.get(it.item.id) ?: 1.0
            ScoredCandidate(it.item.id,score,result.ai?.duplicateKeys?.get(it.item.id).orEmpty(),
                result.ai?.ranks?.get(it.item.id) ?: score)
        })
        // 保留重排顺序，否则提示词截断时会优先留下旧排名。
        return selected.map { allowed.getValue(it).item }.filter { eligible(it,scope) }.map { item ->
            val description=if(item.kind=="photo")photoDescription?.invoke(item).orEmpty() else ""
            evidence(item,600,query.text,description)
        }
    }
    override suspend fun read(ref:EvidenceRef,scope:AgentScope):AgentEvidence? = current(ref,scope)?.let { evidence(it,1600) }
    override suspend fun readForTask(ref:EvidenceRef,scope:AgentScope,question:String):AgentEvidence? {
        val item = current(ref,scope) ?: return null
        val base = evidence(item,1600,question)
        if(item.kind != "photo" || photoReview == null) return base
        val observation = photoReview.invoke(item,question) { check(current(ref,scope) == item) { "资料已变化" } }
        if(current(ref,scope) != item) return null
        return base.copy(text=AgentEvidenceText.build(item,question,2000,observation))
    }
    override suspend fun isCurrent(ref:EvidenceRef,scope:AgentScope)=current(ref,scope)!=null
    private fun current(ref:EvidenceRef,scope:AgentScope):Memory? {
        if(ref.id !in scope.ids)return null
        val item=ref.id.toLongOrNull()?.let(repository::find) ?: return null
        return item.takeIf { eligible(it,scope) && runCatching{repository.revision(it)}.getOrNull()==ref.revision }
    }
    private fun eligible(item:Memory,scope:AgentScope)=!item.hidden && "${item.id}" in scope.ids && repository.readable(item)
    private fun sourceKeys(item: Memory): Set<String> {
        val descriptor = SearchDocumentBuilder.source(item).kind
        val top = descriptor.substringBefore('.')
        return setOf(item.kind, descriptor, top)
    }
    private fun evidence(item:Memory,bytes:Int,question:String="",observation:String=""):AgentEvidence {
        val source = SearchDocumentBuilder.source(item)
        return AgentEvidence(
            EvidenceRef("${item.id}",repository.revision(item)),
            AgentEvidenceText.build(item,question,bytes,observation),
            source.display,
            item.date,
            source.kind,
            source.ref,
            source.display
        )
    }
}
