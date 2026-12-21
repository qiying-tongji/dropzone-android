// 资料列表、合集浏览与分类筛选。
package com.bitocean.dropzone

import android.app.*
import android.content.*
import android.graphics.*
import android.os.*
import android.view.*
import android.widget.*

internal fun MainActivity.openLibrary(){
    filter="全部"
    unclassifiedOnly=false
    saved()
}

private val libraryTypes = linkedMapOf("全部" to "", "照片" to "photo", "日记" to "journal",
    "事件" to "event", "链接" to "link", "文字" to "text")

internal fun MainActivity.saved(){
    tab="已保存"
    frame("资料库",true,false,backAction={home()})
    pageRefresh={saved()}
    topAction("添加"){importPage()}
    val controls=row(content)
    txt(controls,if(filter=="全部") "全部类型  ▾" else "$filter  ▾",16,true,navy,Gravity.CENTER_VERTICAL).apply {
        layoutParams=LinearLayout.LayoutParams(0,-2,1f)
        minHeight=dp(48)
        isFocusable=true
        setOnClickListener { anchor ->
            actionMenu(anchor,libraryTypes.keys.map { type ->
                (if(type=="全部") "全部类型" else type) to {
                    filter=type
                    if(type=="事件") unclassifiedOnly=false
                    saved()
                }
            })
        }
    }
    if(filter!="事件") controls.addView(CheckBox(this).apply {
        text="仅看未分类"
        textSize=14f
        minHeight=dp(48)
        buttonTintList=android.content.res.ColorStateList.valueOf(blue)
        setTextColor(navy)
        isChecked=unclassifiedOnly
        setOnCheckedChangeListener { _,checked -> unclassifiedOnly=checked; saved() }
    })
    if(unclassifiedOnly) txt(content,"这里只显示还没加入个人合集的资料。",13,false,muted)
    val kind=libraryTypes[filter].orEmpty()
    fun currentItems()=visibleItems().filter { item ->
        (kind.isEmpty() || item.kind==kind) && (!unclassifiedOnly || isUnsorted(item))
    }
    val items=currentItems()
    if(items.isEmpty()){
        gap(content,24)
        if(unclassifiedOnly || filter!="全部"){
            txt(content,if(unclassifiedOnly) "没有未分类的资料" else "暂无"+filter,16,true)
            gap(content,12)
            subtle(content,"查看全部资料"){openLibrary()}
        } else empty("资料库还是空的","添加照片、链接或文字，留住想记住的内容。"){importPage()}
        return
    }
    if(items.none { it.kind=="photo" }) txt(content,"共 "+items.size+" 项",13,false,muted)
    memoryList(items,refreshItems=::currentItems)
}

internal fun MainActivity.showCollection(name:String, returnTo:()->Unit={home()}){
    val items=collectionItems(name)
    frame(name,true,false,returnTo)
    pageRefresh={showCollection(name,returnTo)}
    val target=ReminderTarget("collection",name.hashCode().toLong(),name)
    topAction("⋯"){ anchor ->
        val reminder = if(uiExtras.reminder(target)==null)"设提醒" else "管理提醒"
        actionMenu(anchor,listOf(reminder to {manageReminder(target,name){showCollection(name,returnTo)}}))
    }
    if(name=="人物")subtle(content,getString(R.string.library_screen_text_009)){groupedPhotos(PhotoGroupingWorker.FACE)}
    if(name !in smartCollectionNames) {
        topAction("添加"){
            val options=accessibleMemories().filter { name !in tagsOf(it) && !it.hidden }
            if (options.isEmpty()) { toast("没有其他可添加的资料"); return@topAction }
            pickCards("添加到「$name」",options.map(::pickOption),emptySet()){keys->
                performData({
                    keys.mapNotNull { it.toLongOrNull() }.forEach { id ->
                        db.get(id)?.let { appContainer.items.tags(id,(tagsOf(it)+name).distinct().joinToString(" ")) }
                    }
                }){ showCollection(name,returnTo) }
            }
        }
    }
    if(items.isEmpty())txt(content,if(name in smartCollectionNames)"还没有符合条件的照片" else "点右上角「添加」，把资料放进这个合集。",14,false,muted)
    else memoryList(items,back={showCollection(name,returnTo)},refreshItems={collectionItems(name)})
}

// 将未分类的判定集中在一处，供列表筛选复用。
internal fun MainActivity.isUnsorted(m:Memory)=m.kind!="event"&&m.tags.isBlank()
internal fun MainActivity.tagsOf(item: Memory) = collectionTags(item)

internal fun MainActivity.collectionItems(name:String, items:List<Memory> = visibleItems()):List<Memory>{
  return matchingCollection(name,items)
}
