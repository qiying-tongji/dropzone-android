package com.bitocean.dropzone

import android.app.AlertDialog
import java.time.LocalDate

internal fun MainActivity.memorySands() {
    frame("我的主题", back=true, nav=false, backAction={flow()})
    pageRefresh = { memorySands() }
    val themes = uiExtras.themes()
    primary(content, "新建主题") { askName("主题名称") { name ->
        performData({ extras.saveTheme(name) }) { memorySands() }
    } }
    if (themes.isEmpty()) txt(content, "把多次旅行放进同一个主题，按时间回顾。", 14, false, muted)
    for ((id, name) in themes) {
        val tile = card(content)
        txt(tile, name, 17, true)
        txt(tile, uiExtras.themeEvents(id).size.toString() + " 个事件", 13, false, muted)
        tile.setOnClickListener { memoryTheme(id) }
    }
}

private fun MainActivity.chooseEvents(id: Long) {
    val events = visibleItems().filter { it.kind == "event" }.sortedByDescending { it.occurredDate }
    if (events.isEmpty()) {
        AlertDialog.Builder(this).setTitle("还没有事件").setMessage("新建并保存后会自动加入当前主题。")
            .setNegativeButton("取消", null).setPositiveButton("新建事件") { _, _ ->
                edit("event") { event -> performData({ extras.setThemeEvents(id, (extras.themeEvents(id) + event)) }) { memoryTheme(it) } }
            }.show()
        return
    }
    val selected = uiExtras.themeEvents(id).map { it.toString() }.toSet()
    pickCards("管理主题中的事件", events.map { pickOption(it).copy(caption=it.title + " · " + it.occurredDate) }, selected) { chosen ->
        performData({
            extras.setThemeEvents(id, chosen.map { it.toLong() }.toSet())
        }) { memoryTheme(it) }
    }
}

private fun MainActivity.memoryTheme(id: Long) {
    val name = uiExtras.themes().firstOrNull { it.first == id }?.second ?: return memorySands()
    frame(name, back=true, nav=false, backAction={memorySands()})
    pageRefresh = { memoryTheme(id) }
    primary(content,"管理主题中的事件") { chooseEvents(id) }
    txt(content,"取消勾选只会从主题移除，原事件仍保留。",13,false,muted)
    val ids = uiExtras.themeEvents(id)
    for (event in visibleItems().filter { it.kind=="event" && it.id in ids }.sortedByDescending { it.occurredDate }) {
        val tile = card(content)
        txt(tile,event.title,17,true)
        val day = runCatching { LocalDate.parse(event.occurredDate) }.getOrNull()
        txt(tile,if (day == null) "日期待补充" else day.toString() + " · " + eventDistance(day),13,false,muted)
        tile.setOnClickListener { detail(event.id,back={memoryTheme(id)}) }
    }
    topAction("⋯"){ anchor ->
        actionMenu(anchor,listOf<Pair<String,()->Unit>>(
            "重命名主题" to { askName("重命名主题",name) { value ->
        performData({ extras.saveTheme(value,id) }) { memoryTheme(id) }
    } }
    , "删除主题" to {
        AlertDialog.Builder(this).setTitle("移入最近删除？").setMessage("主题保留 30 天。事件、资料和提醒不受影响。")
            .setNegativeButton("取消",null).setPositiveButton("删除") { _,_ ->
                performData({ TrashBin(db).move(id,true) }) { memorySands() }
            }.show()
    }))
    }
}

private fun MainActivity.eventDistance(day: LocalDate): String {
  val delta = java.time.temporal.ChronoUnit.DAYS.between(LocalDate.now(), day)
  return when {
   delta > 0 -> getString(R.string.theme_screen_text_011, delta)
   delta < 0 -> getString(R.string.theme_screen_text_012, -delta)
   else -> getString(R.string.theme_screen_text_013)
  }
 }
