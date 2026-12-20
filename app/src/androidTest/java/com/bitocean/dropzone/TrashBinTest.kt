package com.bitocean.dropzone

import android.content.ContentValues
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Test

class TrashBinTest {
    private val ctx=TestDataContext(InstrumentationRegistry.getInstrumentation().targetContext)
    private var now=1800000000000L
    private fun checkStore(test:(Store,TrashBin,MemoryExtras)->Unit) {
        try {
            Store(ctx).use { test(it,TrashBin(it){now},MemoryExtras(it)) }
        } finally { ctx.clean() }
    }

    @Test fun relationships() = checkStore { s,b,x ->
        val event=s.save("event","上海演出")
        val ticket=s.save("text","票根",tags="重要")
        val link=s.save("link","链接",uri="https://example.com")
        val journal=s.save("journal","日记",journalTarget=event)
        s.setEventMembers(event,setOf(ticket,link))
        val theme=x.setThemeEvents(null,setOf(event))
        val tk=b.move(ticket,false)
        check(s.members(event).single().id==link)
        s.setEventMembers(event,setOf(link))
        val ev=b.move(event,false)
        x.setThemeEvents(theme,emptySet())
        val th=b.move(theme,true)
        check(s.get(event)==null && x.themes().isEmpty() && s.attachmentIds().isEmpty())
        check(s.all().map{it.id}.toSet()==setOf(journal,link))
        check(b.list().size==3)
        check(b.apply(listOf(tk,th),true).succeeded==2)
        check(x.themeEvents(theme).isEmpty())
        check(b.apply(listOf(ev),true).succeeded==1)
        check(x.themeEvents(theme)==setOf(event))
        check(s.attachmentIds()[event]!!.toSet()==setOf(ticket,link,journal))
        check(s.get(ticket)!!.tags=="重要")
        now++
        val fresh=b.move(event,false)
        check(b.apply(listOf(ev),false).failed==1)
        check(b.apply(listOf(fresh),false).succeeded==1)
        check(s.get(journal)!!.journalTarget==null && s.get(link)!=null && x.themeEvents(theme).isEmpty())
    }

    @Test fun restorePendingAndClearFromSearch() = checkStore { s,b,x ->
        val p=PhotoLibrary(ctx,s)
        val id=s.save("event","待恢复")
        val t=ReminderTarget("memory",id)
        now=System.currentTimeMillis()
        val future=now+3600000
        x.saveReminder(Reminder(t,future,"pending","old"),"UTC")
        val k=b.move(id,false)
        check(SqliteMemoryRepository(s,p).snapshot().items.isEmpty())
        check(UiDataRepository(s,p).load().trashCount==1)
        check(SqliteItemRepository(ctx,s,p).detail(id)==null)
        check(b.apply(listOf(k),true,false).succeeded==1)
        check(x.reminder(t)==null && UiDataRepository(s,p).load().trashCount==0)
    }

    @Test fun expiryAndClear() = checkStore { s,b,x ->
        val a=b.move(s.save("text","expired"),false)
        x.saveTheme("过期")
        b.move(x.themes().single().first,true)
        now+=trashPeriod-1
        check(b.list().size==2)
        val recent=b.move(s.save("journal","recent"),false)
        now++
        check(b.apply(listOf(a),true).failed==1)
        b.expire()
        check(s.record(a.id)==null && b.list().single().key==recent)
        s.clear()
        check(b.list().isEmpty())
    }

    @Test fun privacyAndAutomaticScan() = checkStore { s,b,x ->
        ctx.getSharedPreferences("settings",0).edit().putBoolean("album",true).commit()
        val uri="content://fixture/preview"
        val id=s.savePhoto(uri,uri,"照片","2026-01-01",true)!!
        s.update(id,ContentValues().apply { put("ocr","hidden");put("labels","猫") })
        s.writeVisualEmbedding(id,"model",byteArrayOf(1))
        val g=x.createGroup("place","上海")
        x.setPlace(id,g)
        val k=b.move(id,false)
        check(s.all().isEmpty() && s.indexedPhotos("model").isEmpty() && x.members(g).isEmpty())
        check(s.savePhoto(uri,uri,"重复","2026-01-01",true)==null)
        check(s.records(true).size==1)
        check(b.apply(listOf(k),true).failed==1)
        s.clearAnalysis()
        check(s.record(id)!!.ocr.isEmpty())
        check(b.apply(listOf(k),false).succeeded==1 && s.excluded(uri))
        check(s.savePhoto(uri,uri,"已排除","2026-01-01",true)==null)
        val other=s.savePhoto(uri,uri,"重选","2026-01-01",false)!!
        check(!s.excluded(uri))
        s.setPhotoSources(s.get(other)!!,"",uri)
        b.move(other,false)
        PhotoLibrary(ctx,s).disableAlbum()
        check(s.record(other)==null)
    }

    @Test fun reminderAndReopen() = checkStore { s,b,x ->
        val id=s.save("event","提醒")
        val target=ReminderTarget("memory",id)
        x.saveReminder(Reminder(target,now+5000,"pending","version"),"UTC")
        val key=b.move(id,false)
        check(x.reminders().isEmpty() && x.reminder(target)?.state=="paused")
        Store(ctx).use { other ->
            check(other.get(id)==null && TrashBin(other){now}.list().single().reminder==now+5000)
        }
        now+=6000
        check(b.apply(listOf(key),true,true).succeeded==1 && x.reminder(target)==null)
    }

    @Test fun explicitReminderOptIn() = checkStore { s,b,x ->
        org.junit.Assume.assumeTrue(ctx.packageName.endsWith(".showcase"))
        s.writableDatabase.execSQL("INSERT INTO memory(id,kind,title,body,date,uri,tags) VALUES(9999999,'event','测试恢复提醒','','2026-01-01','','')")
        val id=9999999L
        val target=ReminderTarget("memory",id)
        now=System.currentTimeMillis()
        val future=now+3600000
        x.saveReminder(Reminder(target,future,"pending","old"),"UTC")
        val key=b.move(id,false)
        val restored=b.apply(listOf(key),true,true)
        check(restored.succeeded==1 && restored.remindersFailed==0)
        val reminder=x.reminder(target)!!
        check(reminder.version!="old" && reminder.time==future && reminder.state=="pending")
        ReminderWorker.cancel(ctx,target)
    }

    @Test fun handSelectedPhoto() = checkStore { s,b,x ->
        org.junit.Assume.assumeTrue(ctx.packageName.endsWith(".showcase"))
        val p=PhotoLibrary(ctx,s)
        val uri=p.manualGrants().first()
        val id=s.savePhoto(uri,"","手选","2026-01-01",false)!!
        val event=s.save("event","演出")
        s.setEventMembers(event,setOf(id))
        s.setEventCover(event,id)
        val g=x.createGroup("place","上海")
        x.setPlace(id,g)
        val key=b.move(id,false)
        check(p.deletedMatch(android.net.Uri.parse(uri))==key)
        check(p.analysisTarget(id,uri)==null)
        check(b.list().single().photo?.id==id)
        check(b.apply(listOf(key),true).succeeded==1)
        check(s.get(event)!!.eventCover==id && s.members(event).single().id==id && id in x.members(g))
    }
}
