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
  val scroll=frame("记忆详情",back=true,nav=false,backAction=back)
  detailRenderer = { state ->
      content.removeAllViews()
      when {
          state.loading -> txt(content,getString(R.string.loading))
          state.missing -> { txt(content,getString(R.string.item_missing)); subtle(content,getString(R.string.go_back),back) }
          state.message != null -> { txt(content,state.message); subtle(content,getString(R.string.retry)){detailModel.load(id)} }
          state.details != null -> renderDetail(state.details,evidence,back,focusRelations,scroll)
      }
  }
  detailModel.load(id)
}

private fun MainActivity.renderDetail(details:ItemDetails,evidence:String?,back:()->Unit,
    focusRelations:Boolean,scroll:ScrollView){
  val m=details.item
  val id=m.id
  if(m.kind=="photo")shownPhoto=id
  val hero=FrameLayout(this).apply{background=shape(pale,20);layoutParams=LinearLayout.LayoutParams(-1,dp(215))}
  content.addView(hero)
  val cover=if(m.kind=="photo")m.takeIf{it.state!="unavailable"} else details.cover
  if(cover!=null){
   val image=ImageView(this).apply{scaleType=ImageView.ScaleType.CENTER_CROP}
   hero.addView(image,FrameLayout.LayoutParams(-1,-1));loadImage(image,cover.uri)
  }else ImageView(this).apply{setImageResource(kindRes(m.kind));imageTintList=ColorStateList.valueOf(navy);setPadding(dp(78),dp(78),dp(78),dp(78));hero.addView(this,FrameLayout.LayoutParams(-1,-1))}
  gap(content,14);txt(content,m.title,20,true);gap(content,7);txt(content,displayDates(m)+" · "+sourceName(m),12,false,muted);gap(content,12)
  val tags=row(content);m.tags.split(Regex("[ ,，]+")).filter{it.isNotBlank()}.take(4).forEach{chip(tags,it)};if(m.tags.isBlank())chip(tags,kindName(m.kind))
  if(m.kind!="event"){gap(content,9);subtle(content,if(isUnsorted(m))getString(R.string.detail_screen_text_001) else getString(R.string.detail_screen_text_002)){organize(m,back)}}
  if(evidence!=null&&m.state!="unavailable"){val match=card(content,14).apply{background=shape(pale,12)};txt(match,getString(R.string.detail_screen_text_003),14,true);gap(match,8);txt(match,evidence,12,false,blue)}
  if(m.body.isNotBlank()){section(if(m.kind=="journal")"日记" else getString(R.string.detail_screen_text_004));val block=card(content,14).apply{background=shape(Color.WHITE,10,line)};txt(block,m.body,13,false,getColor(R.color.text_secondary))}
  if(m.kind=="photo"){
   section(getString(R.string.ai_photo_description))
   val aiBlock=card(content,14).apply{background=shape(pale,10)}
   txt(aiBlock,details.aiDescription.ifBlank { getString(R.string.ai_photo_description_pending) },13,false,muted)
   if(details.aiDescription.isNotBlank())txt(aiBlock,getString(R.string.ai_description_notice),11,false,muted)
   section(getString(R.string.detail_screen_text_005))
   val labelBlock=card(content,14).apply{background=shape(pale,10)}
   txt(labelBlock,if(m.state=="unavailable")getString(R.string.detail_screen_text_006) else m.labels.ifBlank{analysisStatus(m.labelState,getString(R.string.detail_screen_text_007))},13,false,getColor(R.color.text_secondary))
   section(getString(R.string.detail_screen_text_008))
   val textBlock=card(content,14).apply{background=shape(Color.WHITE,10,line)}
   txt(textBlock,if(m.state=="unavailable")getString(R.string.detail_screen_text_006) else m.ocr.ifBlank{analysisStatus(m.ocrState,"文字")},13,false,getColor(R.color.text_secondary))
   subtle(content,getString(R.string.detail_screen_text_009)){consentOcr{ocr(id)}}
  }
  if(m.kind=="event"||m.kind=="photo"&&m.state!="unavailable") reminderButton(ReminderTarget("memory",id),m.title){detail(id,back=back)}
  if(m.kind=="photo"&&m.state!="unavailable")subtle(content,getString(R.string.detail_screen_text_010)){assignPlace(m){detail(id,back=back)}}
  val relationPosition=content.childCount
  if(focusRelations&&m.kind=="event")txt(content,m.title,17,true)
  showRelations(details,back,focusRelations)
  if(focusRelations&&m.kind=="event"){
   val relation=content.getChildAt(relationPosition)
   relation?.post{scroll.scrollTo(0,relation.top)}
  }
  if(m.uri.isNotBlank()&&m.state!="unavailable")primary(content,getString(R.string.detail_screen_text_011)){openOriginal(m)}
  if(m.kind=="photo"&&m.state=="unavailable")subtle(content,getString(R.string.detail_screen_text_012)){pick()}
  if(m.kind=="link"&&m.titleSource.isNotBlank())txt(content,getString(R.string.detail_screen_text_013, m.titleSource),12,false,muted)
  gap(content,8)
  subtle(content,getString(R.string.detail_screen_text_014)){edit(m.kind,m,after={detail(id,back=back)})}
  gap(content,7)
  subtle(content,if(m.hidden)getString(R.string.detail_screen_text_015) else getString(R.string.detail_screen_text_016)){
   detailModel.change(id) { repository, itemId -> repository.flag(itemId,ItemFlag.Hidden,!m.hidden) }
  }
  gap(content,7)
  txt(content,getString(R.string.detail_screen_text_017),13,true,red,Gravity.CENTER).apply{setPadding(dp(12),dp(14),dp(12),dp(14));setOnClickListener{confirmRemove(m)}}
 }

