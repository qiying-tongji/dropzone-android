// 展示资料详情及关联内容。
package com.bitocean.dropzone

import android.app.*
import android.content.*
import android.graphics.*
import android.net.Uri
import android.os.*
import android.view.*
import android.widget.*

internal fun MainActivity.detail(id:Long,evidence:String?=null,back:()->Unit={render()},focusRelations:Boolean=false){
  val scroll=frame("记忆详情",back=true,nav=false,backAction=back)
  var shown: DetailUiState? = null
  topAction("编辑") {
      detailModel.state.value.details?.item?.takeIf { it.id==id }?.let { m ->
          edit(m.kind,m,after={detail(id,back=back)})
      }
  }
  topAction("⋯"){ anchor ->
      detailModel.state.value.details?.item?.takeIf { it.id==id }?.let { m ->
          val actions=mutableListOf<Pair<String,()->Unit>>()
          if(m.kind in listOf("photo","event")){
              val target=ReminderTarget("memory",id)
              actions+=(if(uiExtras.reminder(target)==null)"设提醒" else "管理提醒") to {manageReminder(target,m.title){detail(id,back=back)}}
          }
          if(m.kind=="event"){
              actions+="加入合集" to {organize(m,back)}
              actions+="设置封面" to {chooseCover(m,back)}
              actions+=(if(m.highlight)"取消年度代表事件" else "设为年度代表事件") to {
                  detailModel.change(id){ repo,key -> repo.flag(key,ItemFlag.Highlight,!m.highlight) }
              }
              actions+="导出文字与链接" to {exportEvent(m)}
          }
          if(m.kind=="photo" && m.state!="unavailable")actions+="打开原图" to { openOriginal(m) }
          actions+=(if(m.hidden)"恢复到回顾" else "从回顾中隐藏") to {
              detailModel.change(id){ repo,key -> repo.flag(key,ItemFlag.Hidden,!m.hidden) }
          }
          actions+="移入最近删除" to {confirmRemove(m)}
          actionMenu(anchor,actions)
      }
  }
  detailRenderer = render@{ state ->
      if(state.id!=id || shown==state) return@render
      val offset=if(shown?.details!=null) scroll.scrollY else 0
      shown=state
      content.removeAllViews()
      when {
          state.loading -> txt(content,getString(R.string.loading))
          state.missing -> { txt(content,getString(R.string.item_missing)); subtle(content,getString(R.string.go_back),back) }
          state.message != null -> { txt(content,state.message); subtle(content,getString(R.string.retry)){detailModel.load(id)} }
          state.details != null -> renderDetail(state.details,evidence,back,focusRelations,scroll)
      }
      if(offset>0)scroll.post { scroll.scrollTo(0,offset) }
  }
  detailModel.load(id)
  detailRenderer?.invoke(detailModel.state.value)
}

private fun MainActivity.detailImage(photo:Memory,returnHere:(()->Unit)?=null){
  val image=ImageView(this).apply {
   visibility=View.GONE
   scaleType=ImageView.ScaleType.CENTER_CROP
   background=shape(Color.WHITE,16)
   clipToOutline=true
   contentDescription=photoTitle(photo)
   setOnClickListener {
       if(returnHere!=null) detail(photo.id,back=returnHere)
       else {
           val viewer=Dialog(this@detailImage,android.R.style.Theme_Material_NoActionBar)
           val full=ImageView(this@detailImage).apply {
               scaleType=ImageView.ScaleType.FIT_CENTER
               setBackgroundColor(Color.BLACK)
               contentDescription="关闭大图"
               setOnClickListener { viewer.dismiss() }
           }
           viewer.setContentView(full)
           viewer.show()
           viewer.window?.setLayout(-1,-1)
           loadImage(full,photo.uri,2048)
       }
   }
  }
  content.addView(image,LinearLayout.LayoutParams(-1,dp(215)))
  loadImage(image,photo.uri,reveal=true)
}

