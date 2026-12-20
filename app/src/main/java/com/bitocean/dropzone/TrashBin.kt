package com.bitocean.dropzone

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import androidx.work.*
import java.util.concurrent.TimeUnit

internal val trashPeriod = TimeUnit.DAYS.toMillis(30)
internal fun createTrash(db: SQLiteDatabase) {
    for (table in listOf("memory","memory_theme")) {
        db.execSQL("ALTER TABLE $table ADD COLUMN deleted_at INTEGER")
        db.execSQL("CREATE INDEX ${table}_deleted ON $table(deleted_at)")
    }
}

internal data class TrashKey(val theme:Boolean,val id:Long,val at:Long) {
    val table get()=if(theme) "memory_theme" else "memory"
}
internal data class TrashEntry(val key:TrashKey,val kind:String,val title:String,val preview:String,val photo:Memory?,val reminder:Long?)
internal data class TrashResult(val succeeded:Int,val failed:Int,val remindersFailed:Int)

internal class TrashBin(private val store:Store, private val clock:()->Long=System::currentTimeMillis) {
    private val context=store.appContext
    private val db get()=store.writableDatabase
    private val photos=PhotoLibrary(context,store)
    private val extras=MemoryExtras(store)
    private fun target(id:Long)=ReminderTarget("memory",id)
    private fun time(key:TrashKey)=db.rawQuery("SELECT deleted_at FROM "+key.table+" WHERE id=? AND deleted_at IS NOT NULL",
        arrayOf(key.id.toString())).use { if(it.moveToFirst()) it.getLong(0) else null }

    fun move(id:Long,theme:Boolean):TrashKey = synchronized(Store.photoLock) {
        val key=TrashKey(theme,id,clock())
        require(time(key)==null)
        extras.transaction {
            db.execSQL("UPDATE "+key.table+" SET deleted_at=? WHERE id=? AND deleted_at IS NULL",arrayOf(key.at,id))
            check(time(key)==key.at)
            if(!theme) {
                db.execSQL("UPDATE memory_reminder SET state='paused' WHERE target_type='memory' AND target_id=? AND state='pending'",arrayOf(id))
                db.execSQL("UPDATE memory SET state='ready' WHERE id=? AND state='processing'",arrayOf(id))
            }
        }
        if(!theme && context is android.app.Application) {
            runCatching { ReminderWorker.cancel(context,target(id)) }
            runCatching { WorkManager.getInstance(context).cancelUniqueWork("ocr-$id") }
        }
        key
    }

    fun count(grants:Set<String>):Int {
        val cutoff=clock()-trashPeriod
        val themes=db.rawQuery("SELECT count(*) FROM memory_theme WHERE deleted_at>?",arrayOf(cutoff.toString())).use { it.moveToFirst();it.getInt(0) }
        val album=photos.albumActive()
        return themes + db.rawQuery("SELECT kind,manual_uri,album_uri FROM memory WHERE deleted_at>?",arrayOf(cutoff.toString())).use {
            var count=0
            while(it.moveToNext()) if(it.getString(0)!="photo" || it.getString(1) in grants || (album && it.getString(2).isNotBlank())) count++
            count
        }
    }

    private fun keys(expired:Boolean):List<TrashKey> {
        val op=if(expired) "<=" else ">"
        return db.rawQuery("SELECT 0,id,deleted_at FROM memory WHERE deleted_at $op ? UNION ALL SELECT 1,id,deleted_at FROM memory_theme WHERE deleted_at $op ? ORDER BY 3 DESC",
            Array(2){(clock()-trashPeriod).toString()}).use { c ->
            buildList { while(c.moveToNext()) add(TrashKey(c.getInt(0)==1,c.getLong(1),c.getLong(2))) }
        }
    }

    private fun purge(key:TrashKey) {
        if(key.theme) extras.deleteTheme(key.id)
        else {
            val uri=store.record(key.id)?.manualUri.orEmpty()
            store.remove(key.id)
            if(uri.isNotBlank()) runCatching { photos.releaseUnused(uri) }
        }
    }
    fun expire()=synchronized(Store.photoLock) {
        keys(true).forEach { purge(it) }
    }

    fun list():List<TrashEntry> = synchronized(Store.photoLock) {
        expire()
        val grants=photos.manualGrants()
        keys(false).mapNotNull { key ->
            if(key.theme) db.rawQuery("SELECT name FROM memory_theme WHERE id=?",arrayOf(key.id.toString())).use {
                if(it.moveToFirst()) TrashEntry(key,"theme",it.getString(0),"当前可恢复的事件："+extras.themeEvents(key.id).size+" 项",null,null) else null
            } else {
                val m=store.record(key.id) ?: return@mapNotNull null
                if(!photos.accessible(m,grants,true)) return@mapNotNull null
                val photo=m.takeIf { it.kind=="photo" && it.state!="unavailable" }
                val body=when {
                    m.kind=="event" -> listOf(m.dateLabel,m.body,"当前可恢复的直接关联资料："+store.members(key.id).count { photos.accessible(it,grants) }+" 项").filter(String::isNotBlank).joinToString("\n")
                    m.kind=="photo" && photo==null -> "原图暂不可用，请检查系统相册后重试。"
                    else -> listOf(m.dateLabel,m.body,if(m.kind=="link")m.uri else "",m.tags).filter { it.isNotBlank() }.joinToString("\n")
                }
                TrashEntry(key,m.kind,m.title,body,photo,extras.reminder(target(key.id))?.takeIf { it.state=="paused" && it.time>clock() }?.time)
            }
        }
    }

    fun apply(keys:Collection<TrashKey>,restore:Boolean,resume:Boolean=false):TrashResult {
        var success=0
        var missed=0
        for(key in keys.distinct()) synchronized(Store.photoLock) {
            if(time(key)!=key.at) return@synchronized
            if(!restore || key.at<=clock()-trashPeriod) {
                runCatching { purge(key) }.onSuccess { if(!restore) success++ }
                return@synchronized
            }
            val item=if(key.theme) null else store.record(key.id)
            if(item!=null && (!photos.accessible(item,includeUnavailable=true) || item.kind=="photo" && !photos.readable(Uri.parse(item.uri)))) return@synchronized
            val paused=item?.let { extras.reminder(target(it.id)) }?.takeIf { it.state=="paused" }
            try {
                extras.transaction {
                    db.execSQL("UPDATE "+key.table+" SET deleted_at=NULL WHERE id=? AND deleted_at=?",arrayOf(key.id,key.at))
                    if(item?.kind=="photo" && item.state=="unavailable")
                        db.execSQL("UPDATE memory SET state='ready' WHERE id=?",arrayOf(key.id))
                    if(paused!=null) extras.deleteReminder(paused.target)
                }
            } catch(_:Exception) { return@synchronized }
            success++
            if(resume && paused!=null && paused.time>clock()) runCatching {
                ReminderRepository(context,store,photos).schedule(paused.target,paused.time)
            }.onFailure { missed++ }
            val prefs=context.getSharedPreferences("settings",0)
            if(item?.kind=="photo" && prefs.getBoolean("ocr",false) && (item.ocrState=="pending" || item.labelState=="pending"))
                runCatching { OcrWorker.enqueue(context,item.id,prefs.getLong("epoch",0)) }
        }
        return TrashResult(success,keys.distinct().size-success,missed)
    }
}

class TrashCleanupWorker(context:Context,params:WorkerParameters):Worker(context,params) {
    override fun doWork():Result = try {
        Store(applicationContext).use { TrashBin(it).expire() }
        Result.success()
    } catch(_:Exception) { Result.retry() }
}
