// 只在模型队列锁内重置计时，超时也必须重新取得同一把锁。
package com.bitocean.dropzone.ai

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

internal class IdleModelRelease(private val scope: CoroutineScope, private val gate: Mutex) {
    private var timer: Job? = null

    fun cancel() {
        timer?.cancel()
        timer = null
    }

    fun arm(kind: ModelKind, release: suspend () -> Unit) {
        cancel()
        timer = scope.launch {
            delay(DeviceAiPolicy.idleMillis(kind))
            gate.withLock { release() }
        }
    }
}
