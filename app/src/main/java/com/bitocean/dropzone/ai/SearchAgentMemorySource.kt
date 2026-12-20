// 把现有检索与一致快照适配给 Agent；每次读/引用都重新核对范围、权限和内容版本。
package com.bitocean.dropzone.ai

import com.bitocean.dropzone.*
import java.time.LocalDate

internal class SearchAgentMemorySource(private val search:SearchOperations,private val repository:MemoryRepository,
    private val photoReview:(suspend (Memory,String,()->Unit)->String)? = null):AgentMemorySource {
    override suspend fun search(query:AgentQuery,scope:AgentScope):List<AgentEvidence> {
        val day=query.date?.let(LocalDate::parse)
        val result=search.search(SearchRequest(query.text,dates=day?.let{it..it},ignoreParsedDate=day!=null))
        return result.hits.map { it.item }.filter {
            eligible(it,scope) && (query.source == null || query.source in sourceKeys(it))
        }.take(30).map { evidence(it,200) }
    }
    override suspend fun read(ref:EvidenceRef,scope:AgentScope):AgentEvidence? = current(ref,scope)?.let { evidence(it,1600) }
    override suspend fun readForTask(ref:EvidenceRef,scope:AgentScope,question:String):AgentEvidence? {
        val item = current(ref,scope) ?: return null
        val base = evidence(item,1600)
        if(item.kind != "photo" || photoReview == null) return base
        val observation = photoReview.invoke(item,question) { check(current(ref,scope) == item) { "资料已变化" } }
        if(current(ref,scope) != item) return null
        return base.copy(text=SearchDocumentBuilder.bound(base.text + "\nAI 视觉观察（需核对原图）：" + observation,2000))
    }
    override suspend fun isCurrent(ref:EvidenceRef,scope:AgentScope)=current(ref,scope)!=null
    private fun current(ref:EvidenceRef,scope:AgentScope):Memory?=repository.snapshot().items.firstOrNull {
        "${it.id}"==ref.id && eligible(it,scope) && runCatching{repository.revision(it)}.getOrNull()==ref.revision
    }
    private fun eligible(item:Memory,scope:AgentScope)=!item.hidden && "${item.id}" in scope.ids && repository.readable(item)
    private fun sourceKeys(item: Memory): Set<String> {
        val descriptor = SearchDocumentBuilder.source(item).kind
        val top = descriptor.substringBefore('.')
        return setOf(item.kind, descriptor, top)
    }
    private fun evidence(item:Memory,bytes:Int):AgentEvidence {
        val source = SearchDocumentBuilder.source(item)
        return AgentEvidence(
            EvidenceRef("${item.id}",repository.revision(item)),
            SearchDocumentBuilder.bound(SearchDocumentBuilder.text(item),bytes),
            source.display,
            item.date,
            source.kind,
            source.ref,
            source.display
        )
    }
}
