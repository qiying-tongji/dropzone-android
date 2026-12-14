// 搜索输入、筛选条件和结果列表。
package com.bitocean.dropzone

import android.app.*
import android.content.*
import android.graphics.*
import android.net.Uri
import android.os.*
import android.view.*
import android.widget.*
import java.time.LocalDate

private fun MainActivity.searchIntro() {
    gap(content, (resources.configuration.screenHeightDp / 5).coerceIn(16,170))
    val brand = col(content).apply { gravity = Gravity.CENTER }
    icon(brand,R.drawable.ic_sands,68,Color.WHITE).apply {
        background = shape(navy,22)
        setPadding(dp(16),dp(16),dp(16),dp(16))
    }
    gap(brand,12)
    txt(brand,"DropZone",28,true,navy,Gravity.CENTER)
    gap(brand,6)
    txt(brand,"把记忆碎片，一张张拾回来",14,false,muted,Gravity.CENTER)
    gap(content,32)
}

private fun MainActivity.searchSuggestions() {
    for (sample in listOf("上周的演出票根", "咖啡店", "旅行")) {
        txt(content,sample,13,false,muted).apply {
            background = shape(pale,24)
            setPadding(dp(18),dp(12),dp(18),dp(12))
            setOnClickListener { query=sample; ignoreParsedDate=false; search() }
        }
        gap(content,8)
    }
    txt(content,"只从你授权的记忆中寻找",12,false,muted,Gravity.CENTER)
    gap(content,24)
}

internal fun MainActivity.search(restoreOffset:Int=0,restoreCount:Int=30){tab="搜索";val scroll=frame("记忆搜索")
  val landing=query.isBlank() && dateFilter==null && tagFilter.isBlank() && searchFilter=="全部"
  if(landing) searchIntro()
  val box=col(content).apply{setPadding(dp(12),dp(4),dp(7),dp(4));background=shape(Color.WHITE,22,line)}
  val input=EditText(this).apply{
   hint="你想拾起哪一段记忆？";setText(query);textSize=14f;setTextColor(navy);setHintTextColor(muted)
   background=null;setSingleLine();imeOptions=android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH
  }
  // 查询变化时丢弃上次的日期覆盖条件。
  fun submit(){
   val value=input.text.toString().trim()
   if(value!=query){dateFilter=null;ignoreParsedDate=false}
   query=value
   search()
  }
  input.setOnEditorActionListener{_,_,_->submit();true}
  val bar=if(landing) {
      box.addView(input,LinearLayout.LayoutParams(-1,dp(44)))
      row(box).apply {
          icon(this,R.drawable.ic_link,42,muted) { importPage() }.apply {
              contentDescription="添加资料"
              setPadding(dp(10),dp(10),dp(10),dp(10))
          }
          addView(Space(context),LinearLayout.LayoutParams(0,1,1f))
      }
  } else row(box).apply {
      icon(this,R.drawable.ic_search,20,navy)
      addView(input,LinearLayout.LayoutParams(0,dp(44),1f))
  }
  txt(bar,"↑",20,true,Color.WHITE,Gravity.CENTER).apply{contentDescription="搜索";background=shape(navy,22);layoutParams=LinearLayout.LayoutParams(dp(42),dp(42));setOnClickListener{submit()}}
  gap(content,12)
  val parsed=Search.parse(query)
  val dates=dateFilter?:parsed.dates.takeUnless{ignoreParsedDate}
  if(landing) searchSuggestions()
  val filters=HorizontalScrollView(this).apply{isHorizontalScrollBarEnabled=false}
  val chips=row()
  listOf("全部","照片","链接","文字","日记","事件").forEach{name->
   chip(chips,name,searchFilter==name){searchFilter=name;submit()}
  }
  filters.addView(chips);content.addView(filters);gap(content,8)
  val extras=row(content)
  chip(extras,dates?.let{if(it.start==it.endInclusive)it.start.toString() else "${it.start} 至 ${it.endInclusive}"}?:"日期",dates!=null){
   editSearchFilters(dates)
  }
  chip(extras,tagFilter.ifBlank{"标签"},tagFilter.isNotBlank()){editSearchFilters(dates)}
  visualSearch.status()?.let{status->
   gap(content,8)
   txt(content,status,12,false,muted)
   if(visualSearch.canEnable&&!visualSearch.enabled)subtle(content,"开启画面匹配"){
    AlertDialog.Builder(this).setTitle("启用本机画面匹配")
     .setMessage("DropZone 只为已加入且仍获授权的照片建立向量索引。索引和查询均在本机进行。")
     .setNegativeButton("取消",null).setPositiveButton("开启"){_,_->
      visualSearch.enable()
      search()
     }.show()
   }
   if(visualSearch.enabled)subtle(content,"关闭画面匹配"){
    visualSearch.clear()
    search()
   }
  }
  gap(content,12)
  if(landing)return
  val destination=content
  val keyword=parsed.copy(dates=dates)
  val kind=mapOf("照片" to "photo","链接" to "link","文字" to "text","日记" to "journal","事件" to "event")[searchFilter]
  val tag=tagFilter
  worker.execute{
   val start=SystemClock.elapsedRealtime()
   val grants=photos.manualGrants()
   val candidates=db.all().filter{photos.accessible(it,grants)}
   visualSearch.schedule()
   val textHits=Search.find(db,candidates,keyword,kind,tag)
   val matches=visualSearch.merge(textHits,candidates,keyword,kind,tag)
   val eligible=matches.filter{it.source.kind!="photo"||photos.readable(Uri.parse(it.source.uri))}
   val resultIds=eligible.filter{it.item.kind!="event"}.mapTo(hashSetOf()){it.item.id}
   val eventMatches=if(resultIds.isEmpty())emptyMap() else eventLinks(candidates).eventsFor(resultIds)
   val searchMs=SystemClock.elapsedRealtime()-start
   runOnUiThread{
    if(!alive||content!==destination)return@runOnUiThread
    val renderStarted=SystemClock.elapsedRealtime()
    val currentGrants=photos.manualGrants()
    val visible=eligible.filter{photos.accessible(it.source,currentGrants)}
    txt(destination,"${visible.size} 个结果",13,false,muted)
    if(visible.isEmpty()){
     gap(destination,16)
     empty("没有找到对应记忆","试试缩短关键词或调整筛选。"){importPage()}
    }else{
     var shown=0
     // 分批展示结果，避免一次创建全部视图。
     fun showPage(count:Int=30){
      val last=(shown+count).coerceAtMost(visible.size)
      while(shown<last){
       val hit=visible[shown++]
       val (item,evidence)=hit
       if(!photos.accessible(hit.source))continue
       val box=card(destination,10)
       memoryRow(item,parent=box)
       val why=row(box).apply{
        setPadding(dp(11),dp(10),dp(11),dp(10));background=shape(pale,10)
        setOnClickListener{
         if(!photos.accessible(hit.source)||(hit.source.kind=="photo"&&!photos.readable(Uri.parse(hit.source.uri)))){
          toast("原图已不可用");search()
         }else detail(item.id,evidence)
        }
       }
       txt(why,"✦",14,true,blue)
       txt(why,evidence.take(110),11,false,blue)
       if(eventMatches[item.id]?.isNotEmpty()==true){
        gap(box,6)
        subtle(box,"查看同一事件"){
         val offset=scroll.scrollY
         val count=shown
         openRelatedEvent(item.id){search(offset,count)}
        }
       }
      }
      if(shown<visible.size){
       lateinit var more:TextView
       more=subtle(destination,"显示更多"){destination.removeView(more);showPage()}
      }
     }
     showPage(restoreCount)
     if(restoreOffset>0)destination.addOnLayoutChangeListener(object:View.OnLayoutChangeListener{
      override fun onLayoutChange(view:View,left:Int,top:Int,right:Int,bottom:Int,oldLeft:Int,oldTop:Int,oldRight:Int,oldBottom:Int){
       view.removeOnLayoutChangeListener(this)
       scroll.scrollTo(0,restoreOffset)
      }
     })
    }
    if(applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE!=0)android.util.Log.d("DropZoneSearch","items=${candidates.size} results=${visible.size} queryMs=$searchMs firstPageMs=${SystemClock.elapsedRealtime()-renderStarted}")
   }
  }
 }
