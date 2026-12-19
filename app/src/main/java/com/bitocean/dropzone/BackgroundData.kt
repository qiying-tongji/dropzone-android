// 后台操作完成后更新读模型，再执行当前页面的回调；页面离开后不抢回导航。
package com.bitocean.dropzone

import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal fun <T> MainActivity.performData(action: () -> T, completed: (T) -> Unit = {}) {
    val destination = content
    lifecycleScope.launch {
        try {
            val (result, snapshot) = withContext(Dispatchers.IO) {
                val value = action()
                DataChanges.committed()
                value to dataReader.load()
            }
            uiData = snapshot
            if (alive && content === destination) completed(result)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            if (alive && content === destination) toast(getString(R.string.operation_failed))
        }
    }
}
