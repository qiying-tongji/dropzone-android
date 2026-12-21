// 在隔离 SQLite 测试库验证 C v11→AI v12、失效事务、租约、过滤和真实可替换检索边界。
package com.bitocean.dropzone

import android.content.ContentValues
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.bitocean.dropzone.ai.*
import kotlinx.coroutines.runBlocking
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class AiIndexPlatformTest {
    @Test fun onDemandDescriptionIsVersionBoundAndReusedByBackgroundJob() {
        val id=store.save("photo","合成图片",uri="content://synthetic/photo",date="2026-01-01")
        val item=store.get(id)!!
        index.prepare(listOf(item),true)
        val image=index.claim("image")!!
        assertTrue(index.publish(image,item,listOf("pixels" to unit()),"pixels"))
        val generation=index.generation(id)!!
        assertFalse(index.cacheDescription(item,generation,"changed-pixels","错误描述"))
        assertTrue(index.cacheDescription(item,generation,"pixels","合成面条图片"))
        assertEquals("合成面条图片",index.description(id))
        val describe=index.claim("describe")!!
        assertTrue(index.reuseDescription(describe,item,"pixels"))
        assertSame(index.vectors(),index.vectors())
        store.update(id,ContentValues().apply { put("hidden",1) })
        assertEquals("",index.description(id))
        assertFalse(index.cacheDescription(item,generation,"pixels","不能复活"))
    }
    private lateinit var context:TestDataContext
    private lateinit var store:Store
    private lateinit var index:SqliteAiIndexRepository
    private var now=1000L
    private fun unit(axis:Int=0)=FloatArray(768){if(it==axis)1f else 0f}
    @Before fun setup(){context=TestDataContext(ApplicationProvider.getApplicationContext());store=Store(context);index=SqliteAiIndexRepository(store){now}}
    @After fun clean(){store.close();context.clean()}

    @Test fun actualC11BaselineUpgradesWithoutChangingIdsRelationsOrTrash() {
        store.close();context.deleteDatabase("memories.db")
        val old=context.openOrCreateDatabase("memories.db",0,null)
        store.createV9(old)
        old.execSQL("INSERT INTO memory(id,kind,title,body,uri,date,tags) VALUES(7,'text','旧资料','原正文','','2026-01-01','旅行')")
        store.onUpgrade(old,9,11)
        old.execSQL("UPDATE memory SET deleted_at=100 WHERE id=7")
        old.version=11;old.close()
        store=Store(context)
        assertEquals(13,store.readableDatabase.version)
        assertNull(store.get(7))
        assertEquals("原正文",store.record(7)!!.body)
        assertEquals("ok",store.readableDatabase.rawQuery("PRAGMA integrity_check",null).use{it.moveToFirst();it.getString(0)})
        assertTrue(store.readableDatabase.rawQuery("SELECT name FROM sqlite_master WHERE name='ai_job'",null).use{it.moveToFirst()})
    }
    @Test fun editTrashRestoreAndPermanentDeleteCannotPublishOldLease() {
        val id=store.save("text","日本旅行")
        val before=store.get(id)!!
        index.prepare(listOf(before),false)
        val job=index.claim()!!
        store.update(id,ContentValues().apply{put("deleted_at",100)})
        assertFalse(index.publish(job,before,listOf("fixture" to unit())))
        store.update(id,ContentValues().apply{putNull("deleted_at")})
        index.prepare(listOf(store.get(id)!!),false)
        val restored=index.claim()!!
        assertNotEquals(job.generation,restored.generation)
        assertFalse(index.publish(job,before,listOf("fixture" to unit())))
        assertTrue(index.publish(restored,store.get(id)!!,listOf("fixture" to unit())))
        assertEquals(1,index.vectors().size)
        store.remove(id)
        assertTrue(index.vectors().isEmpty())
    }
    @Test fun expiredLeaseCannotReplaceNewWorkerAndRepeatedPrepareIsIdempotent() {
        val item=store.get(store.save("text","合成资料"))!!
        repeat(3){index.prepare(listOf(item),false)}
        val first=index.claim()!!
        assertNull(index.claim())
        now+=181000
        val next=index.claim()!!
        assertFalse(index.renew(first))
        assertTrue(index.renew(next))
        assertFalse(index.publish(first,item,listOf("old" to unit(1))))
        assertTrue(index.publish(next,item,listOf("new" to unit())))
        assertEquals(1,index.vectors().size)
    }
    @Test fun restoredIdenticalBodyDoesNotRestoreOldAgentReference() {
        val item=store.get(store.save("text","同样内容"))!!
        val repository=SqliteMemoryRepository(store,PhotoLibrary(context,store))
        val revision=repository.revision(item)
        store.update(item.id,ContentValues().apply{put("deleted_at",now)})
        store.update(item.id,ContentValues().apply{putNull("deleted_at")})
        assertEquals(item,store.get(item.id))
        assertNotEquals(revision,repository.revision(store.get(item.id)!!))
    }
    @Test fun crashOnLastAttemptWaitsForLeaseThenBecomesTerminalFailure() {
        val item=store.get(store.save("text","重试夹具"))!!
        index.prepare(listOf(item),false)
        repeat(2){index.fail(index.claim()!!,"SyntheticFailure");now+=31_000}
        assertNotNull(index.claim())
        assertTrue(index.pending())
        now+=181_000
        assertNull(index.claim())
        assertFalse(index.pending())
        assertEquals(1,index.coverage().failed)
    }
    @Test fun metadataEditCanReuseVerifiedPixelsButTrashCannot() {
        val id=store.save("photo","原照片",uri="content://synthetic/photo")
        val first=store.get(id)!!
        index.prepare(listOf(first),false)
        assertTrue(index.publish(index.claim()!!,first,listOf("same-pixels" to unit()),"same-pixels"))
        store.update(id,ContentValues().apply{put("title","新标题")})
        assertTrue(index.vectors().isEmpty())
        val edited=store.get(id)!!
        index.prepare(listOf(edited),false)
        assertTrue(index.reuseImage(index.claim()!!,edited,"same-pixels"))
        assertEquals(1,index.vectors().size)
        store.update(id,ContentValues().apply{put("deleted_at",now)})
        store.update(id,ContentValues().apply{putNull("deleted_at")})
        index.prepare(listOf(store.get(id)!!),false)
        assertFalse(index.reuseImage(index.claim()!!,store.get(id)!!,"same-pixels"))
    }
    @Test fun clearingDerivedDataInvalidatesReferencesAndPreservesUserBody() {
        val item=store.get(store.save("text","原始资料","用户原文"))!!
        val repository=SqliteMemoryRepository(store,PhotoLibrary(context,store))
        val previous=repository.revision(item)
        index.clear()
        assertEquals("用户原文",store.get(item.id)!!.body)
        assertTrue(index.vectors().isEmpty())
        assertNotEquals(previous,repository.revision(store.get(item.id)!!))
    }
    @Test fun hiddenOrRevokedScopeRemovesVectorsAndReadCannotResurrectThem() {
        val item=store.get(store.save("text","私人资料"))!!
        index.prepare(listOf(item),false)
        assertTrue(index.publish(index.claim()!!,item,listOf("fixture" to unit())))
        index.prepare(emptyList(),false)
        assertTrue(index.vectors().isEmpty())
        index.prepare(listOf(item),false)
        val job=index.claim()!!
        store.update(item.id,ContentValues().apply{put("hidden",1)})
        assertFalse(index.publish(job,item,listOf("fixture" to unit())))
    }
    @Test fun hybridSearchAppliesDateTypeAndPermissionBeforeReturningSemanticCandidates()=runBlocking {
        val allowed=store.get(store.save("text","旅行","东京攻略",date="2026-01-02"))!!
        val wrong=store.get(store.save("link","旅行","京都攻略",uri="https://example.test",date="2025-01-02"))!!
        index.prepare(listOf(allowed,wrong),false)
        repeat(2){val job=index.claim()!!;index.publish(job,store.get(job.memoryId)!!,listOf("fixture" to unit()))}
        val gateway=AiSearchGateway({true},{"ok"},index,{unit()},{it.id!=wrong.id},{""},{})
        val request=SearchRequest("日本",kind="text",dates=java.time.LocalDate.parse("2026-01-01")..java.time.LocalDate.parse("2026-01-31"))
        val result=gateway.merge(emptyList(),MemorySnapshot(listOf(allowed,wrong),emptyMap()),request.query(java.time.LocalDate.now()),request)
        assertEquals(listOf(allowed.id),result.hits.map{it.item.id})
        assertEquals("东京攻略",store.get(allowed.id)!!.body)
    }
    @Test fun realEmbeddingRuntimeAndPersistentRetrievalWhenModelIsProvisioned()=runBlocking {
        val artifacts=ModelArtifacts(File(context.filesDir,"local_models"))
        Assume.assumeTrue("真实模型由本地开发脚本显式部署；不在 CI 下载",artifacts.present(ModelKind.Embedding))
        val runtime=ModelRuntimeManager(artifacts,File(context.cacheDir,"ai-runtime-test").apply{mkdirs()})
        try {
            val embedding=LiteRtEmbeddingGateway(runtime)
            val item=store.get(store.save("text","日本旅行","东京和京都五日旅游攻略"))!!
            index.prepare(listOf(item),false)
            val job=index.claim()!!
            val document="title: 日本旅行 | text: 东京和京都五日旅游攻略"
            index.publish(job,item,listOf("fixture" to embedding.text(document)))
            val gateway=AiSearchGateway({true},{"ok"},index,embedding::query,{true},{""},{})
            val request=SearchRequest("日本五日旅行")
            val result=gateway.merge(emptyList(),MemorySnapshot(listOf(item),emptyMap()),request.query(java.time.LocalDate.now()),request)
            assertEquals(item.id,result.hits.single().item.id)
        } finally { runtime.unload() }
    }
}
