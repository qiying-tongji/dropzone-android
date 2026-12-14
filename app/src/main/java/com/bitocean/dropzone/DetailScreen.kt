// 展示资料详情及关联内容。
package com.bitocean.dropzone

import android.app.*
import android.content.*
import android.content.res.ColorStateList
import android.graphics.*
import android.net.Uri
import android.os.*
import android.view.*
import android.widget.*

internal fun MainActivity.detail(id:Long,evidence:String?=null,back:()->Unit={render()},focusRelations:Boolean=false){
  val m=db.get(id)?:return
  if(!photos.accessible(m,includeUnavailable=true)){toast("原图授权已失效");back();return}
  if(m.kind=="photo"&&m.state!="unavailable"&&!photos.readable(Uri.parse(m.uri))){
   synchronized(Store.photoLock){if(db.get(id)?.uri==m.uri)db.markUnavailable(id)}
   detail(id,back=back)
   return
  }
  val scroll=frame("记忆详情",back=true,nav=false,backAction=back)
  if(m.kind=="photo")shownPhoto=id
  val hero=FrameLayout(this).apply{background=shape(pale,20);layoutParams=LinearLayout.LayoutParams(-1,dp(215))}
  content.addView(hero)
  val cover=if(m.kind=="photo")m.takeIf{it.state!="unavailable"} else coverOf(m)
  if(cover!=null){
   val image=ImageView(this).apply{scaleType=ImageView.ScaleType.CENTER_CROP}
   hero.addView(image,FrameLayout.LayoutParams(-1,-1));loadImage(image,cover.uri)
  }else ImageView(this).apply{setImageResource(kindRes(m.kind));imageTintList=ColorStateList.valueOf(navy);setPadding(dp(78),dp(78),dp(78),dp(78));hero.addView(this,FrameLayout.LayoutParams(-1,-1))}
  gap(content,14);txt(content,m.title,20,true);gap(content,7);txt(content,displayDates(m)+" · "+sourceName(m),12,false,muted);gap(content,12)
  val tags=row(content);m.tags.split(Regex("[ ,，]+")).filter{it.isNotBlank()}.take(4).forEach{chip(tags,it)};if(m.tags.isBlank())chip(tags,kindName(m.kind))
  if(m.kind!="event"){gap(content,9);subtle(content,if(isUnsorted(m))"整理到合集" else "修改所属合集"){organize(m,back)}}
  if(evidence!=null&&m.state!="unavailable"){val match=card(content,14).apply{background=shape(pale,12)};txt(match,"✦  为什么匹配这次搜索",14,true);gap(match,8);txt(match,evidence,12,false,blue)}
  if(m.body.isNotBlank()){section(if(m.kind=="journal")"日记" else "保存的文字");val block=card(content,14).apply{background=shape(Color.WHITE,10,line)};txt(block,m.body,13,false,Color.rgb(63,88,124))}
  if(m.kind=="photo"){
   section("图像识别标签")
   val labelBlock=card(content,14).apply{background=shape(pale,10)}
   txt(labelBlock,if(m.state=="unavailable")"原图不可用，识别内容已隐藏" else m.labels.ifBlank{analysisStatus(m.labelState,"高置信度标签")},13,false,Color.rgb(63,88,124))
   section("识别出的文字")
   val textBlock=card(content,14).apply{background=shape(Color.WHITE,10,line)}
   txt(textBlock,if(m.state=="unavailable")"原图不可用，识别内容已隐藏" else m.ocr.ifBlank{analysisStatus(m.ocrState,"文字")},13,false,Color.rgb(63,88,124))
   subtle(content,"重新识别文字与画面"){consentOcr{ocr(id)}}
  }
  if(m.kind=="event"||m.kind=="photo"&&m.state!="unavailable") reminderButton(ReminderTarget("memory",id),m.title){detail(id,back=back)}
  if(m.kind=="photo"&&m.state!="unavailable")subtle(content,"手动指定地点"){assignPlace(m){detail(id,back=back)}}
  val relationPosition=content.childCount
  if(focusRelations&&m.kind=="event")txt(content,m.title,17,true)
  showRelations(m,back,focusRelations)
  if(focusRelations&&m.kind=="event"){
   val relation=content.getChildAt(relationPosition)
   relation?.post{scroll.scrollTo(0,relation.top)}
  }
  if(m.uri.isNotBlank()&&m.state!="unavailable")primary(content,"打开原始来源"){openOriginal(m)}
  if(m.kind=="photo"&&m.state=="unavailable")subtle(content,"重新选择照片"){pick()}
  if(m.kind=="link"&&m.titleSource.isNotBlank())txt(content,"标题来源：${m.titleSource}",12,false,muted)
  gap(content,8)
  subtle(content,"编辑标题、文字与标签"){edit(m.kind,m,after={detail(id,back=back)})}
  gap(content,7)
  subtle(content,if(m.hidden)"允许出现在回顾" else "从回顾中隐藏"){
   db.update(id,ContentValues().apply{put("hidden",if(m.hidden)0 else 1)})
   detail(id,back=back)
  }
  gap(content,7)
  txt(content,"移除这条记忆",13,true,red,Gravity.CENTER).apply{setPadding(dp(12),dp(14),dp(12),dp(14));setOnClickListener{confirmRemove(m)}}
 }

