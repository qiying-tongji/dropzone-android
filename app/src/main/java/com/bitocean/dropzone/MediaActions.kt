// 协调相册权限、识别任务和删除确认。
package com.bitocean.dropzone

import android.app.*
import android.content.*
import android.graphics.*
import android.os.*
import android.view.*
import android.widget.*
import androidx.work.WorkManager
import java.time.LocalDate

internal fun MainActivity.consentOcr(click:()->Unit){if(prefs.getBoolean("ocr",false)){click();return};AlertDialog.Builder(this).setTitle(getString(R.string.media_actions_text_001)).setMessage(getString(R.string.media_actions_text_002)).setNegativeButton(getString(R.string.media_actions_text_003),null).setPositiveButton(getString(R.string.media_actions_text_004)){_,_->prefs.edit().putBoolean("ocr",true).apply();click()}.show()}
internal fun MainActivity.ocr(id:Long){worker.execute { if(db.get(id)!=null&&prefs.getBoolean("ocr",false)) OcrWorker.enqueue(applicationContext,id,prefs.getLong("epoch",0)) }}

internal fun MainActivity.enableAlbum(){
  AlertDialog.Builder(this).setTitle(getString(R.string.media_actions_text_005))
   .setMessage(getString(R.string.media_actions_text_006))
   .setNegativeButton(getString(R.string.detail_screen_text_020),null).setPositiveButton(getString(R.string.media_actions_text_007)){_,_->
    if(photos.fullPermission())startAlbum()
    else albumPermission.launch(when {
        Build.VERSION.SDK_INT >= 34 -> arrayOf("android.permission.READ_MEDIA_IMAGES", "android.permission.READ_MEDIA_VISUAL_USER_SELECTED")
        Build.VERSION.SDK_INT >= 33 -> arrayOf("android.permission.READ_MEDIA_IMAGES")
        else -> arrayOf("android.permission.READ_EXTERNAL_STORAGE")
    })
   }.show()
 }
internal fun MainActivity.startAlbum(){
  prefs.edit().putBoolean("album",true).apply()
  scan(true)
 }
internal fun MainActivity.disableAlbum(){
  performData({
   val grants=photos.manualGrants()
   val albumOnly=db.records(true).filter { it.albumUri.isNotBlank() && it.manualUri !in grants }
   val removed=TrashBin(db).list().filter { !it.key.theme }.mapTo(hashSetOf()){it.key.id}
   val organized=db.attachmentIds().values.flatten().toSet()
   Triple(albumOnly.size,albumOnly.count { it.id in removed },albumOnly.count { it.id in organized || it.body.isNotBlank() || it.tags.isNotBlank() || it.titleSource=="用户填写" })
  }) { (count,deleted,edited) ->
   AlertDialog.Builder(this).setTitle("关闭相册索引？")
    .setMessage("将清除仅靠相册授权的 $count 条记录及其识别结果，其中 $deleted 条在最近删除中，检测到 $edited 条有整理标记。此操作无法撤销。系统原图和独立授权的照片会保留。")
    .setNeutralButton("先手选保留"){_,_->pick()}
    .setNegativeButton("取消",null)
    .setPositiveButton("确认关闭"){_,_->
     performData({ photos.disableAlbum() }) {
      albumProgress=""; toast(getString(R.string.media_actions_text_008)); settings()
     }
    }.show()
  }
 }
// 为待处理的照片补排识别任务。
internal fun MainActivity.queuePending(id:Long){
  val photo=db.get(id)?:return
  if(photo.ocrState=="pending"||photo.labelState=="pending")ocr(id)
 }
