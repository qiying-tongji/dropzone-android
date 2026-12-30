// 进程级依赖容器只持有应用上下文，配置变化时复用数据库与服务。
package com.bitocean.dropzone

import android.app.Application
import androidx.work.*
import java.util.concurrent.TimeUnit

class DropZoneApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        WorkManager.getInstance(this).enqueueUniquePeriodicWork("trash-expiry", ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<TrashCleanupWorker>(12,TimeUnit.HOURS).build())
    }
    private val containerDelegate=lazy { AppContainer(this) }
    internal val container by containerDelegate
    override fun onTrimMemory(level:Int) {
        super.onTrimMemory(level)
        // UI_HIDDEN 只表示切到后台。不要让普通切屏中断图片描述。
        if (level != TRIM_MEMORY_UI_HIDDEN && level >= TRIM_MEMORY_RUNNING_LOW && containerDelegate.isInitialized())
            container.ai.releaseMemory()
    }
}
