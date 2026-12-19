// 编辑草稿由 SavedStateHandle 保存；后台事务成功后才结束编辑。
package com.bitocean.dropzone

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*

internal data class EditorUiState(val draft: ItemDraft = ItemDraft(), val active: Boolean = false,
    val saving: Boolean = false, val savedId: Long? = null, val error: String? = null)

internal class EditorViewModel(
    private val saved: SavedStateHandle, private val repository: ItemRepository,
    private val dispatcher: CoroutineDispatcher = Dispatchers.IO
) : ViewModel() {
    private val restored = ItemDraft(saved["editId"], saved["editKind"] ?: "text", saved["editTitle"] ?: "",
        saved["editBody"] ?: "", saved["editUri"] ?: "", saved["editDate"] ?: "", saved["editEnd"] ?: "",
        saved["editTags"] ?: "", saved["editTarget"])
    private val mutable = MutableStateFlow(EditorUiState(restored, saved["editActive"] ?: false))
    val state = mutable.asStateFlow()
    fun begin(draft: ItemDraft) {
        if (!state.value.active) update(draft)
        saved["editActive"] = true
        mutable.value = state.value.copy(active = true, savedId = null, error = null)
    }
    fun update(draft: ItemDraft) {
        if (state.value.saving) return
        saved["editId"] = draft.id; saved["editKind"] = draft.kind; saved["editTitle"] = draft.title
        saved["editBody"] = draft.body; saved["editUri"] = draft.uri; saved["editDate"] = draft.date
        saved["editEnd"] = draft.end; saved["editTags"] = draft.tags; saved["editTarget"] = draft.target
        mutable.value = state.value.copy(draft = draft, error = null)
    }
    fun cancel() {
        if (state.value.saving) return
        saved["editActive"] = false
        mutable.value = state.value.copy(active = false, savedId = null)
    }
    fun consumed() {
        saved["editActive"] = false
        mutable.value = state.value.copy(active = false, savedId = null)
    }
    fun save() {
        if (state.value.saving) return
        val draft = state.value.draft
        mutable.value = state.value.copy(saving = true, error = null)
        viewModelScope.launch {
            try {
                val id = withContext(dispatcher) { repository.save(draft) }
                mutable.value = state.value.copy(saving = false, savedId = id)
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (error: Exception) {
                mutable.value = state.value.copy(saving = false, error = error.message ?: "保存失败，请重试")
            }
        }
    }
}
