// 使用内存仓储验证详情与编辑状态，避免依赖实际数据库。
package com.bitocean.dropzone

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModelStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.*
import org.junit.*
import org.junit.Assert.*

internal class FakeItems : ItemRepository {
    var value: Memory? = memory(1,title="旧标题")
    var failure = false
    var saves = 0
    var lastDraft: ItemDraft? = null
    override fun detail(id:Long) = value?.takeIf { it.id==id }?.let {
        if(failure)error("读取失败")
        ItemDetails(it,null,emptyList(),emptyList(),emptyList(),null,listOf(it))
    }
    override fun save(draft:ItemDraft):Long {
        saves++
        if(failure)error("保存失败")
        lastDraft=draft
        return draft.id ?: 2
    }
    override fun tags(id:Long,tags:String) { value=value?.copy(tags=tags) }
    override fun flag(id:Long,flag:ItemFlag,value:Boolean) {
        this.value=this.value?.let { if(flag==ItemFlag.Hidden)it.copy(hidden=value) else it.copy(highlight=value) }
    }
    override fun members(id:Long,members:Set<Long>)=Unit
    override fun cover(id:Long,cover:Long?)=Unit
    override fun remove(id:Long) { value=null }
    override fun export(id:Long)=""
}

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class ItemModelsTest {
    private val dispatcher=StandardTestDispatcher()
    private val repository=FakeItems()
    private val stores=mutableListOf<ViewModelStore>()
    @Test fun sameDetailDoesNotFlashLoadingButDeletionClearsIt()=runTest(dispatcher) {
        val model=detail()
        model.load(1)
        advanceUntilIdle()
        val shown=model.state.value.details
        assertNotNull(shown)
        model.load(1)
        assertFalse(model.state.value.loading)
        assertSame(shown,model.state.value.details)
        advanceUntilIdle()
        repository.value=null
        model.load(1)
        advanceUntilIdle()
        assertTrue(model.state.value.missing)
        assertNull(model.state.value.details)
        model.load(2)
        assertTrue(model.state.value.loading)
        assertNull(model.state.value.details)
    }
    @Before fun setup() { Dispatchers.setMain(dispatcher) }
    @After fun cleanup() { stores.forEach(ViewModelStore::clear); Dispatchers.resetMain() }
    private fun detail(changes:MutableStateFlow<Long> = MutableStateFlow(0L)) =
        DetailViewModel(SavedStateHandle(),repository,dispatcher,changes).also {
            stores.add(ViewModelStore().apply { put("detail",it) })
        }
    private fun editor(saved:SavedStateHandle=SavedStateHandle()) =
        EditorViewModel(saved,repository,dispatcher).also {
            stores.add(ViewModelStore().apply { put("editor",it) })
        }

    @Test fun detailRefreshesWhenDataChanges()=runTest(dispatcher) {
        val changes=MutableStateFlow(0L)
        val model=detail(changes)
        model.load(1); advanceUntilIdle()
        assertEquals("旧标题",model.state.value.details!!.item.title)
        repository.value=repository.value!!.copy(title="OCR 更新")
        changes.value++
        advanceUntilIdle()
        assertEquals("OCR 更新",model.state.value.details!!.item.title)
    }
    @Test fun detailDoesNotRetainContentsAfterLeaving()=runTest(dispatcher) {
        val model=detail()
        model.load(1); advanceUntilIdle(); model.deactivate()
        assertNull(model.state.value.details)
    }
    @Test fun detailMissingIsDifferentFromReadFailure()=runTest(dispatcher) {
        val model=detail()
        repository.failure=true
        model.load(1); advanceUntilIdle()
        assertNotNull(model.state.value.message)
        repository.failure=false; repository.value=null
        model.load(1); advanceUntilIdle()
        assertTrue(model.state.value.missing)
    }
    @Test fun detailFlagsAreWrittenThroughRepository()=runTest(dispatcher) {
        val model=detail()
        model.load(1); advanceUntilIdle()
        model.change { repo,id -> repo.flag(id,ItemFlag.Hidden,true) }
        advanceUntilIdle()
        assertTrue(model.state.value.details!!.item.hidden)
    }
    @Test fun editorRetainsDraftAndAssociation()=runTest(dispatcher) {
        val saved=SavedStateHandle()
        val model=editor(saved)
        val draft=ItemDraft(kind="journal",title="日记",date="2026-01-01",target=1)
        model.begin(draft)
        model.update(draft.copy(body="尚未保存"))
        val restored=editor(saved)
        assertTrue(restored.state.value.active)
        assertEquals("尚未保存",restored.state.value.draft.body)
        assertEquals(1L,restored.state.value.draft.target)
    }
    @Test fun duplicateSavePressesWriteOnlyOnce()=runTest(dispatcher) {
        val model=editor()
        model.begin(ItemDraft(title="文字",date="2026-01-01"))
        model.save(); model.save(); advanceUntilIdle()
        assertEquals(1,repository.saves)
        assertEquals(2L,model.state.value.savedId)
    }
    @Test fun failedSaveKeepsDraftForRetry()=runTest(dispatcher) {
        val model=editor()
        model.begin(ItemDraft(title="文字",date="2026-01-01"))
        repository.failure=true
        model.save(); advanceUntilIdle()
        assertTrue(model.state.value.active)
        assertEquals("文字",model.state.value.draft.title)
        assertNotNull(model.state.value.error)
        repository.failure=false
        model.save(); advanceUntilIdle()
        assertEquals(2L,model.state.value.savedId)
    }
    @Test fun saveAndConsumeEndsSession()=runTest(dispatcher) {
        val saved=SavedStateHandle()
        val model=editor(saved)
        model.begin(ItemDraft(title="文字",date="2026-01-01"))
        model.save(); advanceUntilIdle(); model.consumed()
        assertFalse(editor(saved).state.value.active)
    }
    @Test fun cancelDiscardsEditorSession()=runTest(dispatcher) {
        val model=editor()
        model.begin(ItemDraft(title="草稿"))
        model.cancel()
        assertFalse(model.state.value.active)
        assertEquals(0,repository.saves)
    }
}