private fun MainActivity.organize(m:Memory,back:()->Unit){
  val presets=listOf("旅行","购物","学习","工作","人物","重要")
  val current=m.tags.split(Regex("[ ,，]+" )).filter{it.isNotBlank()}.toSet()
  val form=col().apply{setPadding(dp(18),dp(4),dp(18),0)}
  txt(form,getString(R.string.detail_screen_text_018),12,false,muted)
  gap(form,8)
  val checks=presets.map{name->CheckBox(this).apply{text=name;textSize=15f;setTextColor(navy);isChecked=name in current;form.addView(this)}}
  val custom=EditText(this).apply{hint=getString(R.string.detail_screen_text_019);setText(current.filter{it !in presets}.joinToString(" "));setPadding(dp(12),dp(10),dp(12),dp(10));background=shape(surface,10,line);form.addView(this,LinearLayout.LayoutParams(-1,-2).apply{setMargins(0,dp(8),0,0)})}
  AlertDialog.Builder(this).setTitle(getString(R.string.detail_screen_text_001)).setView(form).setNegativeButton(getString(R.string.detail_screen_text_020),null).setPositiveButton(getString(R.string.detail_screen_text_021)){_,_->
   val selected=checks.filter{it.isChecked}.map{it.text.toString()}+custom.text.toString().split(Regex("[ ,，]+" )).filter{it.isNotBlank()}
   detailModel.change(m.id) { repository, itemId -> repository.tags(itemId,selected.distinct().joinToString(" ")) }
  }.show()
 }

// 选择要关联到事件的资料。
private fun MainActivity.chooseAttachments(event: Long, back: () -> Unit) {
  val details = detailModel.state.value.details ?: return
  val choices = details.available.filter { it.kind != "event" }.map(::pickOption)
  val selected = details.memberIds.mapTo(mutableSetOf()) { it.toString() }
  pickCards(getString(R.string.detail_screen_text_024), choices, selected) {
   val selectedIds = it.mapNotNull(String::toLongOrNull).toSet()
   detailModel.change(event) { repository, itemId -> repository.members(itemId,selectedIds) }
  }
 }

private fun MainActivity.chooseCover(event: Memory, back: () -> Unit) {
  val details = detailModel.state.value.details ?: return
  val photosForCover = details.available.filter { it.id in details.memberIds && it.kind=="photo" }.map(::pickOption)
  val choices = listOf(PickOption("none","照片",getString(R.string.detail_screen_text_025))) + photosForCover
  pickCards(getString(R.string.detail_screen_text_026),choices,setOf(event.eventCover?.toString() ?: "none"),single=true) {
   val chosen = it.single().toLongOrNull()
   detailModel.change(event.id) { repository, itemId -> repository.cover(itemId,chosen) }
  }
 }

