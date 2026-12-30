// 验证工具字段诊断、可选空过滤条件和正文/OCR/视觉片段，全部使用合成资料。
package com.bitocean.dropzone.ai

import com.bitocean.dropzone.Memory
import com.bitocean.dropzone.MemoryRepository
import com.bitocean.dropzone.MemorySnapshot
import com.bitocean.dropzone.SearchOperations
import com.bitocean.dropzone.SearchRequest
import com.bitocean.dropzone.SearchResult
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class AgentProductRulesTest {
    private val context=AgentContext("我吃过的美食",emptyList(),emptyList(),emptyList())
    @Test fun optionalBlankFiltersDoNotTurnIntoInvalidDatesOrEmptySourceFilters() {
        assertEquals(AgentDecision.Search(AgentQuery("美食")),LocalToolCodec.decode("search_memories",
            mapOf("query" to " 美食 ","source" to " ","date" to ""),context))
    }
    @Test fun badParametersHaveFieldSpecificCodesWithoutIncludingTheirValues() {
        val cases=listOf(
            mapOf("query" to listOf("美食")) to "TOOL_QUERY_TYPE",
            mapOf("query" to "美食","date" to 2026) to "TOOL_DATE_TYPE",
            mapOf("query" to "美食","date" to "2026-02-30") to "TOOL_DATE_FORMAT",
            mapOf("query" to "美食","source" to "美食照片") to "TOOL_SOURCE_VALUE",
            mapOf("query" to "美食","private_value" to "PRIVATE") to "TOOL_EXTRA_FIELDS")
        for((args,code) in cases) {
            val error=assertThrows(ModelContractException::class.java) { LocalToolCodec.decode("search_memories",args,context) }
            assertEquals(code,error.code)
            assertFalse(error.message.orEmpty().contains("PRIVATE"))
        }
    }
    private fun item()=Memory(1,"photo","晚餐","今天吃了牛肉拉面","content://synthetic", "2026-05-12",
        "美食","菜单：牛肉拉面","ready",false,false,"食物","",photoKey="元数据".repeat(200))

    @Test fun scopeAndSourcePrecedeRankCutoffAndAgentKeepsTheNewOrder() = runBlocking {
        val rows = (1L..4L).map { item().copy(id=it, kind=if(it==2L) "text" else "photo") }
        val repo = object : MemoryRepository {
            override fun snapshot() = MemorySnapshot(rows, emptyMap())
            override fun readable(item: Memory) = true
        }
        val operations = object : SearchOperations {
            override suspend fun search(request: SearchRequest): SearchResult {
                assertEquals(listOf(3L,4L), rows.filter(requireNotNull(request.accepts)).map { it.id })
                val scores = mapOf(1L to 1.0, 2L to 0.99, 3L to 0.70, 4L to 0.75)
                return SearchResult(rows.map { com.bitocean.dropzone.Search.Match(it,"",0) }, emptyMap(),
                    com.bitocean.dropzone.VisualSearchState(), ai=AiSearchStatus("",scores=scores))
            }
            override fun setVisualEnabled(enabled: Boolean) = Unit
        }
        val hits = SearchAgentMemorySource(operations,repo).search(AgentQuery("晚餐","photo"),
            AgentScope(setOf("2","3","4"),"v"))
        assertEquals(listOf("4","3"), hits.map { it.ref.id })
    }
    @Test fun metadataDoesNotCrowdOutBodyOcrOrFreshVisualObservation() {
        val text=AgentEvidenceText.build(item(),"我吃过的美食",1200,"图片可见一碗牛肉拉面")
        assertTrue(text.contains("正文：今天吃了牛肉拉面"))
        assertTrue(text.contains("OCR：菜单"))
        assertTrue(text.contains("图片可见一碗牛肉拉面"))
        assertFalse(text.contains("元数据"))
        assertTrue(text.toByteArray().size<=1200)
    }
    @Test fun relevantLateParagraphSurvivesAUnicodeByteBudget() {
        val text=AgentEvidenceText.build(item().copy(title="",tags="",labels="",ocr="",
            body="无关记录。".repeat(200)+"美食：牛肉拉面特别好吃。"),"美食",240)
        assertTrue(text.contains("牛肉拉面"))
        assertTrue(text.toByteArray().size<=240)
        assertFalse(text.contains('\uFFFD'))
    }
    @Test fun individualEvidenceChecksUsePrimaryKeyAndStillRejectRevocationOrVersionChanges()=runBlocking {
        var granted=true
        var version="v1"
        var deleted=false
        var lookups=0
        val row=item()
        val repository=object:MemoryRepository {
            override fun snapshot():MemorySnapshot=error("单条复核不能全库扫描")
            override fun find(id:Long):Memory? { lookups++;return row.takeIf { !deleted && it.id==id } }
            override fun readable(item:Memory)=granted
            override fun revision(item:Memory)=version
        }
        val operations=object:SearchOperations {
            override suspend fun search(request:SearchRequest):SearchResult=error("本测试只读单条证据")
            override fun setVisualEnabled(enabled:Boolean)=Unit
        }
        val source=SearchAgentMemorySource(operations,repository)
        val ref=EvidenceRef("1","v1")
        val scope=AgentScope(setOf("1"),"scope")
        assertTrue(source.isCurrent(ref,scope))
        assertTrue(source.read(ref,scope)!!.text.contains("牛肉拉面"))
        granted=false;assertFalse(source.isCurrent(ref,scope))
        granted=true;version="v2";assertNull(source.read(ref,scope))
        version="v1";deleted=true;assertFalse(source.isCurrent(ref,scope))
        val before=lookups
        assertFalse(source.isCurrent(ref,AgentScope(emptySet(),"other")))
        assertEquals(before,lookups)
    }
}
