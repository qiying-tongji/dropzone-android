package com.bitocean.dropzone

import android.content.ContextWrapper
import android.content.pm.PackageManager
import android.os.SystemClock
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Test
import java.io.File
import kotlin.math.abs

// 只用独立测试库和虚构媒体标识，不读取原图，也不修改设备授权。
class Stage5Test {
    private val base=InstrumentationRegistry.getInstrumentation().targetContext
    private fun timed(action:()->Unit):Long {
        val start=SystemClock.elapsedRealtimeNanos()
        action()
        return (SystemClock.elapsedRealtimeNanos()-start)/1000
    }
    @Test fun measurements() {
        val out=File(base.filesDir,"stage5.csv")
        out.writeText("n,round,insert_us,snapshot_us,find_us,trash20_us,restore20_us,db_bytes,visible_revoked,wrong_loss,duplicates,orphans,id_diff,bad_worker_targets,results\n")
        for(n in listOf(100,500,1000,5000)) for(round in 1..3) {
            val ctx=TestDataContext(base)
            try {
                var granted=true
                val access=object:ContextWrapper(ctx) {
                    override fun checkSelfPermission(permission:String)=if(granted) PackageManager.PERMISSION_GRANTED else PackageManager.PERMISSION_DENIED
                }
                ctx.getSharedPreferences("settings",0).edit().putBoolean("album",true).commit()
                val ids=mutableSetOf<Long>()
                val photos=mutableListOf<Long>()
                val notes=mutableListOf<Long>()
                val events=mutableListOf<Long>()
                Store(ctx).use { s ->
                    val p=PhotoLibrary(access,s)
                    val db=s.writableDatabase
                    val insert=timed {
                        db.beginTransaction()
                        try {
                            repeat(n) { i ->
                                val day="2025-12-20"
                                val uri="content://stage5/photo/$i"
                                val id=when(i%10) {
                                    in 0..3 -> s.savePhoto(uri,uri,"现场照$i",day,true,takenDate=day)!!.also { photos.add(it) }
                                    4 -> s.save("link","购票$i",uri="https://example.com/$i")
                                    5,6 -> s.save("text","上海笔记$i","散场后的晚风",tags="旅行").also { notes.add(it) }
                                    7,8 -> s.save("journal","日记$i",journalTarget=photos.last())
                                    else -> s.save("event","演出$i",date=day).also {
                                        events.add(it)
                                        s.setEventMembers(it,setOf(photos.last(),notes.last()))
                                    }
                                }
                                ids.add(id)
                            }
                            db.setTransactionSuccessful()
                        } finally { db.endTransaction() }
                    }
                    val bytes=File(db.path).length()
                    val repo=UiDataRepository(s,p)
                    lateinit var snap:UiDataSnapshot
                    val load=timed { snap=repo.load() }
                    check(snap.items.size==n)
                    var hits=0
                    val search=timed {
                        hits=Search.find(snap.items,snap.attachments,Search.parse("上海笔记"),null,"",AndroidSearchTokenizer()).size
                    }
                    check(hits>0)
                    val bin=TrashBin(s)
                    val keys=mutableListOf<TrashKey>()
                    val drop=timed { notes.take(20).forEach { keys.add(bin.move(it,false)) } }
                    check(s.all().size==n-20)
                    val restore=timed { check(bin.apply(keys,true).succeeded==20) }
                    repeat(3) { s.savePhoto("content://stage5/photo/0","content://stage5/photo/0","重复","2025-12-20",true) }
                    val duplicates=s.all().size-n
                    granted=false
                    val revoked=SqliteMemoryRepository(s,p).snapshot()
                    val visible=revoked.items.count { it.kind=="photo" }
                    val wrongLoss=abs(n-photos.size-revoked.items.count { it.kind!="photo" })
                    val stale=photos.take(10).count { p.analysisTarget(it,null)!=null }
                    granted=true
                    // 虚构地址没有真实原图，恢复必须被拒绝。用共享文字测有效关联的往返。
                    val unavailable=bin.move(photos[3],false)
                    check(bin.apply(listOf(unavailable),true).failed==1)
                    check(s.record(photos[3])!=null)
                    val shared=notes[1]
                    check(s.eventsFor(shared).single().id==events.first())
                    s.setEventMembers(events[1],setOf(shared))
                    val e=bin.move(events.first(),false)
                    val note=bin.move(shared,false)
                    check(s.eventsFor(shared).none { it.id==events.first() })
                    check(bin.apply(listOf(e,note),true).succeeded==2)
                    check(s.eventsFor(shared).size==2)
                    val orphan=db.rawQuery("SELECT count(*) FROM attachment a LEFT JOIN memory e ON a.event=e.id LEFT JOIN memory m ON a.item=m.id WHERE e.id IS NULL OR m.id IS NULL OR e.kind!='event'",null).use { it.moveToFirst();it.getInt(0) }
                    Store(ctx).use { reopened ->
                        check(reopened.all().size==n-1 && reopened.get(photos[3])==null)
                        val actual=reopened.records(true).map { it.id }.toSet()
                        val diff=(ids-actual).size+(actual-ids).size
                        out.appendText(listOf(n,round,insert,load,search,drop,restore,bytes,visible,wrongLoss,duplicates,orphan,diff,stale,hits).joinToString(",")+"\n")
                        check(listOf(visible,wrongLoss,duplicates,orphan,diff,stale).all { it==0 })
                        check(reopened.readableDatabase.isDatabaseIntegrityOk)
                    }
                }
            } finally { ctx.clean() }
        }
    }
}
