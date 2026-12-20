package com.bitocean.dropzone

import android.content.ContextWrapper
import android.database.sqlite.SQLiteDatabase
import java.io.File

import org.junit.Test
import androidx.test.platform.app.InstrumentationRegistry

class StoreChecks {
 @Test fun editDeleteAndRollbackTheme() {
  val context = TestDataContext(InstrumentationRegistry.getInstrumentation().targetContext)
  try {
   Store(context).use { s ->
    val x=MemoryExtras(s)
    val ids=listOf("event","journal","text","link").map { kind ->
     val id=s.save(kind,"原名")
     s.edit(id,kind,"新名称","测试","2026-01-01","标签",null,null)
     check(s.get(id)?.title=="新名称")
     id
    }
    val theme=x.setThemeEvents(null,setOf(ids.first()))
    s.writableDatabase.execSQL("CREATE TRIGGER reject_import BEFORE INSERT ON theme_event BEGIN SELECT RAISE(ABORT,'test'); END")
    check(runCatching { x.setThemeEvents(theme,setOf(ids.first())) }.isFailure)
    check(x.themeEvents(theme)==setOf(ids.first()))
    s.writableDatabase.execSQL("DROP TRIGGER reject_import")
    x.setThemeEvents(theme, emptySet())
    check(x.themeEvents(theme).isEmpty() && s.get(ids.first())!=null)
    ids.forEach { s.remove(it); check(s.get(it)==null) }
   }
  } finally { context.clean() }
 }

 @Test fun migrateAndReuseEvents() {
  val context = TestDataContext(InstrumentationRegistry.getInstrumentation().targetContext)
  try {
   SQLiteDatabase.openOrCreateDatabase(context.getDatabasePath("memories.db"), null).use { db ->
    Store(context).use { it.createV9(db) }
    db.execSQL("INSERT INTO memory_theme VALUES(1,'旅行')")
    db.execSQL("INSERT INTO memory(kind,title,body,uri,date,tags,occurred_date) VALUES('photo','照片','','a','2025-01-01','风景','2025-01-01'),('event','出行','车票','','2025-01-01','','2025-01-01')")
    db.execSQL("INSERT INTO milestone VALUES(1,1,'出行','2025-01-01','',0),(2,1,'到达','2025-01-01','笔记',1),(3,1,'游览','2025-01-02','',0),(4,1,'出行','2025-01-01','车票',1)")
    db.execSQL("INSERT INTO milestone_link VALUES(1,2),(3,2)")
    db.execSQL("INSERT INTO milestone_collection VALUES(3,'风景')")
    db.execSQL("INSERT INTO memory_reminder VALUES('milestone',2,'',123,'UTC','pending','old')")
    db.version=9
   }
   Store(context).use { s ->
    val x=MemoryExtras(s)
    check(x.themeEvents(1)==setOf(2L,3L,4L))
    check(s.all().size==4 && s.members(2).single().id==1L)
    check(s.get(3)?.body=="笔记" && x.reminder(ReminderTarget("memory",3))?.version=="old")
    check(s.members(3).single().id==1L && s.members(4).single().id==1L)
    check(s.readableDatabase.rawQuery("SELECT name FROM sqlite_master WHERE name LIKE 'milestone%'",null).use { it.count==0 })
    val other=x.setThemeEvents(null,setOf(2L,1L))
    check(x.themeEvents(other)==setOf(2L))
    x.deleteTheme(other)
    check(s.get(2)!=null)
    s.remove(2)
    check(x.themeEvents(1)==setOf(3L,4L))
   }
   Store(context).use { check(MemoryExtras(it).themeEvents(1)==setOf(3L,4L)) }
  } finally { context.clean() }
 }