internal fun MainActivity.coverOf(item:Memory,review:Boolean=false):Memory?{
  if(item.kind!="event")return null
  return item.eventCover?.let(uiData::get)?.takeIf{it.kind=="photo"&&photos.accessible(it)&&(!review||!it.hidden)}
 }
private fun MainActivity.displayDates(item:Memory):String{
  val added=if(item.addedDate.isBlank())getString(R.string.detail_screen_text_027) else getString(R.string.detail_screen_text_028, item.addedDate)
  return when(item.kind){
   "photo"->if(item.occurredDate.isBlank())getString(R.string.detail_screen_text_029, added) else getString(R.string.detail_screen_text_030, item.occurredDate, added)
   "event"->getString(R.string.detail_screen_text_032, item.dateLabel.ifBlank{getString(R.string.detail_screen_text_031)}, added)
   "journal"->getString(R.string.detail_screen_text_034, item.occurredDate.ifBlank{getString(R.string.detail_screen_text_033)}, added)
   else->added
  }
 }
private fun MainActivity.showRelations(details:ItemDetails,back:()->Unit,focusRelations:Boolean){
  val item=details.item
  val returnHere={detail(item.id,back=back,focusRelations=focusRelations)}
  if(item.kind=="event"){
   val linked=details.linked
   section(getString(R.string.detail_screen_text_035),linked.size.toString())
   val groups=linked.groupBy{it.kind}
   for(kind in listOf("photo","link","journal","text")){
    val entries=groups[kind]?:continue
    txt(content,kindName(kind),13,true)
    entries.forEach{memoryRow(it,back=returnHere)}
   }
   subtle(content,getString(R.string.detail_screen_text_036)){chooseAttachments(item.id,back)}
   subtle(content,getString(R.string.detail_screen_text_037)){chooseCover(item,back)}
   subtle(content,if(item.highlight)getString(R.string.detail_screen_text_038) else getString(R.string.detail_screen_text_039)){
    detailModel.change(item.id) { repository, itemId -> repository.flag(itemId,ItemFlag.Highlight,!item.highlight) }
   }
   subtle(content,getString(R.string.detail_screen_text_040)){exportEvent(item)}
  }else{
   val events=details.events
   if(events.isNotEmpty()){section(getString(R.string.detail_screen_text_041));events.forEach{memoryRow(it,back=returnHere)}}
   if(item.kind=="photo"){
    val journals=details.journals
    if(journals.isNotEmpty()){section(getString(R.string.detail_screen_text_042));journals.forEach{memoryRow(it,back=returnHere)}}
   }
  }
  if(item.kind=="journal"){
   val target=details.target
   if(target==null)txt(content,getString(R.string.detail_screen_text_043, item.occurredDate),12,false,muted)
   else{section(getString(R.string.detail_screen_text_044));memoryRow(target,back=returnHere)}
  }
  if(item.kind=="event"||item.kind=="photo"&&photos.accessible(item)){
   subtle(content,getString(R.string.detail_screen_text_045)){edit("journal",target=item,after={id->detail(id,back=returnHere)})}
  }
 }

// 先让用户选择导出位置，写入由系统回调处理。
private fun MainActivity.exportEvent(event: Memory) {
    exportId = event.id
    exportDocument.launch("DropZone-${event.title}.txt")
}
private fun MainActivity.openOriginal(item:Memory) {
    performData({
        require(photos.accessible(item) && (item.kind!="photo" || photos.readable(Uri.parse(item.uri))))
        item
    }) { current ->
        runCatching { startActivity(Intent(Intent.ACTION_VIEW,Uri.parse(current.uri)).apply {
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            if(current.kind=="photo")setDataAndType(Uri.parse(current.uri),"image/*")
        }) }.onFailure { toast(getString(R.string.source_unavailable)) }
    }
}
