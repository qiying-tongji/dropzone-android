// 流沙页集中展示回顾、提醒、日记与事件。
package com.bitocean.dropzone

import android.graphics.Color
import android.widget.LinearLayout
import java.time.LocalDate

internal fun MainActivity.flow() {
    tab = "流沙"
    frame("流沙"); pageRefresh={flow()}
    refreshReviewPage = { flow() }
    val items = visibleItems()
    val actions=row(content)
    fun action(name:String,primary:Boolean=false,click:()->Unit){
        txt(actions,name,14,true,if(primary)Color.WHITE else navy,android.view.Gravity.CENTER).apply {
            background=shape(if(primary)navy else pale,16)
            layoutParams=LinearLayout.LayoutParams(0,dp(48),1f).apply { setMargins(dp(2),0,dp(2),0) }
            setOnClickListener { click() }
        }
    }
    action("写日记",true){edit("journal")}
    action("新建事件"){edit("event")}
    action("提醒"){reminderList()}

    gap(content,14)
    if(prefs.getBoolean("review",true)) anniversaryCard(items)
    settingRow("年度回顾","按年份浏览照片和往事"){annualReview()}
    settingRow("我的主题","把多次旅行、演出等事件放在一起"){memorySands()}
    val entries=items.storyEntries()
    val bar=row(content).apply { setPadding(0,dp(12),0,0) }
    txt(bar,"日记与事件",19,true).layoutParams=LinearLayout.LayoutParams(0,-2,1f)
    if(entries.isNotEmpty())txt(bar,"查看全部 ("+entries.size+")  ›",14,true,blue,android.view.Gravity.CENTER).apply {
        minHeight=dp(48)
        setOnClickListener { storyList() }
    }
    if(entries.isEmpty()) txt(content,"写一篇日记，或新建事件把照片和日记放在一起。",14,false,muted)
    entries.take(3).forEach { memoryRow(it) }
}

private fun MainActivity.storyList(filter:String="全部"){
    frame("日记与事件",true,false){flow()}
    pageRefresh={storyList(filter)}
    val tabs=row(content)
    listOf("全部","日记","事件").forEach { name ->
        chip(tabs,name,name==filter){storyList(name)}
    }
    gap(content,8)
    val entries=visibleItems().storyEntries().filter {
        filter=="全部" || it.kind==if(filter=="日记") "journal" else "event"
    }
    if(entries.isEmpty())txt(content,"暂无"+filter,15,false,muted)
    else memoryList(entries,back={storyList(filter)})
}

internal fun List<Memory>.storyEntries() = filter { it.kind=="journal" || it.kind=="event" }
    .sortedWith(compareByDescending<Memory> { it.occurredDate.ifBlank { it.date.ifBlank { it.addedDate } } }
        .thenByDescending { it.id })

private fun MainActivity.anniversaryCard(items:List<Memory>) {
    val today=LocalDate.now()
    val past=MemoryReview.anniversary(items,today,uiData.attachments)
    val fallback=if(past.isEmpty()) MemoryReview.eligible(items).filter {
        it.kind=="photo" && MemoryReview.date(it,MemoryReview.Basis.OCCURRED)?.year?.let { year -> year<today.year }==true
    }.sortedByDescending { it.occurredDate }.take(2) else emptyList()
    val entries=past.ifEmpty { fallback }
    val panel=card(content,16).apply { background=shape(pale,20) }
    val strip=row(panel)
    val info=col(strip).apply { layoutParams=LinearLayout.LayoutParams(0,-2,1f) }
    txt(info,"那年今日",21,true)
    gap(info,6)
    val note=when {
        past.isNotEmpty() -> today.monthValue.toString()+" 月 "+today.dayOfMonth+" 日 · "+past.size+" 条回忆"
        fallback.isNotEmpty() -> "往年今天暂无记录，看看其他日子的旧照"
        else -> "往年今天暂无记录"
    }
    txt(info,note,13,false,muted)
    val covers=entries.mapNotNull { if(it.kind=="photo")it else coverOf(it,true) }.distinctBy { it.id }.take(2)
    if(covers.isNotEmpty()){
        val stack=android.widget.FrameLayout(this)
        strip.addView(stack,LinearLayout.LayoutParams(dp(if(covers.size>1)144 else 104),dp(126)))
        covers.reversed().forEachIndexed { i, photo ->
            val print=col().apply {
                rotation=if(i==0) 7f else -6f
                setPadding(dp(5),dp(5),dp(5),dp(8))
                background=shape(Color.WHITE,3)
                elevation=dp(2).toFloat()
            }
            thumbnail(print,photo,76,76,1)
            gap(print,4)
            if(i==0 && covers.size>1) gap(print,14)
            else txt(print,photo.occurredDate,11,false,navy,android.view.Gravity.CENTER)
            stack.addView(print,android.widget.FrameLayout.LayoutParams(-2,-2,
                android.view.Gravity.CENTER_VERTICAL or (if(i==0) android.view.Gravity.END else android.view.Gravity.START)).apply {
                setMargins(dp(8),0,dp(8),0)
            })
        }
    } else if(past.isNotEmpty()) txt(info,past.first().title,15,true).maxLines=2
    gap(info,10)
    txt(info,when { past.isNotEmpty()->"查看回忆  ›";fallback.isNotEmpty()->"翻看旧照  ›";else->"写下今天  ›" },14,true,blue)
    panel.setOnClickListener {
        when {
            past.isNotEmpty()->anniversaryPage()
            fallback.isNotEmpty()->{
                frame("往年旧照",true,false){flow()}
                memoryList(fallback,review=true,back={flow()})
            }
            else->edit("journal")
        }
    }
}
