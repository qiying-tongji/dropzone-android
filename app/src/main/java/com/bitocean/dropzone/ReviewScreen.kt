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
  frame("那年今日",back=true,nav=false,backAction={flow()}); pageRefresh={anniversaryPage()}
  refreshReviewPage={anniversaryPage()}
  val items=MemoryReview.anniversary(visibleItems(),LocalDate.now(),uiData.attachments)
  if(items.isEmpty())txt(content,getString(R.string.review_screen_text_001),14,false,muted)
  else memoryList(items,back={anniversaryPage()},review=true)
 }
internal fun MainActivity.annualReview(year:Int?=null,basis:MemoryReview.Basis=MemoryReview.Basis.OCCURRED){
  val records=MemoryReview.eligible(visibleItems())
  val currentYear=LocalDate.now().year
  val years=(records.flatMap{item->MemoryReview.Basis.entries.mapNotNull{MemoryReview.date(item,it)?.year}}+currentYear)
   .distinct().sortedDescending()
  val selected=year?:years.firstOrNull{candidate->records.any{MemoryReview.date(it,basis)?.year==candidate}}?:currentYear
  val entries=MemoryReview.yearly(records,selected,basis)
  frame("年度回顾",back=true,nav=false,backAction={flow()}); pageRefresh={annualReview(selected,basis)}
  refreshReviewPage={annualReview(selected,basis)}
  val controls=row(content)
  chip(controls,getString(R.string.review_screen_text_002, selected),true){
   AlertDialog.Builder(this).setTitle(getString(R.string.review_screen_text_003)).setItems(years.map{getString(R.string.review_screen_text_002, it)}.toTypedArray()){_,index->
    annualReview(years[index],basis)
   }.show()
  }
  for(mode in MemoryReview.Basis.entries)chip(controls,if(mode==MemoryReview.Basis.OCCURRED)"按发生日期" else "按保存日期",mode==basis){annualReview(selected,mode)}
  val headline=card(content,18).apply{background=shape(pale,16)}
  txt(headline,getString(R.string.review_screen_text_004, selected, entries.size),22,true).setOnClickListener{
   reviewEntries(selected,basis,getString(R.string.review_screen_text_005)){true}
  }
  val unknown=records.count{MemoryReview.date(it,basis)==null}
  if(unknown>0)txt(headline,"查看缺少日期的 $unknown 条记忆  ›",14,true,blue).apply {
   minHeight=dp(44)
   setOnClickListener {
    frame("缺少日期",true,false){annualReview(selected,basis)}
    memoryList(records.filter { MemoryReview.date(it,basis)==null },back={annualReview(selected,basis)},review=true)
   }
  }
  if(entries.isEmpty()){
   txt(headline,getString(R.string.review_screen_text_007),14,false,muted)
   return
  }
  val months=entries.groupingBy{it.date.monthValue}.eachCount()
  val busiest=months.maxByOrNull{it.value}?.key
  if(busiest!=null)txt(headline,getString(R.string.review_screen_text_008, busiest),13,true).setOnClickListener{
   reviewEntries(selected,basis,getString(R.string.review_screen_text_009, busiest)){it.date.monthValue==busiest}
  }
  section(getString(R.string.review_screen_text_010))
  for((kind,items) in entries.groupBy{it.item.kind})settingRow(kindName(kind),getString(R.string.review_screen_text_011, items.size)){
   reviewEntries(selected,basis,kindName(kind)){it.item.kind==kind}
  }
  section(getString(R.string.review_screen_text_012))
  for((month,count) in months.toSortedMap())settingRow(getString(R.string.review_screen_text_009, month),getString(R.string.review_screen_text_011, count)){
   reviewEntries(selected,basis,getString(R.string.review_screen_text_009, month)){it.date.monthValue==month}
  }
  val commonTags=entries.flatMap{it.item.tags.split(Regex("[ ,，]+")).filter(String::isNotBlank).distinct()}
   .groupingBy{it}.eachCount().entries.sortedByDescending{it.value}.take(5)
  if(commonTags.isNotEmpty()){
   section(getString(R.string.review_screen_text_013))
   for((tag,count) in commonTags)settingRow(tag,getString(R.string.review_screen_text_011, count)){
    reviewEntries(selected,basis,tag){tag in it.item.tags.split(Regex("[ ,，]+"))}
   }
  }
  val highlights=entries.filter{it.item.kind=="event"&&it.item.highlight}
  section(getString(R.string.review_screen_text_014))
  if(highlights.isEmpty())txt(content,getString(R.string.review_screen_text_015),13,false,muted)
  else highlights.forEach{memoryRow(it.item,back={annualReview(selected,basis)},review=true)}
  subtle(content,getString(R.string.review_screen_text_016)){
   val summary=getString(R.string.review_screen_text_017, selected, basis.label, entries.size)+
    entries.groupingBy{kindName(it.item.kind)}.eachCount().entries.joinToString("、"){getString(R.string.review_screen_text_018, it.key, it.value)}
   AlertDialog.Builder(this).setTitle(getString(R.string.review_screen_text_019)).setMessage(summary).setNegativeButton(getString(R.string.detail_screen_text_020),null)
    .setPositiveButton(getString(R.string.review_screen_text_020)){_,_->startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply{type="text/plain";putExtra(Intent.EXTRA_TEXT,summary)},null))}.show()
  }
 }
// 复用回顾列表的分页与详情入口。
private fun MainActivity.reviewEntries(year:Int,basis:MemoryReview.Basis,label:String,include:(MemoryReview.Dated)->Boolean){
  frame("回顾条目",back=true,nav=false,backAction={annualReview(year,basis)}); pageRefresh={reviewEntries(year,basis,label,include)}
  refreshReviewPage={reviewEntries(year,basis,label,include)}
  val entries=MemoryReview.yearly(visibleItems(),year,basis).filter(include)
  section(label,entries.size.toString())
  memoryList(entries.map{it.item},back={reviewEntries(year,basis,label,include)},review=true)
 }
