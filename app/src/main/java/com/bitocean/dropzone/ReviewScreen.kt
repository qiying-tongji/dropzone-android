// 展示周年与年度回顾。
package com.bitocean.dropzone

import android.app.*
import android.content.*
import android.graphics.*
import android.os.*
import android.view.*
import android.widget.*
import java.time.LocalDate

internal fun MainActivity.anniversaryPage(){
  frame("那年今日",back=true,nav=false,backAction={flow()})
  refreshReviewPage={anniversaryPage()}
  val items=MemoryReview.anniversary(visibleItems(),LocalDate.now(),db.attachmentIds())
  if(items.isEmpty())txt(content,"往年同一天还没有可回顾的条目。",14,false,muted)
  else items.forEach{memoryRow(it,back={anniversaryPage()},review=true)}
 }
internal fun MainActivity.annualReview(year:Int?=null,basis:MemoryReview.Basis=MemoryReview.Basis.OCCURRED){
  val records=MemoryReview.eligible(visibleItems())
  val currentYear=LocalDate.now().year
  val years=(records.flatMap{item->MemoryReview.Basis.entries.mapNotNull{MemoryReview.date(item,it)?.year}}+currentYear)
   .distinct().sortedDescending()
  val selected=year?:years.firstOrNull{candidate->records.any{MemoryReview.date(it,basis)?.year==candidate}}?:currentYear
  val entries=MemoryReview.yearly(records,selected,basis)
  frame("年度回顾",back=true,nav=false,backAction={flow()})
  refreshReviewPage={annualReview(selected,basis)}
  val controls=row(content)
  chip(controls,"${selected} 年",true){
   AlertDialog.Builder(this).setTitle("选择年份").setItems(years.map{"${it} 年"}.toTypedArray()){_,index->
    annualReview(years[index],basis)
   }.show()
  }
  for(mode in MemoryReview.Basis.entries)chip(controls,mode.label,mode==basis){annualReview(selected,mode)}
  val headline=card(content,18).apply{background=shape(pale,16)}
  txt(headline,"${selected} 年 · ${entries.size} 条记忆",22,true).setOnClickListener{
   reviewEntries(selected,basis,"全年记录"){true}
  }
  val unknown=records.count{MemoryReview.date(it,basis)==null}
  if(unknown>0)txt(headline,"另有 $unknown 条缺少此类日期。",12,false,muted)
  if(entries.isEmpty()){
   txt(headline,"这一年还没有符合此日期口径的资料。",14,false,muted)
   return
  }
  val months=entries.groupingBy{it.date.monthValue}.eachCount()
  val busiest=months.maxByOrNull{it.value}?.key
  if(busiest!=null)txt(headline,"${busiest} 月记录最多",13,true).setOnClickListener{
   reviewEntries(selected,basis,"${busiest} 月"){it.date.monthValue==busiest}
  }
  section("按类型")
  for((kind,items) in entries.groupBy{it.item.kind})settingRow(kindName(kind),"${items.size} 条"){
   reviewEntries(selected,basis,kindName(kind)){it.item.kind==kind}
  }
  section("按月份")
  for((month,count) in months.toSortedMap())settingRow("${month} 月","$count 条"){
   reviewEntries(selected,basis,"${month} 月"){it.date.monthValue==month}
  }
  val commonTags=entries.flatMap{it.item.tags.split(Regex("[ ,，]+")).filter(String::isNotBlank).distinct()}
   .groupingBy{it}.eachCount().entries.sortedByDescending{it.value}.take(5)
  if(commonTags.isNotEmpty()){
   section("常用标签")
   for((tag,count) in commonTags)settingRow(tag,"$count 条"){
    reviewEntries(selected,basis,tag){tag in it.item.tags.split(Regex("[ ,，]+"))}
   }
  }
  val highlights=entries.filter{it.item.kind=="event"&&it.item.highlight}
  section("代表事件")
  if(highlights.isEmpty())txt(content,"可在事件详情中选择年度代表事件。",13,false,muted)
  else highlights.forEach{memoryRow(it.item,back={annualReview(selected,basis)},review=true)}
  subtle(content,"分享年度统计"){
   val summary="${selected} 年 DropZone 回顾 · ${basis.label}\n${entries.size} 条记忆\n"+
    entries.groupingBy{kindName(it.item.kind)}.eachCount().entries.joinToString("、"){"${it.key} ${it.value} 条"}
   AlertDialog.Builder(this).setTitle("分享预览").setMessage(summary).setNegativeButton("取消",null)
    .setPositiveButton("分享"){_,_->startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply{type="text/plain";putExtra(Intent.EXTRA_TEXT,summary)},null))}.show()
  }
 }
// 复用回顾列表的分页与详情入口。
private fun MainActivity.reviewEntries(year:Int,basis:MemoryReview.Basis,label:String,include:(MemoryReview.Dated)->Boolean){
  frame("回顾条目",back=true,nav=false,backAction={annualReview(year,basis)})
  refreshReviewPage={reviewEntries(year,basis,label,include)}
  val entries=MemoryReview.yearly(visibleItems(),year,basis).filter(include)
  section(label,entries.size.toString())
  val destination=content
  var shown=0
  fun page(){
   val end=(shown+30).coerceAtMost(entries.size)
   while(shown<end)memoryRow(entries[shown++].item,back={reviewEntries(year,basis,label,include)},review=true)
   if(shown<entries.size){
    lateinit var more:TextView
    more=subtle(destination,"显示更多"){destination.removeView(more);page()}
   }
  }
  page()
 }
