// 提醒写入与任务调度在同一业务入口协调；旧弹窗不能取消新版本提醒。
package com.bitocean.dropzone

import android.content.Context
import android.net.Uri
import java.time.ZoneId
import java.util.UUID

internal interface ReminderScheduler {
    fun enqueue(reminder: Reminder)
    fun cancel(target: ReminderTarget)
}

internal class WorkReminderScheduler(private val context: Context) : ReminderScheduler {
    override fun enqueue(reminder: Reminder) = ReminderWorker.enqueue(context, reminder)
    override fun cancel(target: ReminderTarget) = ReminderWorker.cancel(context, target)
}

internal class ReminderRepository(
    context: Context, private val store: Store, private val photos: PhotoLibrary,
    private val scheduler: ReminderScheduler = WorkReminderScheduler(context.applicationContext),
    private val now: () -> Long = System::currentTimeMillis
) {
    private val extras = MemoryExtras(store)

    fun schedule(target: ReminderTarget, time: Long) = synchronized(Store.photoLock) {
        require(time > now()) { "请选择未来的时间" }
        validate(target)
        val reminder = Reminder(target, time, "pending", UUID.randomUUID().toString())
        extras.saveReminder(reminder, ZoneId.systemDefault().id)
        try {
            scheduler.enqueue(reminder)
        } catch (error: Exception) {
            extras.setReminderState(reminder, "missed")
            throw error
        }
    }

    fun complete(expected: Reminder) = synchronized(Store.photoLock) {
        val current = requireNotNull(extras.reminder(expected.target)) { "提醒已移除" }
        require(current.version == expected.version) { "提醒已更新，请重新打开" }
        extras.setReminderState(current, "done")
        scheduler.cancel(current.target)
    }

    fun cancel(target: ReminderTarget, expectedVersion: String? = null) = synchronized(Store.photoLock) {
        val current = extras.reminder(target)
        require(expectedVersion == null || current?.version == expectedVersion) { "提醒已更新，请重新打开" }
        extras.deleteReminder(target)
        scheduler.cancel(target)
    }

    private fun validate(target: ReminderTarget) {
        require(when (target.kind) {
            "milestone" -> extras.milestone(target.id) != null
            "collection" -> target.collection.isNotBlank()
            "memory" -> store.get(target.id)?.let {
                photos.accessible(it) && (it.kind != "photo" || photos.readable(Uri.parse(it.uri)))
            } == true
            else -> false
        }) { "提醒关联的资料已不可用" }
    }
}
