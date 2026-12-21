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

    gap(content,16)
    if(!prefs.getBoolean("review",true))settingRow("年度回顾","按年份查看记录"){annualReview()}
    if (prefs.getBoolean("review",true)) {
        val past = MemoryReview.anniversary(items,LocalDate.now(),uiData.attachments)
        if(past.isEmpty()) {
            settingRow("年度回顾","往年今天还没有记录，看看这一年"){annualReview()}
        } else {
        val panel = card(content,18).apply { background = shape(getColor(R.color.review_surface),20) }
        val strip = row(panel)
        val info = col(strip).apply { layoutParams = LinearLayout.LayoutParams(0,-2,1f) }

        txt(info,"那年今日",24,true)
        gap(info,12)
        txt(info,past.firstOrNull()?.title ?: getString(R.string.flow_screen_text_002),14).maxLines = 2
        past.firstOrNull { it.kind=="photo" }?.let { photo ->
            val print = col(strip).apply {
                background = shape(Color.WHITE,3)
                rotation = 6f
                setPadding(dp(6),dp(6),dp(6),dp(12))
            }
            thumbnail(print,photo,88,104,2)
        }
        strip.setOnClickListener { anniversaryPage() }
        gap(panel,18)
        txt(panel,getString(R.string.flow_screen_text_003),14,true).setOnClickListener { annualReview() }
    }
    }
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
