// 详情状态与后台写入；页面离开后拒绝旧任务结果。
package com.bitocean.dropzone

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*

internal data class DetailUiState(val id: Long? = null, val details: ItemDetails? = null,
    val loading: Boolean = false, val missing: Boolean = false, val message: String? = null)

@OptIn(kotlinx.coroutines.FlowPreview::class)
internal class DetailViewModel(
    private val saved: SavedStateHandle, private val repository: ItemRepository,
    private val dispatcher: CoroutineDispatcher = Dispatchers.IO,
    changes: Flow<Long> = emptyFlow()
) : ViewModel() {
    private val mutable = MutableStateFlow(DetailUiState(id = saved["detailId"]))
    val state = mutable.asStateFlow()
    private var generation = 0L
    private var job: Job? = null
    private var active = false

    init {
        viewModelScope.launch {
            changes.drop(1).collect {
                delay(200)
                job?.join()
                if (active) state.value.id?.let(::load)
            }
        }
    }

    fun load(id: Long) {
        active = true
        saved["detailId"] = id
        execute(id) { repository.detail(id) }
    }
    fun deactivate() {
        active = false; generation++; job?.cancel()
        mutable.value = state.value.copy(details = null)
    }
    fun change(expectedId: Long? = state.value.id, operation: (ItemRepository, Long) -> Unit) {
        val id = expectedId ?: return
        if (!active || state.value.id != id) return
        execute(id) { operation(repository, id); repository.detail(id) }
    }
    private fun execute(id: Long, action: () -> ItemDetails?) {
        job?.cancel()
        val version = ++generation
        // 后台复核同一条记录时保留当前内容。切换记录、失去权限或记录消失时清空。
        if (state.value.id != id || state.value.details == null)
            mutable.value = DetailUiState(id, loading = true)
        job = viewModelScope.launch {
            try {
                val details = withContext(dispatcher) { action() }
                if (active && version == generation) mutable.value = DetailUiState(id, details, missing = details == null)
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) {
                if (active && version == generation) mutable.value = DetailUiState(id, message = "读取或保存失败，请重试")
            }
        }
    }
}
