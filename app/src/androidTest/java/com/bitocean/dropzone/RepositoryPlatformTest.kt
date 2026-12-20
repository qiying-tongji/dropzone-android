// 用隔离数据库测试历史升级、原子写入和真实权限边界。
package com.bitocean.dropzone

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class RepositoryPlatformTest {
    private lateinit var context:TestDataContext
    @Before fun setup() { context=TestDataContext(ApplicationProvider.getApplicationContext()) }
    @After fun cleanup() { context.clean() }

    @Test fun versionOneDatabaseUpgradesWithoutLosingContent() {
        val raw=context.openOrCreateDatabase("memories.db",Context.MODE_PRIVATE,null)
        raw.execSQL("CREATE TABLE memory(id INTEGER PRIMARY KEY AUTOINCREMENT,kind TEXT,title TEXT,body TEXT,uri TEXT,date TEXT,tags TEXT,ocr TEXT DEFAULT '',state TEXT DEFAULT 'ready',automatic INTEGER DEFAULT 0,hidden INTEGER DEFAULT 0)")
        raw.execSQL("CREATE TABLE attachment(event INTEGER,item INTEGER,PRIMARY KEY(event,item))")
        raw.execSQL("CREATE TABLE excluded(uri TEXT PRIMARY KEY)")
        raw.execSQL("INSERT INTO memory(kind,title,body,uri,date,tags) VALUES('event','旧资料','保留正文','','2024-02-29','旅行')")
        raw.version=1; raw.close()
        Store(context).use { store ->
            val entry=store.all().single()
            assertEquals("旧资料",entry.title)
            assertEquals("保留正文",entry.body)
            assertEquals("2024-02-29",entry.occurredDate)
            assertEquals(13,store.readableDatabase.version)
            assertTrue(store.readableDatabase.rawQuery("PRAGMA table_info(ai_source)",null).use { columns ->
                val names=buildSet { while(columns.moveToNext()) add(columns.getString(1)) }
                names.containsAll(listOf("source_kind","source_ref","source_meta"))
            })
            assertTrue(MemoryExtras(store).themes().isEmpty())
        }
    }

    @Test fun failedAttachmentReplacementRollsBackRemovedMembers() {
        Store(context).use { store ->
            val first=store.save("text","原附件")
            val second=store.save("text","新附件")
            val event=store.save("event","事件")
            store.setEventMembers(event,setOf(first))
            store.writableDatabase.execSQL("CREATE TRIGGER reject_attachment BEFORE INSERT ON attachment BEGIN SELECT RAISE(ABORT,'test failure'); END")
            val repository=SqliteItemRepository(context,store,PhotoLibrary(context,store))
            try { repository.members(event,setOf(second)); fail("应回滚") } catch (_:android.database.SQLException) {}
            assertEquals(setOf(first),store.members(event).map { it.id }.toSet())
        }
    }

    @Test fun ungrantedPhotoReferenceIsNotAnAuthorization() {
        Store(context).use { store ->
            val id=requireNotNull(store.savePhoto("content://not-granted/photo/1","test","照片","2026-01-01",false))
            val event=store.save("event","事件")
            store.setEventMembers(event,setOf(id))
            val photos=PhotoLibrary(context,store)
            assertFalse(photos.accessible(requireNotNull(store.get(id)),includeUnavailable=true))
            val snapshot=SqliteMemoryRepository(store,photos).snapshot()
            assertFalse(snapshot.items.any { it.id==id })
            assertTrue(snapshot.attachments[event].isNullOrEmpty())
            assertNull(SqliteItemRepository(context,store,photos).detail(id))
        }
    }

    @Test fun failedDraftDoesNotOverwriteExistingRecord() {
        Store(context).use { store ->
            val id=store.save("text","原标题")
            val repository=SqliteItemRepository(context,store,PhotoLibrary(context,store))
            try { repository.save(ItemDraft(id,"text","新标题",date="invalid"));fail("应拒绝非法日期") }
            catch (_:IllegalArgumentException) {}
            assertEquals("原标题",store.get(id)!!.title)
        }
    }

    @Test fun mainThreadDatabaseAccessIsExplicitlyRejected() {
        var rejected=false
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            Store(context).use {
                try { it.all() } catch (_:IllegalStateException) { rejected=true }
            }
        }
        assertTrue(rejected)
    }

    @Test fun detailsReflectTagsAndFlagsAfterReopeningRepository() {
        Store(context).use { store ->
            val repository=SqliteItemRepository(context,store,PhotoLibrary(context,store))
            val id=repository.save(ItemDraft(title="文字",date="2026-01-01"))
            repository.tags(id,"旅行")
            repository.flag(id,ItemFlag.Hidden,true)
            val reopened=SqliteItemRepository(context,store,PhotoLibrary(context,store))
            assertEquals("旅行",reopened.detail(id)!!.item.tags)
            assertTrue(reopened.detail(id)!!.item.hidden)
        }
    }
}
