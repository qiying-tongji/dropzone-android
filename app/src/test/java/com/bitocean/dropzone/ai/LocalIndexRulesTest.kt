// 用合成内容验证分块边界、模型导入回滚、工具白名单及长文去重排名。
package com.bitocean.dropzone.ai

import java.io.File
import java.security.MessageDigest
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.Assert.*

class LocalIndexRulesTest {
    @Test fun unicodeChunksPreserveContentAndRespectPrefixBudget() {
        val text="日本旅行😀京都交通".repeat(150)
        val chunks=SearchDocumentBuilder.chunks(text)
        assertTrue(chunks.size>1)
        assertTrue(chunks.all{it.toByteArray().size<=448 && !it.contains('\uFFFD')})
        assertTrue(chunks.last().endsWith("京都交通"))
        assertTrue(chunks.all{it.startsWith("title: none | text: ")})
    }
    @Test fun longDocumentsCannotFloodFusionWithChunks() {
        assertEquals(listOf(2L,1L,3L),VectorMath.fuse(listOf(listOf(1,1,1,2).map{it.toLong()},listOf(2L,3L))))
    }
    @Test fun invalidVectorsAreRejectedAndValidVectorsNormalized() {
        assertThrows(IllegalArgumentException::class.java){VectorMath.valid(FloatArray(768))}
        assertThrows(IllegalArgumentException::class.java){VectorMath.valid(FloatArray(768){Float.NaN})}
        val unit=VectorMath.valid(FloatArray(768){if(it==0)2f else 0f})
        assertEquals(1.0,VectorMath.cosine(unit,unit),0.00001)
    }
    @Test fun failedImportPreservesPreviouslyVerifiedArtifact()=runBlocking {
        val dir=kotlin.io.path.createTempDirectory("dropzone-model-import").toFile()
        val good="synthetic model".toByteArray()
        val hash=MessageDigest.getInstance("SHA-256").digest(good).joinToString(""){"%02x".format(it.toInt() and 255)}
        val artifact=ModelArtifact(ModelKind.Embedding,"fixture.litertlm",good.size.toLong(),hash,"fixture")
        try {
            val manager=ModelArtifacts(dir){artifact}
            manager.install(ModelKind.Embedding,good.inputStream())
            try { manager.install(ModelKind.Embedding,"bad".byteInputStream());fail("应拒绝损坏文件") }
            catch(_:IllegalArgumentException){}
            assertArrayEquals(good,manager.verify(ModelKind.Embedding).readBytes())
            assertFalse(File(dir,"fixture.litertlm.part").exists())
            File(dir,"fixture.litertlm").writeText("broken")
            try { manager.verify(ModelKind.Embedding);fail("应拒绝尺寸变化") } catch(_:IllegalArgumentException){}
        } finally { dir.listFiles()?.forEach(File::delete);dir.delete() }
    }
    @Test fun toolCodecCannotReadUnknownSourceOrExecuteUnknownTool() {
        val evidence=AgentEvidence(EvidenceRef("known","r1"),"合成资料","fixture")
        val context=AgentContext("旅行",emptyList(),emptyList(),listOf(evidence))
        assertEquals(AgentDecision.Read(listOf(evidence.ref)),LocalToolCodec.decode("read_memories",mapOf("ids" to listOf("known")),context))
        assertThrows(ModelContractException::class.java){LocalToolCodec.decode("read_memories",mapOf("ids" to listOf("unknown")),context)}
        assertThrows(ModelContractException::class.java){LocalToolCodec.decode("upload_all",emptyMap(),context)}
        assertThrows(IllegalArgumentException::class.java){LocalToolCodec.decode("finish",mapOf("upload" to true),context)}
    }
}
