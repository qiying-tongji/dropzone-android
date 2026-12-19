// 在真实 Android 运行时验证分词、页面重建和 SQLite 检索快照。
package com.bitocean.dropzone

import android.content.Context
import android.content.ContextWrapper
import android.database.DatabaseErrorHandler
import android.database.sqlite.SQLiteDatabase
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.time.LocalDate
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SearchPlatformTest {
    @Test fun platformTokenizerFiltersStopWords() {
        assertEquals(listOf("咖啡"), AndroidSearchTokenizer().words("找 咖啡 的"))
    }

    @Test fun recreationRestoresConditionsAndDraft() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            val day = LocalDate.of(2026, 1, 1)
            scenario.onActivity { activity ->
                activity.searchModel.draft("昨天")
                activity.searchModel.submit("photo")
                activity.searchModel.filters(day..day, "旅行")
                activity.search()
                activity.searchModel.draft("尚未提交的文字")
            }
            scenario.recreate()
            scenario.onActivity { activity ->
                val state = activity.searchModel.state.value
                assertEquals("搜索", activity.tab)
                assertEquals("昨天", state.request.text)
                assertEquals("photo", state.request.kind)
                assertEquals(day..day, state.request.dates)
                assertEquals("旅行", state.request.tag)
                assertEquals("尚未提交的文字", state.draft)
            }
        }
    }

    @Test fun leavingSearchClearsBoundResultsAndReturnsSafely() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                activity.searchModel.draft("本地测试")
                activity.searchModel.submit()
                activity.search()
                activity.tab = "合集"
                activity.home()
                assertNull(activity.searchRenderer)
                assertNull(activity.searchModel.state.value.result)
                activity.search()
                assertEquals("本地测试", activity.searchModel.state.value.request.text)
            }
        }
    }

    @Test fun sqliteSnapshotTracksAttachmentDeletionWithoutTouchingUserData() = runBlocking {
        val prefix = "search-test-${UUID.randomUUID()}-"
        val application = ApplicationProvider.getApplicationContext<Context>()
        // 仅改变数据库文件名，权限和媒体访问仍使用真实平台上下文。
        val context = object : ContextWrapper(application) {
            override fun getDatabasePath(name: String) = application.getDatabasePath(prefix + name)
            override fun deleteDatabase(name: String) = application.deleteDatabase(prefix + name)
            override fun openOrCreateDatabase(name: String, mode: Int, factory: SQLiteDatabase.CursorFactory?) =
                application.openOrCreateDatabase(prefix + name, mode, factory)
            override fun openOrCreateDatabase(name: String, mode: Int, factory: SQLiteDatabase.CursorFactory?,
                                              errorHandler: DatabaseErrorHandler?) =
                application.openOrCreateDatabase(prefix + name, mode, factory, errorHandler)
        }
        val store = Store(context)
        try {
            val item = store.save("text", "测试票根")
            val event = store.save("event", "测试事件")
            store.setEventMembers(event, setOf(item))
            val repository = SqliteMemoryRepository(store, PhotoLibrary(context, store))
            val before = repository.snapshot()
            assertEquals(setOf(item, event), before.items.map { it.id }.toSet())
            assertEquals(listOf(item), before.attachments[event])
            val visual = object : VisualSearchGateway {
                override fun state() = VisualSearchState()
                override fun setEnabled(enabled: Boolean) = Unit
                override fun merge(hits: List<Search.Match>, snapshot: MemorySnapshot,
                                   query: Search.Query, request: SearchRequest) = hits
            }
            val service = SearchService(repository, visual, AndroidSearchTokenizer())
            val hits = service.search(SearchRequest("票根")).hits
            assertEquals(setOf(item, event), hits.map { it.item.id }.toSet())
            store.remove(item)
            assertTrue(repository.snapshot().attachments[event].isNullOrEmpty())
            assertTrue(service.search(SearchRequest("票根")).hits.isEmpty())
        } finally {
            store.close()
            context.deleteDatabase("memories.db")
        }
    }
}
