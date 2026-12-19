// 使用隔离数据库与调度替身验证仓储写入，不创建真实提醒任务。
package com.bitocean.dropzone

import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import java.time.LocalDate

private class RecordingReminders : ReminderScheduler {
    val queued=mutableListOf<Reminder>()
    val cancelled=mutableListOf<ReminderTarget>()
    var fail=false
    override fun enqueue(reminder:Reminder) {
        if(fail)error("模拟调度失败")
        queued.add(reminder)
    }
    override fun cancel(target:ReminderTarget) { cancelled.add(target) }
}

@RunWith(AndroidJUnit4::class)
class WriteRepositoriesTest {
    private lateinit var context:TestDataContext
    private lateinit var store:Store
    private lateinit var extras:MemoryExtras
    private lateinit var photos:PhotoLibrary
    @Before fun setup() {
        context=TestDataContext(ApplicationProvider.getApplicationContext())
        store=Store(context);extras=MemoryExtras(store);photos=PhotoLibrary(context,store)
    }
    @After fun cleanup() { store.close();context.clean() }

    @Test fun sharedLinksUseExistingDeduplicationAndMergeNotes() {
        val repo=ImportRepository(context,store,photos)
        val first=repo.saveSharedText("第一条 https://example.com",null)
        val second=repo.saveSharedText("第二条 https://example.com","来源标题")
        assertEquals(first,second)
        assertEquals(1,store.all().size)
        assertTrue(store.get(first)!!.body.contains("第一条"))
        assertTrue(store.get(first)!!.body.contains("第二条"))
    }
    @Test fun textImportUsesProvidedClock() {
        val repo=ImportRepository(context,store,photos) { LocalDate.of(2026,1,1) }
        val id=repo.saveSharedText("保存文字",null)
        assertEquals("text",store.get(id)!!.kind)
        assertEquals("2026-01-01",store.get(id)!!.date)
    }
    @Test fun stalePhotoBatchStopsBeforeAnyRegistration() {
        context.getSharedPreferences("settings",0).edit().putLong("library_cycle",2).commit()
        val uri=Uri.parse("content://ungranted/photo/1")
        val result=ImportRepository(context,store,photos).importPhotos(listOf(uri,uri),false,1)
        assertTrue(result.cancelled)
        assertEquals(1,result.total)
        assertEquals(0,result.saved)
        assertTrue(store.all().isEmpty())
    }

    private fun target()=ReminderTarget("memory",store.save("text","提醒资料"))
    private fun reminders(scheduler:ReminderScheduler)=ReminderRepository(context,store,photos,scheduler) { 1000L }

    @Test fun scheduleCreatesOneVersionedReminder() {
        val target=target()
        val scheduler=RecordingReminders()
        reminders(scheduler).schedule(target,2000)
        val saved=extras.reminder(target)!!
        assertEquals("pending",saved.state)
        assertEquals(listOf(saved),scheduler.queued)
    }
    @Test fun staleDialogCannotCancelOrCompleteRescheduledReminder() {
        val target=target()
        val scheduler=RecordingReminders()
        val repo=reminders(scheduler)
        repo.schedule(target,2000)
        val old=extras.reminder(target)!!
        repo.schedule(target,3000)
        val current=extras.reminder(target)!!
        assertNotEquals(old.version,current.version)
        assertThrows(IllegalArgumentException::class.java) { repo.complete(old) }
        assertThrows(IllegalArgumentException::class.java) { repo.cancel(target,old.version) }
        assertEquals(current,extras.reminder(target))
        assertTrue(scheduler.cancelled.isEmpty())
        repo.complete(current)
        assertEquals("done",extras.reminder(target)!!.state)
    }
    @Test fun cancellationDeletesRecordAndCancelsScheduling() {
        val target=target()
        val scheduler=RecordingReminders()
        val repo=reminders(scheduler)
        repo.schedule(target,2000)
        repo.cancel(target)
        assertNull(extras.reminder(target))
        assertEquals(listOf(target),scheduler.cancelled)
    }
    @Test fun pastReminderNeverWritesOrQueuesWork() {
        val target=target()
        val scheduler=RecordingReminders()
        assertThrows(IllegalArgumentException::class.java) { reminders(scheduler).schedule(target,999) }
        assertNull(extras.reminder(target))
        assertTrue(scheduler.queued.isEmpty())
    }
    @Test fun missingReminderTargetNeverQueuesWork() {
        val scheduler=RecordingReminders()
        assertThrows(IllegalArgumentException::class.java) {
            reminders(scheduler).schedule(ReminderTarget("memory",99999),2000)
        }
        assertTrue(extras.reminders().isEmpty())
        assertTrue(scheduler.queued.isEmpty())
    }
    @Test fun schedulerFailureDoesNotLeaveFalsePendingStatus() {
        val target=target()
        val scheduler=RecordingReminders().apply { fail=true }
        assertThrows(IllegalStateException::class.java) { reminders(scheduler).schedule(target,2000) }
        assertEquals("missed",extras.reminder(target)!!.state)
    }

