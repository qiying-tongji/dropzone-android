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

internal fun MainActivity.importPage(){frame("导入与处理",true,false); pageRefresh={importPage()};if(importProgress.isNotEmpty())txt(content,importProgress,13,false,muted);txt(content,getString(R.string.import_screen_text_001),13,false,muted);gap(content,14);importChoice(R.drawable.ic_add,getString(R.string.import_screen_text_002),getString(R.string.import_screen_text_003)){pick()};importChoice(R.drawable.ic_camera,getString(R.string.import_screen_text_004),getString(R.string.import_screen_text_005)){openCamera()};importChoice(R.drawable.ic_link,getString(R.string.import_screen_text_006),getString(R.string.import_screen_text_007)){edit("link")};importChoice(R.drawable.ic_note,getString(R.string.import_screen_text_008),getString(R.string.import_screen_text_009)){edit("text")};subtle(content,getString(R.string.import_screen_text_010)){shareHelp()};section(getString(R.string.import_screen_text_011));val rs=visibleItems().filter{it.kind !in listOf("event","journal")}.take(6);if(rs.isEmpty())txt(content,getString(R.string.import_screen_text_012),13,false,muted);rs.forEach{processingRow(it)};gap(content,8);primary(content,getString(R.string.import_screen_text_013)){tab="已保存";saved()}}
private fun MainActivity.importChoice(res:Int,title:String,sub:String,click:()->Unit){val b=row(content).apply{setPadding(dp(14),dp(14),dp(14),dp(14));background=shape(if(title.startsWith(getString(R.string.import_screen_text_014)))pale else Color.WHITE,14,line);layoutParams=LinearLayout.LayoutParams(-1,-2).apply{setMargins(0,dp(5),0,dp(5))};setOnClickListener{click()}};val holder=FrameLayout(this).apply{background=shape(pale,25);layoutParams=LinearLayout.LayoutParams(dp(50),dp(50))};b.addView(holder);ImageView(this).apply{setImageResource(res);imageTintList=ColorStateList.valueOf(navy);setPadding(dp(13),dp(13),dp(13),dp(13));holder.addView(this,FrameLayout.LayoutParams(-1,-1))};val info=col(b).apply{setPadding(dp(13),0,0,0);layoutParams=LinearLayout.LayoutParams(0,-2,1f)};txt(info,title,14,true);gap(info,6);txt(info,sub,11,false,muted)}
private fun MainActivity.processingRow(m:Memory){val r=row(content).apply{setPadding(0,dp(11),0,dp(11));setOnClickListener{detail(m.id,back={importPage()})}};icon(r,kindRes(m.kind),25,navy).apply{setPadding(dp(15),dp(15),dp(15),dp(15));background=shape(pale,9);layoutParams=LinearLayout.LayoutParams(dp(58),dp(58))};val info=col(r).apply{setPadding(dp(12),0,0,0);layoutParams=LinearLayout.LayoutParams(0,-2,1f)};txt(info,m.title,14,true);gap(info,4);val status=when(m.state){"processing"->getString(R.string.import_screen_text_015);"partial"->getString(R.string.import_screen_text_016);"failed"->getString(R.string.import_screen_text_017);"unavailable"->getString(R.string.import_screen_text_018);else->getString(R.string.import_screen_text_019)};txt(info,status,12,true,when(m.state){"failed","unavailable"->red;"processing"->getColor(R.color.warning);else->green});txt(info,when(m.state){"processing"->getString(R.string.import_screen_text_020);"partial"->getString(R.string.import_screen_text_021);"failed"->getString(R.string.import_screen_text_022);"unavailable"->getString(R.string.import_screen_text_023);else->getString(R.string.import_screen_text_024)},11,false,muted);if(m.state in listOf("failed","partial"))subtle(r,getString(R.string.import_screen_text_025)){consentOcr{ocr(m.id)}};content.addView(View(this).apply{setBackgroundColor(line)},LinearLayout.LayoutParams(-1,dp(1)))}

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
  if(intent.type?.startsWith("image/")==true){
   @Suppress("DEPRECATION")
   val extra=if(intent.action==Intent.ACTION_SEND_MULTIPLE)intent.getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM).orEmpty()
    else listOfNotNull(intent.getParcelableExtra<Uri>(Intent.EXTRA_STREAM))
   val clip=intent.clipData?.let{data->(0 until data.itemCount).mapNotNull{data.getItemAt(it).uri}}.orEmpty()
   val images=(clip+extra).distinct()
   if(images.isEmpty())toast(getString(R.string.import_screen_text_027)) else importPhotos(images,true)
  }
  home()
 }
internal fun MainActivity.importPhotos(uris:List<Uri>,fromShare:Boolean){
  val cycle=prefs.getLong("library_cycle",0)
  val chosen=uris.distinct()
  importProgress=getString(R.string.import_screen_text_028, chosen.size)
  if(screen=="导入与处理")importPage()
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
    if(!fromShare||screen=="导入与处理")importPage() else toast(importProgress)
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