private fun MainActivity.renderDetail(details:ItemDetails,evidence:String?,back:()->Unit,
    focusRelations:Boolean,scroll:ScrollView){
  val m=details.item
  val id=m.id
  if(m.kind=="photo")shownPhoto=id
  val cover=when(m.kind){
   "photo" -> m
   "event" -> details.cover ?: details.linked.firstOrNull { it.kind=="photo" && !it.hidden && photos.accessible(it) }
   else -> null
  }
  if(cover!=null && photos.accessible(cover) && (cover.id==m.id || !cover.hidden)) {
   detailImage(cover)
  }
  gap(content,12)
  val title=photoTitle(m)
  val useDate=m.kind=="photo" && title=="照片"
  txt(content,if(useDate) m.photoDate() else title,20,true)
  gap(content,7)
  val subtitle=when {
    m.kind=="journal" -> m.occurredDate.ifBlank { m.date }
    useDate -> ""
    m.kind=="photo" -> m.photoDate()
    else -> displayDates(m)+" · "+sourceName(m)
  }
  if(subtitle.isNotBlank()) txt(content,subtitle,12,false,muted)
  gap(content,12)
  if(m.tags.isNotBlank()){
   val tags=row(content)
   m.tags.split(Regex("[ ,，]+")).filter{it.isNotBlank()}.take(4).forEach{chip(tags,it)}
  }
  if(m.kind=="journal" && m.body.isNotBlank()){
   gap(content,16)
   txt(content,m.body,17,false,navy).apply { setLineSpacing(dp(6).toFloat(),1f);setTextIsSelectable(true) }
   gap(content,12)
  }
  if (m.kind != "event" && m.kind != "journal") {
      gap(content, 10)
      val actions = row(content)
      subtle(actions, "加入合集") { organize(m, back) }.apply {
          minHeight = dp(48)
          layoutParams = LinearLayout.LayoutParams(0,-2,1f)
      }
      if (m.kind == "photo" && photos.accessible(m)) {
          subtle(actions,"写日记") { edit("journal",target=m,after={newId->detail(newId,back={detail(m.id,back=back)})}) }.apply {
              minHeight = dp(48)
              layoutParams = LinearLayout.LayoutParams(0,-2,1f).apply { leftMargin=dp(8) }
          }
      }
  }
  if(m.kind!="photo"&&evidence!=null&&m.state!="unavailable"){val match=card(content,14).apply{background=shape(pale,12)};txt(match,getString(R.string.detail_screen_text_003),14,true);gap(match,8);txt(match,evidence,12,false,blue)}
  if(m.kind!="journal" && m.body.isNotBlank()){section(getString(R.string.detail_screen_text_004));val block=card(content,14).apply{background=shape(Color.WHITE,10,line)};txt(block,m.body,13,false,getColor(R.color.text_secondary))}

  val relationPosition=content.childCount
  if(focusRelations&&m.kind=="event")txt(content,m.title,17,true)
  if(m.kind=="photo" && details.aiDescription.isNotBlank() && photos.accessible(m)){
      section(getString(R.string.ai_photo_description))
      txt(content,details.aiDescription,14,false,muted)
      txt(content,getString(R.string.ai_description_notice),12,false,muted)
  }
  showRelations(details,back,focusRelations)
  if(focusRelations&&m.kind=="event"){
   val relation=content.getChildAt(relationPosition)
   relation?.post{scroll.scrollTo(0,relation.top)}
  }
  if(m.kind=="link"&&m.uri.isNotBlank())primary(content,"打开链接"){openOriginal(m)}
  if(m.kind=="photo"&&m.state=="unavailable")subtle(content,getString(R.string.detail_screen_text_012)){pick()}
  if(m.kind=="link"&&m.titleSource.isNotBlank())txt(content,getString(R.string.detail_screen_text_013, m.titleSource),12,false,muted)
 }

private fun MainActivity.organize(m:Memory,back:()->Unit){
  val presets=myCollectionNames
  val current=m.tags.split(Regex("[ ,，]+" )).filter{it.isNotBlank()}.toSet()
  val form=col().apply{setPadding(dp(18),dp(4),dp(18),0)}
  txt(form,"勾选要加入的合集，也可以直接新建。合集名称会保存为标签。",12,false,muted)
  gap(form,8)
  val checks=presets.map{name->CheckBox(this).apply{text=name;textSize=15f;setTextColor(navy);isChecked=name in current;form.addView(this)}}
  val custom=EditText(this).apply{hint="新合集名称，多个用空格分开";setText(current.filter{it !in presets}.joinToString(" "));setPadding(dp(12),dp(10),dp(12),dp(10));background=shape(surface,10,line);form.addView(this,LinearLayout.LayoutParams(-1,-2).apply{setMargins(0,dp(8),0,0)})}
  AlertDialog.Builder(this).setTitle(getString(R.string.detail_screen_text_001)).setView(ScrollView(this).apply{addView(form)}).setNegativeButton(getString(R.string.detail_screen_text_020),null).setPositiveButton(getString(R.string.detail_screen_text_021)){_,_->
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
    fun usable(photo:Memory?)=photo?.takeIf {
        it.kind=="photo" && !it.hidden && it.state!="unavailable" && photos.accessible(it)
    }
    val source=when(item.kind){
        "event" -> item
        "journal" -> item.journalTarget?.let(uiData::get)?.takeUnless { it.hidden }
        else -> null
    } ?: return null
    if(source.kind=="photo") return usable(source)
    if(source.kind!="event" || (review && source.hidden))return null
    return usable(source.eventCover?.let(uiData::get))
        ?: uiData.members(source.id).firstNotNullOfOrNull { usable(it) }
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
   val bar=row(content)
   txt(bar,"关联资料  "+linked.size,17,true).layoutParams=LinearLayout.LayoutParams(0,-2,1f)
   txt(bar,if(linked.isEmpty())"＋ 添加" else "添加与管理",14,true,blue,Gravity.CENTER).apply {
       minHeight=dp(48);setOnClickListener { chooseAttachments(item.id,back) }
   }
   val groups=linked.groupBy{it.kind}
   for(kind in listOf("photo","link","journal","text")){
    val entries=groups[kind]?:continue
    txt(content,kindName(kind),13,true)
    if (kind=="photo" && entries.all { !it.hidden && photos.accessible(it) }) {
        entries.chunked(3).forEach { group ->
            val strip=row(content)
            repeat(3) { index ->
                val tile=col(strip).apply {
                    layoutParams=LinearLayout.LayoutParams(0,-2,1f).apply { setMargins(dp(3),dp(4),dp(3),dp(4)) }
                }
                group.getOrNull(index)?.let { photo ->
                    tile.apply {
                        setPadding(dp(4),dp(4),dp(4),dp(6))
                        background=shape(Color.WHITE,4,line)
                        contentDescription=photoTitle(photo)+"，"+photo.photoDate()
                        setOnClickListener { detail(photo.id,back=returnHere) }
                    }
                    thumbnail(tile,photo,-1,((resources.configuration.screenWidthDp-90)/3).coerceIn(70,160),2)
                }
            }
        }
    } else entries.forEach{memoryRow(it,back=returnHere)}
   }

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
   if(target?.kind=="photo" && !target.hidden && photos.accessible(target)){
    detailImage(target){returnHere()}
    gap(content,12)
   }else if(target!=null && !target.hidden){
    section(getString(R.string.detail_screen_text_044))
    memoryRow(target,back=returnHere)
   }
   subtle(content,getString(R.string.detail_screen_text_001)){organize(item,back)}
  }
  if(item.kind=="event"){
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