    private fun photo():Long = requireNotNull(store.savePhoto(
        "content://fixture/photo/1","fixture","照片","2026-01-01",false))
    private fun face(item:Long):Long {
        val id=extras.createGroup(PhotoGroupingWorker.FACE,"人物")
        extras.addMember(PhotoGroupingWorker.FACE,item,0,id,manual=true)
        return id
    }
    // 授权判断在结构测试中替换；真实无授权拒绝由单独用例验证。
    private fun groups()=PhotoGroupRepository(context,store,photos) { true }

    @Test fun movingAndMergingKeepMembershipConsistent() {
        val item=photo()
        val source=face(item)
        val destination=extras.createGroup(PhotoGroupingWorker.FACE,"目标")
        val repo=groups()
        repo.move(source,item,destination)
        assertTrue(extras.members(source).isEmpty())
        assertEquals(setOf(item),extras.members(destination))
        repo.merge(destination,source)
        assertEquals(setOf(item),extras.members(source))
        assertFalse(extras.groups(PhotoGroupingWorker.FACE).any { it.id==destination })
    }
    @Test fun crossTypeMoveAndMergeAreRejectedWithoutChanges() {
        val item=photo()
        val source=face(item)
        val place=extras.createGroup(PhotoGroupingWorker.PLACE,"地点")
        assertThrows(IllegalArgumentException::class.java) { groups().move(source,item,place) }
        assertThrows(IllegalArgumentException::class.java) { groups().merge(source,place) }
        assertEquals(setOf(item),extras.members(source))
    }
    @Test fun failedSplitRollsBackNewGroup() {
        val item=photo()
        val source=face(item)
        store.writableDatabase.execSQL("CREATE TRIGGER reject_group_move BEFORE UPDATE OF group_id ON photo_group_member BEGIN SELECT RAISE(ABORT,'test failure'); END")
        assertThrows(android.database.SQLException::class.java) { groups().split(source,item,"新人物") }
        assertEquals(listOf(source),extras.groups(PhotoGroupingWorker.FACE).map { it.id })
        assertEquals(setOf(item),extras.members(source))
    }
    @Test fun splitRechecksMembershipBeforeCreatingGroup() {
        val item=photo()
        val source=extras.createGroup(PhotoGroupingWorker.FACE,"空分组")
        assertThrows(IllegalArgumentException::class.java) { groups().split(source,item,"新人物") }
        assertEquals(1,extras.groups(PhotoGroupingWorker.FACE).size)
    }
    @Test fun inaccessiblePhotoCannotCreatePlaceOrMove() {
        val item=photo()
        val source=face(item)
        val repo=PhotoGroupRepository(context,store,photos)
        assertThrows(IllegalArgumentException::class.java) { repo.assignNewPlace(item,"新地点") }
        assertThrows(IllegalArgumentException::class.java) { repo.move(source,item,null) }
        assertTrue(extras.groups(PhotoGroupingWorker.PLACE).isEmpty())
        assertEquals(setOf(item),extras.members(source))
    }
    @Test fun manualPlaceAndRenameUseValidatedRepositoryEntry() {
        val item=photo()
        val repo=groups()
        val place=repo.assignNewPlace(item,"地点")
        repo.rename(place," 新名称 ")
        assertEquals("新名称",extras.groups(PhotoGroupingWorker.PLACE).single().name)
        repo.assignPlace(item,null)
        assertTrue(extras.members(place).isEmpty())
    }
}
