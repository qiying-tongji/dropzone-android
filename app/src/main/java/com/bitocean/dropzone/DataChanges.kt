// 同进程的数据失效版本；状态流不会因订阅暂时停止而丢失最终版本。
package com.bitocean.dropzone

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

internal object DataChanges {
    private val revision = MutableStateFlow(0L)
    val changes = revision.asStateFlow()
    fun committed() { revision.update { it + 1 } }
}
