package com.bitocean.dropzone

import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Test

class EventLifecycleTest {
    @Test fun systemOriginalRemainsReadableInDemo() {
        val base=InstrumentationRegistry.getInstrumentation().targetContext
        org.junit.Assume.assumeTrue(base.packageName.endsWith(".showcase"))
        val ctx=TestDataContext(base)
        try {
            Store(ctx).use { store ->
                val photos=PhotoLibrary(ctx,store)
                val uri=photos.manualGrants().first()
                val id=store.savePhoto(uri,"","现场照","2026-12-20",false)!!
                val first=store.save("event","上海演出")
                val second=store.save("event","上海周末")
                val repo=SqliteItemRepository(ctx,store,photos)
                for (event in listOf(first,second)) repo.members(event,setOf(id))
                check(repo.detail(id)!!.events.size==2)
                store.remove(first)
                check(repo.detail(second)!!.linked.single().id==id)
                store.remove(id)
                check(repo.detail(second)!!.linked.isEmpty())
                check(photos.readable(android.net.Uri.parse(uri)))
            }
        } finally { ctx.clean() }
    }

    @Test fun sharedPhotoAndIndependentJournalSurviveEventRemoval() {
        val ctx=TestDataContext(InstrumentationRegistry.getInstrumentation().targetContext)
        try {
            Store(ctx).use { store ->
                val extras=MemoryExtras(store)
                val day="2025-12-20"
                val ticket=store.savePhoto("content://fixture/ticket","ticket","票根",day,false)!!
                val scene=store.savePhoto("content://fixture/stage","stage","现场照",day,false)!!
                val url=store.saveLink("购票链接","","https://example.com/show",day,"用户填写")
                val show=store.save("event","上海演出",date=day)
                val trip=store.save("event","上海周末",date=day)
                val diary=store.save("journal","当天日记",date=day,journalTarget=show)
                val note=store.save("journal","合照日记",date=day,journalTarget=scene)
                val memberIds=setOf(ticket,scene,url)
                store.setEventMembers(show,memberIds)
                store.setEventMembers(trip,setOf(scene))
                store.setEventCover(show,scene)
                store.setEventCover(trip,scene)
                val theme=extras.setThemeEvents(null,setOf(show,trip))
                val target=ReminderTarget("memory",show)
                extras.saveReminder(Reminder(target,123,"pending","fixture"),"UTC")
                fun links()=EventLinks(store.all(),store.attachmentIds())
                check(links().eventsFor(setOf(ticket))[ticket]!!.single().id==show)
                check(links().contents(show).map { it.id }.toSet()==memberIds+diary+note)
                check(links().eventsFor(setOf(scene))[scene]!!.size==2)
                store.setEventMembers(show,memberIds-scene)
                check(store.get(show)!!.eventCover==null && store.get(trip)!!.eventCover==scene)
                check(links().contents(show).none { it.id==note })
                store.setEventMembers(show,memberIds)
                store.remove(show)
                check(extras.reminder(target)==null && extras.themeEvents(theme)==setOf(trip))
                check(store.get(diary)!!.journalTarget==null && memberIds.all { store.get(it)!=null })
                check(links().contents(trip).map { it.id }.toSet()==setOf(scene,note))
                store.markUnavailable(scene)
                val visible=MemoryReview.eligible(store.all())
                check(EventLinks(visible,store.attachmentIds()).contents(trip).isEmpty())
                store.remove(scene)
                check(store.get(trip)!!.eventCover==null && store.members(trip).isEmpty())
                check(store.get(note)!!.journalTarget==null && store.get(url)!=null && store.get(ticket)!=null)
                extras.deleteTheme(theme)
                check(store.get(trip)!=null)
            }
        } finally { ctx.clean() }
    }
}
