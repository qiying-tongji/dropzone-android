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

internal fun MainActivity.consentOcr(click:()->Unit){if(prefs.getBoolean("ocr",false)){click();return};AlertDialog.Builder(this).setTitle("开启本地照片识别").setMessage("DropZone 会在设备上识别照片中的文字、物体和场景，并保存为可搜索索引。照片不会上传到云端模型。").setNegativeButton("暂不开启",null).setPositiveButton("开启"){_,_->prefs.edit().putBoolean("ocr",true).apply();click()}.show()}
internal fun MainActivity.ocr(id:Long){if(db.get(id)==null||!prefs.getBoolean("ocr",false))return;OcrWorker.enqueue(this,id,prefs.getLong("epoch",0))}

internal fun MainActivity.enableAlbum(){
  AlertDialog.Builder(this).setTitle("索引整个相册？")
   .setMessage("会登记所有可访问的本机图片，包括敏感截图。只保存原图引用和搜索索引，可以随时关闭。")
   .setNegativeButton("取消",null).setPositiveButton("确认开启"){_,_->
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
  photos.disableAlbum()
  albumProgress=""
  toast("已关闭全相册索引")
  settings()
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
  albumProgress="正在检查相册…"
  if(screen=="设置与隐私")settings()
  worker.execute{
   val result=runCatching{photos.scan(forceFull,{count->
    runOnUiThread{
     if(alive&&photos.albumActive()){
      albumProgress="已检查 $count 张照片"
      if(screen=="设置与隐私")settings()
     }
    }
   },::queuePending)}
   runOnUiThread{
    albumScanning=false
    if(!alive||!photos.albumActive())return@runOnUiThread
    if(rescanRequested){rescanRequested=false;scan(true);return@runOnUiThread}
    albumProgress=result.fold({"已检查 $it 张照片"},{"扫描未完成，可重新刷新"})
    when(screen){
     "设置与隐私"->settings()
     "已保存"->saved()
     "DropZone"->if(result.getOrDefault(0)>0)home()
    }
   }
  }
 }
internal fun MainActivity.reconcile(){
  val albumRevoked=prefs.getBoolean("album",false)&&!photos.fullPermission()
  if(albumRevoked)photos.disableAlbum()
  worker.execute{
   val changed=photos.reconcile(::queuePending)||albumRevoked
   runOnUiThread{
    if(!alive)return@runOnUiThread
    if(changed&&refreshReviewPage!=null)refreshReviewPage?.invoke()
    else if(changed){
     val photo=shownPhoto
     if(photo!=null){
      val back=currentBack?:{render()}
      if(db.get(photo)==null)back() else detail(photo,back=back)
     }else when(screen){
      "设置与隐私"->settings()
      "导入与处理"->importPage()
      "DropZone","记忆搜索","合集","已保存"->render()
      "记忆详情"->render()
     }
    }
    if(screen=="DropZone"&&homeDate!=LocalDate.now())home()
    if(photos.albumActive())scan(false)
   }
  }
 }

internal fun MainActivity.disableOcr(){
  synchronized(Store.photoLock){
   prefs.edit().putBoolean("ocr",false).putLong("epoch",prefs.getLong("epoch",0)+1).apply()
   WorkManager.getInstance(this).cancelAllWorkByTag("ocr")
   db.writableDatabase.execSQL("UPDATE memory SET state='ready' WHERE kind='photo' AND state='processing'")
  }
  toast("已停止新的照片识别");settings()
 }
internal fun MainActivity.clearOcr(){
  synchronized(Store.photoLock){
   visualSearch.clear()
   prefs.edit().putLong("epoch",prefs.getLong("epoch",0)+1).apply()
   WorkManager.getInstance(this).cancelAllWorkByTag("ocr")
   db.clearAnalysis()
  }
  toast("已清除识别结果")
 }
internal fun MainActivity.confirmRemove(m:Memory){
  AlertDialog.Builder(this).setTitle("移除这条记忆？")
   .setMessage("会删除 DropZone 中的引用和识别结果，不会删除系统相册中的原图。")
   .setNegativeButton("取消",null).setPositiveButton("移除"){_,_->
    synchronized(Store.photoLock){
     val uri=db.get(m.id)?.manualUri.orEmpty()
     db.remove(m.id)
     ReminderWorker.cancel(this,ReminderTarget("memory",m.id))
     WorkManager.getInstance(this).cancelUniqueWork("ocr-${m.id}")
     photos.releaseUnused(uri)
    }
    render()
   }.show()
 }
// 清空资料前要求用户再次确认。
internal fun MainActivity.confirmClear(){
  AlertDialog.Builder(this).setTitle("清空资料库？")
   .setMessage("会删除所有条目、日记、事件和识别结果。系统照片不会被删除。")
   .setNegativeButton("取消",null).setPositiveButton("清空"){_,_->
    synchronized(Store.photoLock){
     visualSearch.clear()
     val grants=db.all().map{it.manualUri}.filter{it.isNotBlank()}.distinct()
     photos.disableAlbum()
     prefs.edit().putLong("epoch",prefs.getLong("epoch",0)+1)
      .putLong("library_cycle",prefs.getLong("library_cycle",0)+1).apply()
     WorkManager.getInstance(this).cancelAllWorkByTag("ocr")
     ReminderWorker.cancelAll(this,extras.reminders())
     PhotoGroupingWorker.setEnabled(this,extras,PhotoGroupingWorker.FACE,false)
     PhotoGroupingWorker.setEnabled(this,extras,PhotoGroupingWorker.PLACE,false)
     db.clear()
     grants.forEach(photos::releaseUnused)
    }
    home()
   }.show()
 }

internal fun MainActivity.schedulePhotoGrouping() {
  for (kind in listOf(PhotoGroupingWorker.PLACE,PhotoGroupingWorker.FACE)) PhotoGroupingWorker.enqueue(this,kind)
 }