 @Test fun upgradeAndMerge() {
  val targetContext = InstrumentationRegistry.getInstrumentation().targetContext
  val dir = kotlin.io.path.createTempDirectory(targetContext.cacheDir.toPath(), "store-check").toFile()
  val isolated = object : ContextWrapper(targetContext) {
   override fun getDatabasePath(name: String): File = File(dir, name)
  }
  val report = mutableListOf<String>()
  try {
   val file = isolated.getDatabasePath("memories.db")
   SQLiteDatabase.openOrCreateDatabase(file, null).use { db ->
    db.execSQL("CREATE TABLE memory(id INTEGER PRIMARY KEY AUTOINCREMENT,kind TEXT,title TEXT,body TEXT,uri TEXT,date TEXT,tags TEXT,ocr TEXT DEFAULT '',state TEXT DEFAULT 'ready',automatic INTEGER DEFAULT 0,hidden INTEGER DEFAULT 0,labels TEXT DEFAULT '',labels_en TEXT DEFAULT '')")
    db.execSQL("CREATE TABLE attachment(event INTEGER,item INTEGER,PRIMARY KEY(event,item))")
    db.execSQL("CREATE TABLE excluded(uri TEXT PRIMARY KEY)")
    db.execSQL("INSERT INTO memory(kind,title,body,uri,date,tags,ocr) VALUES('photo','old','note','content://test/old','2020-03-01','','ticket')")
    db.version=3
   }
   Store(isolated).use { s ->
    check(s.writableDatabase.path==file.path && s.writableDatabase.version==12)
    check(s.get(1)!!.let { it.manualUri==it.uri && it.ocr=="ticket" && it.body=="note" })
    report+="v3-v10 OK"
    val a=s.savePhoto("content://test/a","keyA","A","2025-01-01",false)!!
    repeat(2){check(s.savePhoto("content://test/a","keyA","A","2025-01-01",false)==a)}
    val b=s.savePhoto("content://test/b","keyB","B","2025-01-01",true)!!
    check(a!=b && s.all().size==3)
    report+="repeat and distinct OK"
    val e=s.save("event","concert")
    s.setEventMembers(e,setOf(b)); s.setEventCover(e,b)
    val j=s.save("journal","journal",journalTarget=b)
    val x=MemoryExtras(s)
    val g=x.createGroup("place","Shanghai")
    x.addMember("place",b,0,g,manual=true); x.finishScan("place",b)
    val moved=mutableListOf<Reminder>()
    s.onReminderMoved={ moved.add(it) }
    x.saveReminder(Reminder(ReminderTarget("memory",b),123,"pending","test"),"UTC")
    s.edit(b,"photo","edited","notes","2025-01-01","tag",null,null)
    fun merge()=s.savePhoto("content://test/b","keyB","B","2025-01-01",true,"keyA")
    val db=s.writableDatabase
    db.execSQL("CREATE TEMP TRIGGER abort_merge BEFORE DELETE ON memory BEGIN SELECT RAISE(ABORT,'test rollback'); END")
    check(runCatching { merge() }.isFailure)
    check(moved.isEmpty() && x.reminder(ReminderTarget("memory",b))?.version=="test")
    check(s.get(j)?.journalTarget==b && s.get(e)?.eventCover==b && x.members(g).contains(b))
    db.execSQL("DROP TRIGGER abort_merge")
    report+="rollback OK"
    check(merge()==a && s.get(b)==null && s.get(j)?.journalTarget==a && s.get(e)?.eventCover==a && s.members(e).single().id==a)
    check(s.get(a)!!.let { it.title=="edited" && it.tags=="tag" && it.body=="notes" && it.albumUri.endsWith("/b") && it.manualUri.endsWith("/a") })
    report+="links and notes OK"
    val reminder=x.reminder(ReminderTarget("memory",a))?.version=="test"
    val group=a in x.members(g) && x.hasScan("place",a)
    report+="reminder=$reminder manualGroup=$group"
    check(reminder && group)
    check(moved.single()==Reminder(ReminderTarget("memory",a),123,"pending","test"))
    val other=s.savePhoto("content://test/c","keyC","C","2025-01-01",true)!!
    x.setPlace(other,null)
    x.saveReminder(Reminder(ReminderTarget("memory",other),456,"pending","later"),"UTC")
    check(s.savePhoto("content://test/c","keyC","C","2025-01-01",true,"keyB")==a)
    check(x.reminders().single()==moved.single() && a in x.members(g) && moved.size==1)
    report+="pending handoff and conflicts OK"
    s.remove(e)
    check(s.get(a)!=null && s.get(j)!=null)
    s.remove(a); check(s.get(j)?.journalTarget==null && x.members(g).isEmpty() && x.reminders().isEmpty())
    val l=s.saveLink("web","abc","https://example.com","2025-01-01","test")
    check(s.saveLink("web","def","https://example.com","2025-01-01","test")==l)
    check(s.get(l)!!.body.contains("def"))
    val t=s.save("text","t"); s.edit(t,"text","updated","body",null,"",null,null)
    check(s.get(t)?.title=="updated")
    report+="delete and link/text CRUD OK"
   }
   Store(isolated).use { s ->
    check(s.all().size==4 && s.writableDatabase.isDatabaseIntegrityOk)
    report+="reopen integrity OK"
   }
  } finally { dir.deleteRecursively() }
 }
}
