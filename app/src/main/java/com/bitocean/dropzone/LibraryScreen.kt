// 资料列表、合集浏览与分类筛选。
package com.bitocean.dropzone

import android.app.*
import android.content.*
import android.graphics.*
import android.os.*
import android.view.*
import android.widget.*

internal fun MainActivity.saved(){
  tab="已保存"
  frame("已保存",true,false,backAction={home()})
  subtle(row(content),"＋ 添加"){importPage()}
  gap(content,8)
  val scopes=row(content)
  listOf("全部","未整理","相册索引").forEach{scope->chip(scopes,scope,filter==scope){filter=scope;saved()}}
  val items=visibleItems().filter{item->
   when(filter){
    "未整理"->isUnsorted(item)
    "相册索引"->item.albumUri.isNotEmpty()
    else->item.kind!="event"
   }
  }
  section(if(filter=="全部")"全部记忆" else filter,items.size.toString())
  when(filter){
   "未整理"->txt(content,"手选和自动索引的条目都按合集标签判断是否已整理。",12,false,muted)
   "相册索引"->txt(content,"这里显示全库索引中的照片。没有合集标签的照片也会出现在「未整理」。",12,false,muted)
  }
  if(items.isEmpty())empty(if(filter=="未整理")"没有待整理内容" else "这里还没有内容",
   if(filter=="未整理")"待整理内容会在这里汇总。" else "添加照片、截图、链接或文字，稍后都能搜索。"){importPage()}
  else items.forEach{memoryRow(it)}
 }

internal fun MainActivity.showCollection(name:String){val ms=collectionItems(name);frame(name,back=true,nav=false,backAction={home()});if(name=="人物")subtle(content,"按同一人分组"){groupedPhotos(PhotoGroupingWorker.FACE)};reminderButton(ReminderTarget("collection",name.hashCode().toLong(),name),name){showCollection(name)};txt(content,"${ms.size} 项记忆",13,false,muted);gap(content,10);if(ms.isEmpty())empty("这个合集还是空的",if(name in smartCollectionNames)"识别到对应人物、场景或物体后会自动出现在这里。" else "打开一条未整理内容，选择“整理到合集”。"){tab="已保存";filter="未整理";saved()}else ms.forEach{memoryRow(it)}}

// 将未整理的判定集中在一处，供列表筛选复用。
internal fun MainActivity.isUnsorted(m:Memory)=m.kind!="event"&&m.tags.isBlank()
internal fun MainActivity.tagsOf(item: Memory) = item.tags.split(Regex("[ ,，]+")).filter(String::isNotBlank)

internal fun MainActivity.collectionItems(name:String, items:List<Memory> = visibleItems()):List<Memory>{
  val terms=when(name){
   "人物"->listOf("people","person","human","woman","man","girl","boy","portrait","model","face","child","baby","fashion","clothing","dress","jeans","swimwear","beauty")
   "风景"->listOf("scenery","landscape","sky","beach","sea","ocean","flower","plant","field","mountain","sunset","nature","vacation")
   "建筑"->listOf("building","architecture","church","cathedral","tower","house","landmark","city","skyline")
   "动物"->listOf("animal","bird","insect","butterfly","dog","cat","fish","wing")
   "美食"->listOf("food","dish","dessert","bread","ingredient","tableware","cup","saucer","cookie","drink")
   else->emptyList()
  }
  return items.filter{m->name in tagsOf(m)||when(name){"文字图片"->m.kind=="photo"&&m.ocr.isNotBlank();in smartCollectionNames->m.kind=="photo"&&terms.any{db.normalize(m.labels+" "+m.labelsEn).contains(it)};else->false}}
 }
