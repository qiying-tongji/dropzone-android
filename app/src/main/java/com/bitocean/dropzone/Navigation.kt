// 连接主页面、顶栏操作与底部导航。
package com.bitocean.dropzone

import android.graphics.Color
import android.graphics.Typeface
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import java.time.LocalDate
import java.time.format.DateTimeFormatter

// 根据当前标签重新显示对应页面。
internal fun MainActivity.render() {
    when (tab) {
        "搜索" -> search()
        "流沙" -> flow()
        "设置" -> settings()
        "已保存" -> saved()
        else -> home()
    }
}

internal fun MainActivity.headerAction(top: LinearLayout, title: String) {
    when (title) {
        "DropZone" -> txt(top,"＋ 添加资料",14,true,blue,Gravity.CENTER).apply {
            minimumHeight=dp(48)
            setPadding(dp(10),0,dp(10),0)
            setOnClickListener { importPage() }
        }
        "流沙" -> txt(top, LocalDate.now().format(DateTimeFormatter.ofPattern("MM / dd")), 16, false, muted)
        "记忆搜索" -> icon(top, R.drawable.ic_add, 44) { importPage() }.apply {
            contentDescription = getString(R.string.home_screen_text_006)
            setPadding(dp(10),dp(10),dp(10),dp(10))
        }
    }
}

// 将选中态与切换行为集中在底栏。
internal fun MainActivity.bottomNav() {
    root.addView(View(this).apply { setBackgroundColor(line) }, LinearLayout.LayoutParams(-1,dp(1)))
    val navigation = row(root).apply { setPadding(0,dp(8),0,dp(8)) }
    val destinations = listOf("合集" to R.drawable.ic_collection, "搜索" to R.drawable.ic_search,
        "流沙" to R.drawable.ic_sands, "设置" to R.drawable.ic_settings)
    for ((label, drawable) in destinations) {
        val selected = tab == label
        val tint = if (selected) Color.WHITE else muted
        val button = row(navigation).apply {
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(0,dp(48),1f)
            if (selected) background = shape(navy,24)
            isSelected = selected
            setOnClickListener { tab = label; render() }
        }
        icon(button,drawable,18,tint)
        txt(button,"  $label",12,false,tint)
    }
}
