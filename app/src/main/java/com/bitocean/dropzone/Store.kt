// 管理本地资料表、版本升级和关联数据。
package com.bitocean.dropzone

import android.content.*
import android.database.Cursor
import android.database.sqlite.*
import java.time.LocalDate

class Store(context:Context): SQLiteOpenHelper(context,"memories.db",null,13) {
 internal val appContext = context.applicationContext
 internal var onReminderMoved: (Reminder) -> Unit = { ReminderWorker.enqueue(appContext, it) }
 // 平台层明确拒绝主线程 SQL，防止后续页面绕过后台入口。
 override fun getReadableDatabase(): SQLiteDatabase {
  check(android.os.Looper.myLooper()!=android.os.Looper.getMainLooper()) { "数据库读取必须在后台执行" }
  return super.getReadableDatabase()
 }
 override fun getWritableDatabase(): SQLiteDatabase {
  check(android.os.Looper.myLooper()!=android.os.Looper.getMainLooper()) { "数据库写入必须在后台执行" }
  return super.getWritableDatabase()
 }
 override fun onCreate(db:SQLiteDatabase) {
  createV9(db)
  migrateThemes(db)
  createTrash(db)
  com.bitocean.dropzone.ai.AiIndexSchema.create(db)
 }
 internal fun createV9(db:SQLiteDatabase) {
  db.execSQL("CREATE TABLE memory(id INTEGER PRIMARY KEY AUTOINCREMENT,kind TEXT,title TEXT,body TEXT,uri TEXT,date TEXT,tags TEXT,ocr TEXT DEFAULT '',state TEXT DEFAULT 'ready',automatic INTEGER DEFAULT 0,hidden INTEGER DEFAULT 0,labels TEXT DEFAULT '',labels_en TEXT DEFAULT '')")
  db.execSQL("CREATE UNIQUE INDEX source ON memory(uri) WHERE uri != '' AND kind='photo'")
  db.execSQL("CREATE TABLE attachment(event INTEGER,item INTEGER,PRIMARY KEY(event,item))")
  db.execSQL("CREATE TABLE excluded(uri TEXT PRIMARY KEY)")
  addSourceColumns(db)
  addReviewColumns(db)
  addVisualIndex(db)
  addEventEndDate(db)
  MemoryExtras.create(db)
  MemoryExtras.addPreviewsAndCollections(db)
 }
 // 按旧版本依次补齐结构，保留已有资料。
 override fun onUpgrade(db:SQLiteDatabase,old:Int,new:Int) {
  if(old<2) db.execSQL("ALTER TABLE memory ADD COLUMN labels TEXT DEFAULT ''")
  if(old<3){
   db.execSQL("ALTER TABLE memory ADD COLUMN labels_en TEXT DEFAULT ''")
   db.execSQL("UPDATE memory SET labels_en=labels WHERE labels!=''")
  }
  if(old<4){
   addSourceColumns(db)
   db.execSQL("UPDATE memory SET manual_uri=CASE WHEN automatic=0 THEN uri ELSE '' END, album_uri=CASE WHEN automatic=1 THEN uri ELSE '' END, ocr_state=CASE WHEN ocr!='' THEN 'found' ELSE 'pending' END, label_state=CASE WHEN labels_en!='' THEN 'found' ELSE 'pending' END WHERE kind='photo'")
  }
  if(old<5){
   addReviewColumns(db)
   db.execSQL("UPDATE memory SET occurred_date=date WHERE kind IN ('event','journal')")
  }
  if(old<6)addVisualIndex(db)
  if(old<7)addEventEndDate(db)
  if(old<8)MemoryExtras.create(db)
  if(old<9)MemoryExtras.addPreviewsAndCollections(db)
  if(old<10)migrateThemes(db)
  if(old<11)createTrash(db)
  if(old<12 && new>=12)com.bitocean.dropzone.ai.AiIndexSchema.create(db)
  if(old>=12 && old<13 && new>=13)com.bitocean.dropzone.ai.AiIndexSchema.migrateTo13(db)
 }
 private fun addEventEndDate(db:SQLiteDatabase){
  db.execSQL("ALTER TABLE memory ADD COLUMN event_end_date TEXT NOT NULL DEFAULT ''")
 }
 private fun addVisualIndex(db:SQLiteDatabase){
  db.execSQL("CREATE TABLE visual_embedding(memory_id INTEGER PRIMARY KEY, model TEXT NOT NULL, vector BLOB NOT NULL)")
  db.execSQL("CREATE TRIGGER remove_visual_embedding AFTER DELETE ON memory BEGIN DELETE FROM visual_embedding WHERE memory_id=old.id; END")
  db.execSQL("CREATE TRIGGER invalidate_visual_embedding AFTER UPDATE OF uri,state ON memory WHEN new.uri!=old.uri OR new.state='unavailable' BEGIN DELETE FROM visual_embedding WHERE memory_id=old.id; END")
 }
 fun indexedPhotos(model:String):Set<Long> = readableDatabase.rawQuery(
  "SELECT memory_id FROM visual_embedding WHERE model=? AND memory_id IN (SELECT id FROM memory WHERE deleted_at IS NULL)",arrayOf(model)
 ).use{rows->buildSet{while(rows.moveToNext())add(rows.getLong(0))}}
 fun writeVisualEmbedding(id:Long,model:String,vector:ByteArray){
 try {

  writableDatabase.insertWithOnConflict("visual_embedding",null,ContentValues().apply{
   put("memory_id",id);put("model",model);put("vector",vector)
  },SQLiteDatabase.CONFLICT_REPLACE)

 } finally { if (!writableDatabase.inTransaction()) DataChanges.committed() }
}
 // 逐条读取指定模型的向量，避免混用不同版本。
 fun scanVisualEmbeddings(model:String,read:(Long,ByteArray)->Unit){
  readableDatabase.rawQuery("SELECT memory_id,vector FROM visual_embedding WHERE model=? AND memory_id IN (SELECT id FROM memory WHERE deleted_at IS NULL)",arrayOf(model)).use{rows->
   while(rows.moveToNext())read(rows.getLong(0),rows.getBlob(1))
  }
 }
 fun clearVisualEmbeddings(){
 try {
writableDatabase.delete("visual_embedding",null,null)
 } finally { if (!writableDatabase.inTransaction()) DataChanges.committed() }
}
 private fun addReviewColumns(db:SQLiteDatabase){
  db.execSQL("ALTER TABLE memory ADD COLUMN added_date TEXT NOT NULL DEFAULT ''")
  db.execSQL("ALTER TABLE memory ADD COLUMN occurred_date TEXT NOT NULL DEFAULT ''")
  db.execSQL("ALTER TABLE memory ADD COLUMN journal_target INTEGER")
  db.execSQL("ALTER TABLE memory ADD COLUMN event_cover INTEGER")
  db.execSQL("ALTER TABLE memory ADD COLUMN highlight INTEGER NOT NULL DEFAULT 0")
  db.execSQL("CREATE INDEX journal_target_index ON memory(journal_target) WHERE journal_target IS NOT NULL")
 }
 private fun addSourceColumns(db:SQLiteDatabase) {
  for(column in listOf("manual_uri","album_uri","photo_key","ocr_regions","title_source")){
   db.execSQL("ALTER TABLE memory ADD COLUMN ${column} TEXT NOT NULL DEFAULT ''")
  }
  for(column in listOf("ocr_state","label_state")){
   db.execSQL("ALTER TABLE memory ADD COLUMN ${column} TEXT NOT NULL DEFAULT 'pending'")
  }
  db.execSQL("CREATE INDEX photo_identity ON memory(photo_key) WHERE photo_key!=''")
 }
 private fun Cursor.memory()=Memory(getLong(0),getString(1),getString(2),getString(3),getString(4),getString(5),getString(6),getString(7),getString(8),getInt(9)==1,getInt(10)==1,getString(11),getString(12),getString(13),getString(14),getString(15),getString(18),getString(19),getString(16),getString(17),
  getString(20),getString(21),if(isNull(22))null else getLong(22),if(isNull(23))null else getLong(23),getInt(24)==1,getString(25))
 fun all() = records(false)
 internal fun records(includeDeleted:Boolean):List<Memory> = readableDatabase.rawQuery(
  "SELECT * FROM memory "+(if(includeDeleted) "" else "WHERE deleted_at IS NULL ")+"ORDER BY id DESC",null).use { c -> buildList { while(c.moveToNext()) add(c.memory()) } }
 fun get(id:Long)=record(id,false)
 internal fun record(id:Long,includeDeleted:Boolean=true)=readableDatabase.rawQuery("SELECT * FROM memory WHERE id=?"+(if(includeDeleted) "" else " AND deleted_at IS NULL"),arrayOf(id.toString())).use{if(it.moveToFirst())it.memory() else null}
 fun save(kind:String,title:String,body:String="",uri:String="",date:String=LocalDate.now().toString(),tags:String="",titleSource:String="",journalTarget:Long?=null,eventEnd:String?=null):Long=synchronized(photoLock) {
 try {

  writableDatabase.insertOrThrow("memory",null,ContentValues().apply{
   put("kind",kind);put("title",title);put("body",body);put("uri",uri);put("date",date);put("tags",tags);put("title_source",titleSource)
   put("added_date",LocalDate.now().toString())
   if(kind=="event"||kind=="journal")put("occurred_date",date)
   if(kind=="event")put("event_end_date",validateEventEnd(date,eventEnd))
   if(kind=="journal")put("journal_target",validJournalTarget(journalTarget))
  })

 } finally { if (!writableDatabase.inTransaction()) DataChanges.committed() }
}
 fun edit(id:Long,kind:String,title:String,body:String,date:String?,tags:String,uri:String?,target:Long?,eventEnd:String?=null)=synchronized(photoLock){
  val existing=get(id)?:return@synchronized
  update(id,ContentValues().apply{
   put("title",title);put("body",body);put("tags",tags)
   if(kind in listOf("link","photo")&&existing.title!=title)put("title_source","用户填写")
   put("date",date?:existing.addedDate.ifBlank{existing.date})
   if(kind in listOf("event","journal","photo"))put("occurred_date",date.orEmpty())
   if(kind=="event")put("event_end_date",validateEventEnd(date,eventEnd))
   if(kind=="journal")put("journal_target",validJournalTarget(target))
   if(uri!=null)put("uri",uri)
  })
 }
 private fun validateEventEnd(start:String?,end:String?):String{
  if(end==null)return ""
  val first=LocalDate.parse(requireNotNull(start))
  val last=LocalDate.parse(end)
  require(last>=first){"Event end date must be on or after its start date"}
  return if(last==first)"" else last.toString()
 }
 private fun validJournalTarget(id:Long?):Long?=id?.takeIf{get(it)?.kind in listOf("photo","event")}
 fun journalsFor(id:Long):List<Memory> = readableDatabase.rawQuery("SELECT * FROM memory WHERE deleted_at IS NULL AND kind='journal' AND journal_target=? ORDER BY id DESC",arrayOf(id.toString())).use{rows->buildList{while(rows.moveToNext())add(rows.memory())}}
 fun eventsFor(id:Long):List<Memory> = readableDatabase.rawQuery("SELECT memory.* FROM memory JOIN attachment ON memory.id=attachment.event WHERE memory.deleted_at IS NULL AND attachment.item=? AND memory.kind='event' ORDER BY memory.id DESC",arrayOf(id.toString())).use{rows->buildList{while(rows.moveToNext())add(rows.memory())}}
 fun setEventMembers(event:Long,items:Set<Long>)=synchronized(photoLock){
 try {

  val db=writableDatabase
  if(get(event)?.kind!="event")return@synchronized
  db.beginTransaction()
  try{
   val old=members(event).mapTo(mutableSetOf()){it.id}
   for(id in old-items)detach(event,id)
   for(id in items-old)if(get(id)?.kind in listOf("photo","link","text","journal"))attach(event,id)
   db.setTransactionSuccessful()
  }finally{db.endTransaction()}

 } finally { if (!writableDatabase.inTransaction()) DataChanges.committed() }
}
 fun setEventCover(event:Long,photo:Long?)=synchronized(photoLock){
  if(get(event)?.kind=="event"){
   update(event,ContentValues().apply{put("event_cover",photo?.takeIf{id->members(event).any{it.id==id&&it.kind=="photo"}})})
  }
 }
 fun saveLink(title:String,body:String,uri:String,date:String,titleSource:String):Long=synchronized(photoLock){
  val key=Search.linkKey(uri)
  val existing=readableDatabase.rawQuery("SELECT * FROM memory WHERE deleted_at IS NULL AND kind='link' ORDER BY id DESC",null).use { rows ->
   generateSequence { if(rows.moveToNext()) rows.memory() else null }.firstOrNull { Search.linkKey(it.uri)==key }
  }
  if(existing==null) save("link",title,body,uri,date,titleSource=titleSource)
  else {
   if(body.isNotBlank()&&body!=existing.body&&body !in existing.body.split("\n\n")){
    update(existing.id,ContentValues().apply{put("body",listOf(existing.body,body).filter{it.isNotBlank()}.joinToString("\n\n"))})
   }
   existing.id
  }
 }
 // 将手动导入和相册扫描得到的同源照片归并。
 fun savePhoto(uri:String,key:String,title:String,date:String,fromAlbum:Boolean,verifiedAlias:String="",takenDate:String?=null,onAdded:()->Unit={}):Long?=synchronized(photoLock){
 var notify=true
 try {

  if(fromAlbum&&(excluded(uri)||(key.isNotEmpty()&&excluded(key)))) return@synchronized null
  val matches=readableDatabase.rawQuery("SELECT * FROM memory WHERE kind='photo' AND (uri=? OR manual_uri=? OR album_uri=? OR (photo_key!='' AND photo_key IN (?,?)) OR (album_uri!='' AND album_uri IN (?,?))) ORDER BY automatic,id",arrayOf(uri,uri,uri,key,verifiedAlias,key,verifiedAlias)).use{rows->
   buildList{while(rows.moveToNext())add(rows.memory())}
  }
  if(matches.any { get(it.id)==null }) return@synchronized null
  if(!fromAlbum) for(alias in listOf(uri,key,verifiedAlias).filter { it.isNotBlank() })
   writableDatabase.delete("excluded","uri=?",arrayOf(alias))
  val existing=matches.firstOrNull()
  val manual=if(fromAlbum) existing?.manualUri.orEmpty() else uri
  val album=if(fromAlbum) uri else matches.firstOrNull{it.albumUri.isNotEmpty()}?.albumUri.orEmpty()
  val values=ContentValues().apply{
   put("uri",manual.ifBlank{album});put("manual_uri",manual);put("album_uri",album)
   put("automatic",if(manual.isBlank())1 else 0)
   put("photo_key",key.ifBlank{existing?.photoKey.orEmpty()})
  }
  if(existing==null) {
   values.put("kind","photo");values.put("title",title);values.put("date",date)
   values.put("body","");values.put("tags","")
   values.put("added_date",LocalDate.now().toString());values.put("occurred_date",takenDate.orEmpty())
   writableDatabase.insertOrThrow("memory",null,values).also { onAdded() }
  } else {
   if(existing.occurredDate.isBlank()&&takenDate!=null){values.put("occurred_date",takenDate);values.put("date",takenDate)}
   if(fromAlbum&&existing.titleSource!="用户填写"&&existing.title in listOf("照片","照片 ${existing.date}")){
    values.put("title",title)
   }
   if(existing.uri!=values.getAsString("uri")||(!fromAlbum&&existing.state=="unavailable")) {
    values.put("state","ready")
    if(existing.state=="processing") resetAnalysis(values)
   }
   val duplicates=matches.drop(1)
   if(fromAlbum && duplicates.isEmpty() && existing.uri==values.getAsString("uri") &&
      existing.albumUri==album && existing.manualUri==manual &&
      existing.photoKey==values.getAsString("photo_key") && existing.automatic==manual.isBlank() &&
      !values.containsKey("occurred_date") && (!values.containsKey("title") || existing.title==title)){
     notify=false
     return@synchronized existing.id
   }
   if(duplicates.isEmpty()) update(existing.id,values)
   else mergePhotos(existing,duplicates,values)
   existing.id
  }

 } finally { if (notify && !writableDatabase.inTransaction()) DataChanges.committed() }
}
 fun resolveManualIdentity(id:Long,manualUri:String,key:String){
 try {

  writableDatabase.update("memory",ContentValues().apply{put("photo_key",key)},"id=? AND manual_uri=?",arrayOf(id.toString(),manualUri))

 } finally { if (!writableDatabase.inTransaction()) DataChanges.committed() }
}
 // 合并重复记录时保留关联关系。
 private fun mergeReminder(db:SQLiteDatabase, primary:Long, other:Long):Boolean {
  val extras=MemoryExtras(this)
  val target=ReminderTarget("memory",primary)
  val existing=extras.reminder(target)
  val incoming=extras.reminder(ReminderTarget("memory",other)) ?: return false
  if(existing!=null && (existing.state=="pending" || incoming.state!="pending")) return false
  if(existing!=null) extras.deleteReminder(target)
  db.execSQL("UPDATE memory_reminder SET target_id=? WHERE target_type='memory' AND target_id=?",arrayOf(primary,other))
  return incoming.state=="pending"
 }

