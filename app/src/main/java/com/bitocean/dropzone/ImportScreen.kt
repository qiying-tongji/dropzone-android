// 处理手动导入和系统分享。
package com.bitocean.dropzone

import android.app.*
import android.content.*
import android.content.res.ColorStateList
import android.graphics.*
import android.net.Uri
import android.os.*
import android.provider.MediaStore
import android.view.*
import android.widget.*
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import java.time.LocalDate

internal fun MainActivity.importPage(){frame("添加资料",true,false); pageRefresh={importPage()};if(importProgress.isNotEmpty())txt(content,importProgress,13,false,muted);txt(content,getString(R.string.import_screen_text_001),13,false,muted);gap(content,14);if(!photos.autoAdd())importChoice(R.drawable.ic_add,getString(R.string.import_screen_text_002),getString(R.string.import_screen_text_003)){pick()};importChoice(R.drawable.ic_camera,getString(R.string.import_screen_text_004),if(photos.autoAdd())"拍摄后自动加入相册" else getString(R.string.import_screen_text_005)){openCamera()};importChoice(R.drawable.ic_link,getString(R.string.import_screen_text_006),getString(R.string.import_screen_text_007)){edit("link")};importChoice(R.drawable.ic_write_note,getString(R.string.import_screen_text_008),getString(R.string.import_screen_text_009)){edit("text")};subtle(content,getString(R.string.import_screen_text_010)){shareHelp()};section(getString(R.string.import_screen_text_011));val rs=visibleItems().filter{it.kind !in listOf("event","journal")}.take(6);if(rs.isEmpty())txt(content,getString(R.string.import_screen_text_012),13,false,muted);rs.forEach{processingRow(it)};gap(content,8);primary(content,getString(R.string.import_screen_text_013)){openLibrary()}}
private fun MainActivity.importChoice(res:Int,title:String,sub:String,click:()->Unit){val b=row(content).apply{setPadding(dp(14),dp(14),dp(14),dp(14));background=shape(if(title.startsWith(getString(R.string.import_screen_text_014)))pale else Color.WHITE,14,line);layoutParams=LinearLayout.LayoutParams(-1,-2).apply{setMargins(0,dp(5),0,dp(5))};setOnClickListener{click()}};val holder=FrameLayout(this).apply{background=shape(pale,25);layoutParams=LinearLayout.LayoutParams(dp(50),dp(50))};b.addView(holder);ImageView(this).apply{setImageResource(res);imageTintList=ColorStateList.valueOf(navy);setPadding(dp(13),dp(13),dp(13),dp(13));holder.addView(this,FrameLayout.LayoutParams(-1,-1))};val info=col(b).apply{setPadding(dp(13),0,0,0);layoutParams=LinearLayout.LayoutParams(0,-2,1f)};txt(info,title,14,true);gap(info,6);txt(info,sub,11,false,muted)}
private fun MainActivity.processingRow(m:Memory){
    val bar=row(content).apply {
        setPadding(0,dp(10),0,dp(10))
        setOnClickListener { detail(m.id,back={importPage()}) }
    }
    if(m.kind=="photo" && photos.accessible(m))thumbnail(bar,m,60,60,8)
    val info=col(bar).apply {
        setPadding(dp(12),0,dp(6),0)
        layoutParams=LinearLayout.LayoutParams(0,-2,1f)
    }
    txt(info,photoTitle(m),15,true).maxLines=1
    txt(info,when(m.state){
        "processing" -> "正在整理…"
        "partial","failed" -> "已保存，部分内容暂时搜不到"
        "unavailable" -> "请重新选择照片"
        else -> m.date
    },13,false,muted)
    if(m.state in listOf("failed","partial"))subtle(bar,"重试"){consentOcr{ocr(m.id)}}
}

internal fun MainActivity.pick(){photoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))}

// 区分分享内容类型，按对应的导入流程处理。
internal fun MainActivity.receive(intent:Intent){
  if(intent.action==ReminderWorker.OPEN_ACTION){
   val segments=intent.data?.pathSegments.orEmpty()
   val target=uiExtras.reminders().firstOrNull{it.target.kind==segments.getOrNull(0)&&it.target.id.toString()==segments.getOrNull(1)}?.target
   if(target!=null)openReminderTarget(target){reminderList()} else toast(getString(R.string.import_screen_text_026))
   return
  }
  if(intent.action !in listOf(Intent.ACTION_SEND,Intent.ACTION_SEND_MULTIPLE))return
  val text=intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString().orEmpty()
  if(text.isNotBlank()){
   val subject=intent.getStringExtra(Intent.EXTRA_SUBJECT)
   performData({ importRepository.saveSharedText(text,subject) })
  }
  if(intent.type?.startsWith("image/",ignoreCase=true)==true){
   @Suppress("DEPRECATION")
   val extra=if(intent.action==Intent.ACTION_SEND_MULTIPLE)intent.getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM).orEmpty()
    else listOfNotNull(intent.getParcelableExtra<Uri>(Intent.EXTRA_STREAM))
   val clip=intent.clipData?.let{data->(0 until data.itemCount).mapNotNull{data.getItemAt(it).uri}}.orEmpty()
   val images=(clip+extra).distinct()
   if(images.isEmpty())toast(getString(R.string.import_screen_text_027)) else { importPhotos(images,true); importPage(); return }
  }
  home()
 }
internal fun MainActivity.importPhotos(uris:List<Uri>,fromShare:Boolean){
  val cycle=prefs.getLong("library_cycle",0)
  val chosen=uris.distinct()
  importProgress=getString(R.string.import_screen_text_028, chosen.size)
  if(screen=="添加资料")importPage()
  worker.execute {
   val result=importRepository.importPhotos(chosen,fromShare,cycle)
   runOnUiThread {
    if(!alive)return@runOnUiThread
    if(result.cancelled||prefs.getLong("library_cycle",0)!=cycle) {
     importProgress=getString(R.string.import_cancelled)
     return@runOnUiThread
    }
    importProgress=if(result.failed==0)getString(R.string.import_screen_text_029,result.saved)
     else getString(R.string.import_screen_text_030,result.saved,result.failed)
    if(screen=="添加资料")importPage() else toast(importProgress)
    if(result.deleted.isNotEmpty()) {
     val keys=result.deleted.distinct()
     importProgress="已登记 "+result.saved+" 张，最近删除中有 "+keys.size+" 张"
     binLoadForImport(keys)
    }
   }
  }
}

// 打开系统相机，拍摄后仍需用户选择照片。
private fun MainActivity.openCamera(){runCatching{startActivity(Intent(MediaStore.ACTION_IMAGE_CAPTURE))}.onFailure{toast(getString(R.string.import_screen_text_031))}}
private fun MainActivity.shareHelp(){AlertDialog.Builder(this).setTitle(getString(R.string.import_screen_text_032)).setMessage(getString(R.string.import_screen_text_033)).setPositiveButton(getString(R.string.import_screen_text_034),null).show()}
