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
    txt(content,getString(R.string.flow_screen_text_001),13,false,muted)
    gap(content,16)
    if (prefs.getBoolean("review",true)) {
        val past = MemoryReview.anniversary(items,LocalDate.now(),uiData.attachments)
        val panel = card(content,18).apply { background = shape(getColor(R.color.review_surface),20) }
        val strip = row(panel)
        val info = col(strip).apply { layoutParams = LinearLayout.LayoutParams(0,-2,1f) }
        txt(info,"ON THIS DAY",11,false,muted)
        gap(info,12)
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
    val pair = row(content)
    // 统一各入口的图标、说明和点击行为。
    fun tile(drawable:Int, title:String, note:String, action:()->Unit) {
        val box = card(pair).apply {
            layoutParams = LinearLayout.LayoutParams(0,-2,1f).apply { setMargins(dp(3),dp(10),dp(3),dp(10)) }
            setOnClickListener { action() }
        }
        icon(box,drawable,22)
        gap(box,18)
        txt(box,title,18,true)
        gap(box,12)
        txt(box,note,12,false,muted)
    }
    tile(R.drawable.ic_sands,"记忆提醒",getString(R.string.flow_screen_text_004)) { reminderList() }
    tile(R.drawable.ic_note,"日记",getString(R.string.flow_screen_text_005)) { edit("journal") }
    subtle(content,getString(R.string.flow_screen_text_006)) { memorySands() }
    section("事件")
    subtle(content,getString(R.string.flow_screen_text_007)) { edit("event") }
    items.filter { it.kind=="event" }.forEach { memoryRow(it) }
    section(getString(R.string.flow_screen_text_008))
    items.filter { it.kind=="journal" }.forEach { memoryRow(it) }
}
