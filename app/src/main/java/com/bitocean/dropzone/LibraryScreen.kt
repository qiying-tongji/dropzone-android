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
  frame("已保存",true,false,backAction={home()}); pageRefresh={saved()}
  subtle(row(content),getString(R.string.library_screen_text_001)){importPage()}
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
  section(if(filter=="全部")getString(R.string.library_screen_text_002) else filter,items.size.toString())
  when(filter){
   "未整理"->txt(content,getString(R.string.library_screen_text_003),12,false,muted)
   "相册索引"->txt(content,getString(R.string.library_screen_text_004),12,false,muted)
  }
  if(items.isEmpty())empty(if(filter=="未整理")getString(R.string.library_screen_text_005) else getString(R.string.library_screen_text_006),
   if(filter=="未整理")getString(R.string.library_screen_text_007) else getString(R.string.library_screen_text_008)){importPage()}
  else memoryList(items)
 }

internal fun MainActivity.showCollection(name:String){val ms=collectionItems(name);frame(name,back=true,nav=false,backAction={home()}); pageRefresh={showCollection(name)};if(name=="人物")subtle(content,getString(R.string.library_screen_text_009)){groupedPhotos(PhotoGroupingWorker.FACE)};reminderButton(ReminderTarget("collection",name.hashCode().toLong(),name),name){showCollection(name)};txt(content,getString(R.string.library_screen_text_010, ms.size),13,false,muted);gap(content,10);if(ms.isEmpty())empty(getString(R.string.library_screen_text_011),if(name in smartCollectionNames)getString(R.string.library_screen_text_012) else getString(R.string.library_screen_text_013)){tab="已保存";filter="未整理";saved()}else memoryList(ms,back={showCollection(name)})}

// 将未整理的判定集中在一处，供列表筛选复用。
internal fun MainActivity.isUnsorted(m:Memory)=m.kind!="event"&&m.tags.isBlank()
internal fun MainActivity.tagsOf(item: Memory) = collectionTags(item)

internal fun MainActivity.collectionItems(name:String, items:List<Memory> = visibleItems()):List<Memory>{
  return matchingCollection(name,items)
}
