// 持久记录读取后重建 Worker，确认旧任务不会覆盖较新的用户决定。
package com.bitocean.dropzone

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.work.ListenableWorker
import androidx.work.workDataOf
import androidx.work.testing.TestWorkerBuilder
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import java.util.concurrent.Executors

@RunWith(AndroidJUnit4::class)
class WorkerContinuityTest {
    private lateinit var context:TestDataContext
    private val executor=Executors.newSingleThreadExecutor()
    @Before fun setup() { context=TestDataContext(ApplicationProvider.getApplicationContext()) }
    @After fun cleanup() { executor.shutdownNow();context.clean() }

    @Test fun obsoleteOcrTaskDoesNotRewriteDatabaseAfterRestart() {
        context.getSharedPreferences("settings",0).edit().putBoolean("ocr",true).putLong("epoch",20).commit()
        val id=Store(context).use { it.save("text","保留内容") }
        val worker=TestWorkerBuilder<OcrWorker>(context,executor)
            .setInputData(workDataOf("id" to id,"epoch" to 19L)).build()
        assertEquals(ListenableWorker.Result.success(),worker.doWork())
        Store(context).use { assertEquals("保留内容",it.get(id)!!.title);assertEquals("ready",it.get(id)!!.state) }
    }

    @Test fun oldReminderVersionCannotSendOrCompleteNewReminder() {
        val target=ReminderTarget("memory",1)
        Store(context).use {
            MemoryExtras(it).saveReminder(Reminder(target,1,"pending","new-version"),"UTC")
        }
        val worker=TestWorkerBuilder<ReminderWorker>(context,executor).setInputData(
            workDataOf("type" to "memory","id" to 1L,"version" to "old-version")).build()
        assertEquals(ListenableWorker.Result.success(),worker.doWork())
        Store(context).use { assertEquals("pending",MemoryExtras(it).reminder(target)!!.state) }
    }
}
