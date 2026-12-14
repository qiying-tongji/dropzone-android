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

internal fun MainActivity.importPage(){frame("导入与处理",true,false);if(importProgress.isNotEmpty())txt(content,importProgress,13,false,muted);txt(content,"先保存，识别可以稍后完成。",13,false,muted);gap(content,14);importChoice(R.drawable.ic_add,"添加照片或截图","从系统照片库选择，可一次添加多张"){pick()};importChoice(R.drawable.ic_camera,"拍照","拍摄后从相册选择保存"){openCamera()};importChoice(R.drawable.ic_link,"保存公开链接","粘贴或从其他应用分享网址"){edit("link")};importChoice(R.drawable.ic_note,"保存一段文字","记下当时的想法或线索"){edit("text")};subtle(content,"如何从其他应用分享？"){shareHelp()};section("最近导入");val rs=visibleItems().filter{it.kind !in listOf("event","journal")}.take(6);if(rs.isEmpty())txt(content,"还没有导入记录。",13,false,muted);rs.forEach{processingRow(it)};gap(content,8);primary(content,"查看所有已保存内容"){tab="已保存";saved()}}
private fun MainActivity.importChoice(res:Int,title:String,sub:String,click:()->Unit){val b=row(content).apply{setPadding(dp(14),dp(14),dp(14),dp(14));background=shape(if(title.startsWith("添加"))pale else Color.WHITE,14,line);layoutParams=LinearLayout.LayoutParams(-1,-2).apply{setMargins(0,dp(5),0,dp(5))};setOnClickListener{click()}};val holder=FrameLayout(this).apply{background=shape(pale,25);layoutParams=LinearLayout.LayoutParams(dp(50),dp(50))};b.addView(holder);ImageView(this).apply{setImageResource(res);imageTintList=ColorStateList.valueOf(navy);setPadding(dp(13),dp(13),dp(13),dp(13));holder.addView(this,FrameLayout.LayoutParams(-1,-1))};val info=col(b).apply{setPadding(dp(13),0,0,0);layoutParams=LinearLayout.LayoutParams(0,-2,1f)};txt(info,title,14,true);gap(info,6);txt(info,sub,11,false,muted)}
private fun MainActivity.processingRow(m:Memory){val r=row(content).apply{setPadding(0,dp(11),0,dp(11));setOnClickListener{detail(m.id,back={importPage()})}};icon(r,kindRes(m.kind),25,navy).apply{setPadding(dp(15),dp(15),dp(15),dp(15));background=shape(pale,9);layoutParams=LinearLayout.LayoutParams(dp(58),dp(58))};val info=col(r).apply{setPadding(dp(12),0,0,0);layoutParams=LinearLayout.LayoutParams(0,-2,1f)};txt(info,m.title,14,true);gap(info,4);val status=when(m.state){"processing"->"正在识别";"partial"->"部分可搜索";"failed"->"需要重试";"unavailable"->"原件不可用";else->"已就绪"};txt(info,status,12,true,when(m.state){"failed","unavailable"->red;"processing"->Color.rgb(218,137,35);else->green});txt(info,when(m.state){"processing"->"正在识别文字与画面";"partial"->"文字或画面有一项未完成";"failed"->"识别未完成，原件仍保留";"unavailable"->"需要重新选择原照片";else->"已经可以搜索"},11,false,muted);if(m.state in listOf("failed","partial"))subtle(r,"重试"){consentOcr{ocr(m.id)}};content.addView(View(this).apply{setBackgroundColor(line)},LinearLayout.LayoutParams(-1,dp(1)))}

internal fun MainActivity.pick(){photoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))}

// 区分分享内容类型，按对应的导入流程处理。
internal fun MainActivity.receive(intent:Intent){
  if(intent.action==ReminderWorker.OPEN_ACTION){
   val segments=intent.data?.pathSegments.orEmpty()
   val target=extras.reminders().firstOrNull{it.target.kind==segments.getOrNull(0)&&it.target.id.toString()==segments.getOrNull(1)}?.target
   if(target!=null)openReminderTarget(target){reminderList()} else toast("提醒已取消或资料已移除")
   return
  }
  if(intent.action !in listOf(Intent.ACTION_SEND,Intent.ACTION_SEND_MULTIPLE))return
  val text=intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString().orEmpty()
  if(text.isNotBlank()){
   val url=Regex("https?://[^\\s<>]+",RegexOption.IGNORE_CASE).find(text)?.value
   val key=url?.let{Search.linkKey(it)}
   val subject=intent.getStringExtra(Intent.EXTRA_SUBJECT)?.takeIf{it.isNotBlank()}
   if(url!=null&&key!=null){
    db.saveLink(subject?:Uri.parse(url).host.orEmpty(),text,url,LocalDate.now().toString(),if(subject==null)"网址域名" else "分享时提供")
   }else db.save("text",subject?:text.take(50),text)
  }
  if(intent.type?.startsWith("image/")==true){
   @Suppress("DEPRECATION")
   val extra=if(intent.action==Intent.ACTION_SEND_MULTIPLE)intent.getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM).orEmpty()
    else listOfNotNull(intent.getParcelableExtra<Uri>(Intent.EXTRA_STREAM))
   val clip=intent.clipData?.let{data->(0 until data.itemCount).mapNotNull{data.getItemAt(it).uri}}.orEmpty()
   val images=(clip+extra).distinct()
   if(images.isEmpty())toast("请从系统照片库重新选择分享的照片") else importPhotos(images,true)
  }
  home()
 }
internal fun MainActivity.importPhotos(uris:List<Uri>,fromShare:Boolean){
  val cycle=prefs.getLong("library_cycle",0)
  importProgress="正在登记 ${uris.size} 张照片…"
  if(screen=="导入与处理")importPage()
  worker.execute{
   var saved=0
   for(uri in uris.distinct()){
    val id=synchronized(Store.photoLock){
     if(prefs.getLong("library_cycle",0)!=cycle)return@execute
     runCatching{photos.addManual(uri,fromShare)}.getOrNull()
    }?:continue
    saved++
    queuePending(id)
   }
   runOnUiThread{
    if(!alive)return@runOnUiThread
    val failures=uris.size-saved
    importProgress=if(failures==0)"已登记 $saved 张照片" else "已登记 $saved 张，$failures 张需从照片库重选"
    if(!fromShare||screen=="导入与处理")importPage() else toast(importProgress)
   }
  }
 }

// 打开系统相机，拍摄后仍需用户选择照片。
private fun MainActivity.openCamera(){runCatching{startActivity(Intent(MediaStore.ACTION_IMAGE_CAPTURE))}.onFailure{toast("没有可用的相机应用")}}
private fun MainActivity.shareHelp(){AlertDialog.Builder(this).setTitle("从其他应用保存").setMessage("在浏览器、相册或聊天中点“分享”，然后选择 DropZone。链接和文字会立即保存。照片若只有临时读取权限，会提示从系统照片库重选。").setPositiveButton("知道了",null).show()}
