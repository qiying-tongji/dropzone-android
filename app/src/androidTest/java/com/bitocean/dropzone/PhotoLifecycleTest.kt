package com.bitocean.dropzone

import android.content.ContentValues
import android.content.ContextWrapper
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.Uri
import android.provider.MediaStore
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assume.assumeTrue
import org.junit.Test

class PhotoLifecycleTest {
    private val base = InstrumentationRegistry.getInstrumentation().targetContext
    private fun isolated(block:(TestDataContext,Store)->Unit) {
        val context=TestDataContext(base)
        try { Store(context).use { block(context,it) } } finally { context.clean() }
    }

    @Test fun temporaryShareSurvivesSourceRemoval() = isolated { context, store ->
        val resolver = context.contentResolver
        val source = requireNotNull(resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
            ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, "dropzone-test-"+java.util.UUID.randomUUID()+".png")
                put(MediaStore.MediaColumns.MIME_TYPE, "image/png")
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }))
        val photos = PhotoLibrary(context, store)
        var removed = false
        var local = ""
        try {
            val sample = Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888)
            for (x in 0..15) sample.setPixel(x, 0, kotlin.random.Random.nextInt() or 0xff000000.toInt())
            requireNotNull(resolver.openOutputStream(source)).use {
                check(sample.compress(Bitmap.CompressFormat.PNG, 100, it))
            }
            val id = requireNotNull(photos.addManual(source, true))
            val item = requireNotNull(store.get(id))
            local = item.manualUri
            check(local.startsWith("content://"+context.packageName+".sharedimages/"))
            check(photos.addManual(source, true) == id)
            check(resolver.delete(source, null, null) == 1)
            removed = true
            photos.releaseUnused(local)
            val fresh = PhotoLibrary(context, store)
            check(fresh.accessible(item))
            requireNotNull(resolver.openInputStream(Uri.parse(local))).use {
                check(sample.sameAs(android.graphics.BitmapFactory.decodeStream(it)))
            }
            store.remove(id)
            fresh.releaseUnused(local)
            check(!fresh.readable(Uri.parse(local)))
        } finally {
            if(!removed) resolver.delete(source, null, null)
            if(local.isNotBlank()) SharedImages(context).release(Uri.parse(local))
        }
    }

    @Test fun noGrantNoScan() = isolated { context,store ->
        val denied=object:ContextWrapper(context) {
            override fun checkSelfPermission(permission:String)=PackageManager.PERMISSION_DENIED
        }
        val photos=PhotoLibrary(denied,store)
        context.getSharedPreferences("settings",0).edit().putBoolean("album",true).commit()
        check(!photos.albumActive() && photos.scan(true,{},{error("unexpected scan")})==0)
        check(photos.disableIfRevoked() && !photos.disableIfRevoked())
    }

    // 仅在专用测试包中使用用户通过系统选择器提供的一张样本。
    @Test fun partial() = isolated { context,store ->
        assumeTrue(base.packageName.endsWith(".lab"))
        val photos=PhotoLibrary(context,store)
        check(photos.partialPermission() && !photos.fullPermission())
        context.getSharedPreferences("settings",0).edit().putBoolean("album",true).commit()
        check(photos.scan(true,{},{error("partial access")})==0 && store.all().isEmpty())
        check(photos.manualGrants().any { photos.readable(Uri.parse(it)) })
    }

    @Test fun lifecycle() = isolated { context,store ->
        assumeTrue(base.packageName.endsWith(".lab"))
        val photos=PhotoLibrary(context,store)
        check(photos.fullPermission())
        val settings=context.getSharedPreferences("settings",0)
        val manual=photos.manualGrants().first { it.contains("/picker/") }
        val picked=store.savePhoto(manual,"","手选","2026-01-01",false)!!
        fun enable() { settings.edit().putBoolean("album",true).commit() }
        enable()
        check(!photos.disableIfRevoked())
        photos.scan(true,{},{})
        val dual=store.get(picked)!!
        check(dual.albumUri.isNotBlank() && dual.manualUri==manual)
        check(store.all().count { it.photoKey==dual.photoKey }==1)
        photos.disableAlbum()
        check(store.all().single().id==picked && photos.accessible(store.get(picked)!!) && photos.readable(Uri.parse(manual)))
        check(photos.scan(true,{},{error("disabled")})==0)
        enable()
        photos.scan(true,{},{})
        val resolver=context.contentResolver
        val uri=resolver.insert(MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY),
            ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME,"DropZone-check-"+System.nanoTime()+".png")
                put(MediaStore.Images.Media.MIME_TYPE,"image/png")
            })!!
        var deleted=false
        try {
            resolver.openOutputStream(uri)!!.use { Bitmap.createBitmap(16,16,Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.PNG,100,it) }
            photos.scan(false,{},{})
            photos.scan(false,{},{})
            val photo=store.all().single { it.albumUri==uri.toString() }
            val id=photo.id
            val journal=store.save("journal","保留日记",journalTarget=id)
            val event=store.save("event","测试")
            store.setEventMembers(event,setOf(id))
            store.update(id,ContentValues().apply { put("ocr","zebra321");put("state","processing") })
            store.writeVisualEmbedding(id,"check",byteArrayOf(1))
            val repo=SqliteMemoryRepository(store,photos)
            fun hits()=repo.snapshot().let { Search.find(it.items,it.attachments,Search.parse("zebra321"),null,"",AndroidSearchTokenizer()) }
            check(hits().isNotEmpty() && photos.analysisTarget(id,photo.uri)!=null)
            settings.edit().putBoolean("album",false).commit()
            check(hits().isEmpty() && MemoryReview.eligible(repo.snapshot().items).none { it.id==id })
            check(photos.analysisTarget(id,photo.uri)==null)
            enable()
            photos.reconcileSources({ it!=uri && photos.readable(it) },{})
            check(store.get(id)?.state=="unavailable" && photos.analysisTarget(id,photo.uri)==null)
            check(store.indexedPhotos("check").isEmpty() && hits().isEmpty())
            val recovered=mutableSetOf<Long>()
            photos.reconcile { recovered.add(it) }
            check(id in recovered && store.get(id)?.state=="ready")
            store.writeVisualEmbedding(id,"check",byteArrayOf(2))
            check(resolver.delete(uri,null,null)==1)
            deleted=true
            photos.reconcile {}
            check(store.get(id)==null && photos.analysisTarget(id,photo.uri)==null)
            check(store.members(event).isEmpty() && store.get(journal)!!.journalTarget==null)
            check(store.indexedPhotos("check").isEmpty())
            store.clear()
            check(store.all().isEmpty() && photos.readable(Uri.parse(manual)))
        } finally { if(!deleted) resolver.delete(uri,null,null) }
    }
}