internal fun MainActivity.scan(forceFull:Boolean){
  if(!photos.albumActive())return
  if(albumScanning){if(forceFull)rescanRequested=true;return}
  albumScanning=true
  albumProgress=getString(R.string.media_actions_text_009)
  if(screen=="设置与隐私")settings()
  worker.execute{
   val result=runCatching{photos.scan(forceFull,{count->
    runOnUiThread{
     if(alive&&photos.albumActive()){
      albumProgress=getString(R.string.media_actions_text_010, count)
      if(screen=="设置与隐私")settings()
     }
    }
   },::queuePending)}
   runOnUiThread{
    albumScanning=false
    if(!alive||!photos.albumActive())return@runOnUiThread
    if(rescanRequested){rescanRequested=false;scan(true);return@runOnUiThread}
    albumProgress=result.fold({getString(R.string.media_actions_text_010, it)},{getString(R.string.media_actions_text_011)})
    when(screen){
     "设置与隐私"->settings()
     "已保存"->saved()
     "DropZone"->if(result.getOrDefault(0)>0)home()
    }
   }
  }
 }
internal fun MainActivity.reconcile(){
  worker.execute{
   TrashBin(db).expire()
   val albumRevoked=photos.disableIfRevoked()
   val changed=photos.reconcile(::queuePending)||albumRevoked
   runOnUiThread{
    if(!alive)return@runOnUiThread
    if(changed) DataChanges.committed()
    if(screen=="DropZone"&&homeDate!=LocalDate.now())home()
    if(photos.albumActive())scan(false)
   }
  }
 }

internal fun MainActivity.disableOcr(){
  performData({ synchronized(Store.photoLock){
   prefs.edit().putBoolean("ocr",false).putLong("epoch",prefs.getLong("epoch",0)+1).apply()
   WorkManager.getInstance(this).cancelAllWorkByTag("ocr")
   db.writableDatabase.execSQL("UPDATE memory SET state='ready' WHERE kind='photo' AND state='processing'")
  } }) { toast(getString(R.string.media_actions_text_012));settings() }
 }
internal fun MainActivity.clearOcr(){
  localAi.setEnabled(false)
  performData({ synchronized(Store.photoLock){
   visualSearch.clear()
   prefs.edit().putLong("epoch",prefs.getLong("epoch",0)+1).apply()
   WorkManager.getInstance(this).cancelAllWorkByTag("ocr")
   db.clearAnalysis()
  } }) { toast(getString(R.string.media_actions_text_013)) }
 }
internal fun MainActivity.confirmRemove(m:Memory){
  AlertDialog.Builder(this).setTitle(getString(R.string.media_actions_text_014))
   .setMessage(getString(R.string.media_actions_text_015))
   .setNegativeButton(getString(R.string.detail_screen_text_020),null).setPositiveButton(getString(R.string.media_actions_text_016)){_,_->
    performData({ SqliteItemRepository(applicationContext,db,photos).remove(m.id) }) { render() }
   }.show()
 }
// 清空资料前要求用户再次确认。
internal fun MainActivity.confirmClear(){
  AlertDialog.Builder(this).setTitle(getString(R.string.media_actions_text_017))
   .setMessage(getString(R.string.media_actions_text_018))
   .setNegativeButton(getString(R.string.detail_screen_text_020),null).setPositiveButton(getString(R.string.media_actions_text_019)){_,_->
    localAi.setEnabled(false)
    performData({ synchronized(Store.photoLock){
     visualSearch.clear()
     val grants=db.records(true).map{it.manualUri}.filter{it.isNotBlank()}.distinct()
     photos.disableAlbum()
     prefs.edit().putLong("epoch",prefs.getLong("epoch",0)+1)
      .putLong("library_cycle",prefs.getLong("library_cycle",0)+1).apply()
     WorkManager.getInstance(this).cancelAllWorkByTag("ocr")
     ReminderWorker.cancelAll(this,extras.reminders())
     photoGroupRepository.setEnabled(PhotoGroupingWorker.FACE,false)
     photoGroupRepository.setEnabled(PhotoGroupingWorker.PLACE,false)
     db.clear()
     grants.forEach(photos::releaseUnused)
    } }) { home() }
   }.show()
 }

internal fun MainActivity.schedulePhotoGrouping() {
  for (kind in listOf(PhotoGroupingWorker.PLACE,PhotoGroupingWorker.FACE)) photoGroupRepository.scheduleIfEnabled(kind)
 }