private fun MainActivity.organize(m:Memory,back:()->Unit){
  val presets=listOf("旅行","购物","学习","工作","人物","重要")
  val current=m.tags.split(Regex("[ ,，]+" )).filter{it.isNotBlank()}.toSet()
  val form=col().apply{setPadding(dp(18),dp(4),dp(18),0)}
  txt(form,"可以多选；保存后这条内容就不再显示为“未整理”。",12,false,muted)
  gap(form,8)
  val checks=presets.map{name->CheckBox(this).apply{text=name;textSize=15f;setTextColor(navy);isChecked=name in current;form.addView(this)}}
  val custom=EditText(this).apply{hint="其他标签，用空格分隔";setText(current.filter{it !in presets}.joinToString(" "));setPadding(dp(12),dp(10),dp(12),dp(10));background=shape(surface,10,line);form.addView(this,LinearLayout.LayoutParams(-1,-2).apply{setMargins(0,dp(8),0,0)})}
  AlertDialog.Builder(this).setTitle("整理到合集").setView(form).setNegativeButton("取消",null).setPositiveButton("保存"){_,_->
   val selected=checks.filter{it.isChecked}.map{it.text.toString()}+custom.text.toString().split(Regex("[ ,，]+" )).filter{it.isNotBlank()}
   db.update(m.id,ContentValues().apply{put("tags",selected.distinct().joinToString(" "))})
   toast(if(selected.isEmpty())"已保留为未整理" else "已整理到 ${selected.distinct().joinToString("、")}")
   detail(m.id,back=back)
  }.show()
 }

// 选择要关联到事件的资料。
private fun MainActivity.chooseAttachments(event: Long, back: () -> Unit) {
  val choices = accessibleMemories().filter { it.kind != "event" }.map(::pickOption)
  val selected = db.members(event).mapTo(mutableSetOf()) { it.id.toString() }
  pickCards("选择关联资料", choices, selected) {
   db.setEventMembers(event,it.mapNotNull(String::toLongOrNull).toSet())
   detail(event,back=back)
  }
 }

private fun MainActivity.chooseCover(event: Memory, back: () -> Unit) {
  val photosForCover = db.members(event.id).filter { it.kind == "photo" && photos.accessible(it) }.map(::pickOption)
  val choices = listOf(PickOption("none","照片","无封面")) + photosForCover
  pickCards("选择事件封面",choices,setOf(event.eventCover?.toString() ?: "none"),single=true) {
   db.setEventCover(event.id,it.single().toLongOrNull())
   detail(event.id,back=back)
  }
 }

internal fun MainActivity.coverOf(item:Memory,review:Boolean=false):Memory?{
  if(item.kind!="event")return null
  return item.eventCover?.let(db::get)?.takeIf{it.kind=="photo"&&photos.accessible(it)&&(!review||!it.hidden)}
 }
private fun MainActivity.displayDates(item:Memory):String{
  val added=if(item.addedDate.isBlank())"加入日期未知" else "加入于 ${item.addedDate}"
  return when(item.kind){
   "photo"->if(item.occurredDate.isBlank())"拍摄日期未知 · $added" else "拍摄于 ${item.occurredDate} · $added"
   "event"->"发生于 ${item.dateLabel.ifBlank{"日期未知"}} · $added"
   "journal"->"日记日期 ${item.occurredDate.ifBlank{"未知"}} · $added"
   else->added
  }
 }
private fun MainActivity.showRelations(item:Memory,back:()->Unit,focusRelations:Boolean){
  val returnHere={detail(item.id,back=back,focusRelations=focusRelations)}
  if(item.kind=="event"){
   val linked=eventLinks().contents(item.id)
   section("关联资料",linked.size.toString())
   val groups=linked.groupBy{it.kind}
   for(kind in listOf("photo","link","journal","text")){
    val entries=groups[kind]?:continue
    txt(content,kindName(kind),13,true)
    entries.forEach{memoryRow(it,back=returnHere)}
   }
   subtle(content,"管理关联资料"){chooseAttachments(item.id,back)}
   subtle(content,"设置封面"){chooseCover(item,back)}
   subtle(content,if(item.highlight)"取消年度代表事件" else "设为年度代表事件"){
    db.update(item.id,ContentValues().apply{put("highlight",if(item.highlight)0 else 1)})
    returnHere()
   }
   subtle(content,"导出事件文字与链接"){exportEvent(item)}
  }else{
   val events=db.eventsFor(item.id)
   if(events.isNotEmpty()){section("关联事件");events.forEach{memoryRow(it,back=returnHere)}}
   if(item.kind=="photo"){
    val journals=db.journalsFor(item.id)
    if(journals.isNotEmpty()){section("关联日记");journals.forEach{memoryRow(it,back=returnHere)}}
   }
  }
  if(item.kind=="journal"){
   val target=item.journalTarget?.let(db::get)?.takeIf{photos.accessible(it)}
   if(target==null)txt(content,"关联日期：${item.occurredDate}",12,false,muted)
   else{section("日记关联");memoryRow(target,back=returnHere)}
  }
  if(item.kind=="event"||item.kind=="photo"&&photos.accessible(item)){
   subtle(content,"＋ 写关联日记"){edit("journal",target=item,after={id->detail(id,back=returnHere)})}
  }
 }

// 先让用户选择导出位置，写入由系统回调处理。
private fun MainActivity.exportEvent(event: Memory) {
    exportId = event.id
    exportDocument.launch("DropZone-${event.title}.txt")
}
private fun MainActivity.openOriginal(m:Memory){if(!photos.accessible(m)||(m.kind=="photo"&&!photos.readable(Uri.parse(m.uri)))){toast("原始来源暂时无法打开");return};runCatching{startActivity(Intent(Intent.ACTION_VIEW,Uri.parse(m.uri)).apply{addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);if(m.kind=="photo")setDataAndType(Uri.parse(m.uri),"image/*")})}.onFailure{toast("原始来源暂时无法打开")}}