internal fun MainActivity.eventLinks(items:List<Memory> = visibleItems().filter{photos.accessible(it)}):EventLinks=
  EventLinks(items,db.attachmentIds())
private fun MainActivity.openRelatedEvent(itemId:Long,back:()->Unit){
  val current=db.get(itemId)
  if(current==null||!photos.accessible(current)||(current.kind=="photo"&&!photos.readable(Uri.parse(current.uri)))){
   toast("这条资料已不可访问")
   back()
   return
  }
  val events=eventLinks().eventsFor(setOf(itemId))[itemId].orEmpty()
  when(events.size){
   0->{toast("这条资料的事件关联已变更");back()}
   1->detail(events.single().id,back=back,focusRelations=true)
   else->{
    val choices=events.map{event->"${event.title} · ${event.dateLabel.ifBlank{"日期未知"}}"}
    AlertDialog.Builder(this).setTitle("选择同一事件").setItems(choices.toTypedArray()){_,index->
     detail(events[index].id,back=back,focusRelations=true)
    }.setNegativeButton("取消",null).show()
   }
  }
 }
private fun MainActivity.editSearchFilters(dates:ClosedRange<LocalDate>?){
  val form=col().apply{setPadding(dp(20),dp(8),dp(20),0)}
  fun field(hint:String,value:String)=EditText(this).apply{this.hint=hint;setText(value);setSingleLine();form.addView(this)}
  val from=field("开始日期 YYYY-MM-DD",dates?.start?.toString().orEmpty())
  val to=field("结束日期 YYYY-MM-DD",dates?.endInclusive?.toString().orEmpty())
  val tag=field("标签",tagFilter)
  val dialog=AlertDialog.Builder(this).setTitle("日期和标签").setView(form)
   .setNegativeButton("取消",null).setNeutralButton("清除"){_,_->
    dateFilter=null;ignoreParsedDate=true;tagFilter="";search()
   }.setPositiveButton("应用",null).create()
  dialog.setOnShowListener{
   dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener{
    val start=runCatching{LocalDate.parse(from.text.toString().trim())}.getOrNull()
    val end=runCatching{LocalDate.parse(to.text.toString().trim())}.getOrNull()
    if(from.text.isNotBlank()&&start==null){from.error="请使用 YYYY-MM-DD";return@setOnClickListener}
    if(to.text.isNotBlank()&&end==null){to.error="请使用 YYYY-MM-DD";return@setOnClickListener}
    if(start!=null&&end!=null&&start>end){to.error="结束日期不能早于开始日期";return@setOnClickListener}
    dateFilter=if(start==null&&end==null)null else (start?:LocalDate.MIN)..(end?:LocalDate.MAX)
    ignoreParsedDate=true;tagFilter=tag.text.toString().trim()
    dialog.dismiss();search()
   }
  }
  dialog.show()
 }