 // URI 更新会触发清理，先保存手动选择和手动排除，再按主记录优先的顺序恢复。
 private fun manualGroups(db:SQLiteDatabase, entries:List<Memory>):List<ContentValues> {
  val rows=linkedMapOf<Pair<String,Int>,ContentValues>()
  for(entry in entries) {
   db.rawQuery("SELECT * FROM photo_group_member WHERE item=? AND manual=1",arrayOf(entry.id.toString())).use { c ->
    while(c.moveToNext()){
     val key=c.getString(c.getColumnIndexOrThrow("kind")) to c.getInt(c.getColumnIndexOrThrow("slot"))
     rows.getOrPut(key){ ContentValues().also { android.database.DatabaseUtils.cursorRowToContentValues(c,it) } }
    }
   }
  }
  return rows.values.toList()
 }

 // 合并重复记录时保留关联关系。
 private fun mergePhotos(primary:Memory,duplicates:List<Memory>,values:ContentValues){
  val entries=listOf(primary)+duplicates
  val tags=entries.flatMap{it.tags.split(Regex("[ ,，]+"))}.filter{it.isNotBlank()}.distinct()
  val notes=entries.map{it.body}.filter{it.isNotBlank()}.distinct()
  values.put("tags",tags.joinToString(" "))
  values.put("body",notes.joinToString("\n\n"))
  values.put("hidden",if(entries.any{it.hidden})1 else 0)
  entries.map{it.addedDate}.filter{it.isNotBlank()}.minOrNull()?.let{values.put("added_date",it)}
  val editedTitle=entries.firstOrNull{it.titleSource=="用户填写"}
  if(editedTitle!=null){values.put("title",editedTitle.title);values.put("title_source",editedTitle.titleSource)}
  if(primary.ocr.isBlank())duplicates.firstOrNull{it.ocr.isNotBlank()}?.let{
   values.put("ocr",it.ocr);values.put("ocr_regions",it.ocrRegions);values.put("ocr_state",it.ocrState)
  }
  if(primary.labelsEn.isBlank())duplicates.firstOrNull{it.labelsEn.isNotBlank()}?.let{
   values.put("labels",it.labels);values.put("labels_en",it.labelsEn);values.put("label_state",it.labelState)
  }
  val db=writableDatabase
  var movePending=false
  db.beginTransaction()
  try{
   val groups=manualGroups(db,entries)
   for(duplicate in duplicates){
    if(mergeReminder(db,primary.id,duplicate.id)) movePending=true
    db.execSQL("INSERT OR IGNORE INTO attachment(event,item) SELECT event,? FROM attachment WHERE item=?",arrayOf(primary.id,duplicate.id))
    db.execSQL("UPDATE memory SET journal_target=? WHERE journal_target=?",arrayOf(primary.id,duplicate.id))
    db.execSQL("UPDATE memory SET event_cover=? WHERE event_cover=?",arrayOf(primary.id,duplicate.id))
    db.delete("attachment","item=?",arrayOf(duplicate.id.toString()))
    db.delete("memory","id=?",arrayOf(duplicate.id.toString()))
   }
   update(primary.id,values)
   for(row in groups){
    row.put("item",primary.id)
    db.replaceOrThrow("photo_group_member",null,row)
    db.execSQL("INSERT OR IGNORE INTO photo_group_scan(kind,item) VALUES(?,?)",arrayOf(row.getAsString("kind"),primary.id))
   }
   db.setTransactionSuccessful()
  }finally{db.endTransaction()}
  // 事务回滚时不能排入新任务。旧任务查询不到已删除的目标时自行退出。
  if(movePending) MemoryExtras(this).reminder(ReminderTarget("memory",primary.id))?.let(onReminderMoved)
 }
 fun setPhotoSources(m:Memory,manual:String,album:String,activeUri:String=manual.ifBlank{album}) {
  if(manual.isBlank()&&album.isBlank()){remove(m.id,false);return}
  update(m.id,ContentValues().apply{
   put("manual_uri",manual);put("album_uri",album);put("uri",activeUri)
   put("automatic",if(manual.isBlank())1 else 0)
   if(m.uri!=activeUri&&m.state=="processing"){resetAnalysis(this);put("state","ready")}
  })
 }
 fun markUnavailable(id:Long)=update(id,ContentValues().apply{
  resetAnalysis(this);put("state","unavailable")
 })
 fun clearAnalysis(){
 try {

  writableDatabase.execSQL("UPDATE memory SET ocr='',labels='',labels_en='',ocr_regions='',ocr_state='pending',label_state='pending',state=CASE WHEN state='unavailable' THEN state ELSE 'ready' END WHERE kind='photo'")
  // 只清除基础识别。智能搜索按资料版本独立更新。

 } finally { if (!writableDatabase.inTransaction()) DataChanges.committed() }
}
 fun update(id:Long,v:ContentValues) {
 try {
writableDatabase.update("memory",v,"id=?",arrayOf(id.toString()))
 } finally { if (!writableDatabase.inTransaction()) DataChanges.committed() }
}
 fun remove(id:Long,exclude:Boolean=true)=synchronized(photoLock) {
 try {

  val db=writableDatabase
  db.beginTransaction()
  try {
   record(id)?.takeIf{exclude&&it.kind=="photo"}?.let{photo->
    listOf(photo.uri,photo.albumUri,photo.photoKey).filter{it.isNotBlank()}.distinct().forEach{
     db.execSQL("INSERT OR IGNORE INTO excluded VALUES(?)",arrayOf(it))
    }
   }
   db.delete("memory","id=?",arrayOf(id.toString()))
   db.delete("attachment","event=? OR item=?",arrayOf(id.toString(),id.toString()))
   db.execSQL("UPDATE memory SET journal_target=NULL WHERE journal_target=?",arrayOf(id))
   db.execSQL("UPDATE memory SET event_cover=NULL WHERE event_cover=?",arrayOf(id))
   db.setTransactionSuccessful()
  }finally{db.endTransaction()}

 } finally { if (!writableDatabase.inTransaction()) DataChanges.committed() }
}
 fun excluded(uri:String)=readableDatabase.rawQuery("SELECT 1 FROM excluded WHERE uri=?",arrayOf(uri)).use{it.moveToFirst()}
 fun attach(event:Long,item:Long){
 try {
writableDatabase.execSQL("INSERT OR IGNORE INTO attachment VALUES(?,?)",arrayOf(event,item))
 } finally { if (!writableDatabase.inTransaction()) DataChanges.committed() }
}
 private fun detach(event:Long,item:Long){
  writableDatabase.execSQL("DELETE FROM attachment WHERE event=? AND item=?",arrayOf(event,item))
  writableDatabase.execSQL("UPDATE memory SET event_cover=NULL WHERE id=? AND event_cover=?",arrayOf(event,item))
 }
 fun members(event:Long):List<Memory> = readableDatabase.rawQuery("SELECT item FROM attachment WHERE event=?",arrayOf(event.toString())).use{c->buildList{while(c.moveToNext())get(c.getLong(0))?.let{add(it)}}}
 // 从关联记录出发按主键核对两端，避免两个全量编号集合的组合查找。
 fun attachmentIds():Map<Long,List<Long>> = readableDatabase.rawQuery("""
  SELECT a.event,a.item FROM attachment a
  CROSS JOIN memory e ON e.id=a.event
  CROSS JOIN memory m ON m.id=a.item
  WHERE e.deleted_at IS NULL AND m.deleted_at IS NULL
  UNION
  SELECT target.id,journal.id FROM memory journal
  CROSS JOIN memory target ON target.id=journal.journal_target
  WHERE journal.deleted_at IS NULL AND target.deleted_at IS NULL
    AND journal.kind='journal' AND target.kind='event'
 """,null).use{rows->
  val ids=mutableMapOf<Long,MutableList<Long>>()
  while(rows.moveToNext())ids.getOrPut(rows.getLong(0)){mutableListOf()}.add(rows.getLong(1))
  ids
 }
 fun usesManualUri(uri:String):Boolean=readableDatabase.rawQuery("SELECT 1 FROM memory WHERE manual_uri=? LIMIT 1",arrayOf(uri)).use{it.moveToFirst()}
 fun manualUriForIdentity(key:String):String?=readableDatabase.rawQuery("SELECT manual_uri FROM memory WHERE photo_key=? AND manual_uri!='' LIMIT 1",arrayOf(key)).use{if(it.moveToFirst())it.getString(0) else null}
 fun clear(){
 try {

  val db=writableDatabase
  db.beginTransaction()
  try{
   for(table in listOf("attachment","memory","excluded","theme_event","memory_theme","memory_reminder","photo_group_member","photo_group_scan","photo_group")) db.delete(table,null,null)
   db.setTransactionSuccessful()
  }finally{db.endTransaction()}

 } finally { if (!writableDatabase.inTransaction()) DataChanges.committed() }
}
 fun localizeLabels()=synchronized(photoLock){
  all().filter{it.labelsEn.isNotBlank()&&it.state!="unavailable"}.forEach{m->
   val localized=LabelTranslator.localizeLine(m.labelsEn)
   if(m.labels!=localized)update(m.id,ContentValues().apply{put("labels",localized)})
  }
 }
 fun normalize(s:String) = SearchTextRules.normalize(s)
 companion object {
  val photoLock=Any()
  fun resetAnalysis(values:ContentValues) {
   for(column in listOf("ocr","labels","labels_en","ocr_regions")) values.put(column,"")
   values.put("ocr_state","pending")
   values.put("label_state","pending")
  }
 }
 fun searchTerms(token:String) = SearchTextRules.searchTerms(token)
}
