// 进程级依赖容器只持有应用上下文，配置变化时复用数据库与服务。
package com.bitocean.dropzone

import android.app.Application

class DropZoneApplication : Application() {
    internal val container by lazy { AppContainer(this) }
}
