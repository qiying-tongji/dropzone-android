// 合集首页与随机照片展示。
package com.bitocean.dropzone

import android.graphics.Color
import android.view.Gravity
import android.widget.ImageView
import android.widget.LinearLayout
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

internal fun MainActivity.home() {
    tab = "合集"
    homeDate = LocalDate.now()
    frame("DropZone"); pageRefresh={home()}
    val date = homeDate.format(DateTimeFormatter.ofPattern("M月d日  ·  EEEE", Locale.CHINA))
    txt(content,getString(R.string.home_screen_text_001, date),13,false,muted)
    gap(content,22)
    val items = visibleItems()
    val pictures = MemoryReview.eligible(items).filter { it.kind == "photo" }
    txt(content,getString(R.string.home_screen_text_002),14,true,blue).apply {
        setPadding(0,dp(8),0,dp(8))
        setOnClickListener { home() }
    }
    if (pictures.isEmpty()) {
        empty(getString(R.string.home_screen_text_003),getString(R.string.home_screen_text_004)) { importPage() }
    } else {
        val gallery = row(content).apply {
            gravity = Gravity.CENTER
            setPadding(dp(12),dp(22),dp(12),dp(24))
        }
        pictures.shuffled().take(2).forEachIndexed { index, photo ->
            val print = col(gallery).apply {
                layoutParams = LinearLayout.LayoutParams(dp((resources.configuration.screenWidthDp * .38).toInt().coerceAtMost(180)),-2)
                setPadding(dp(8),dp(8),dp(8),dp(8))
                background = shape(Color.WHITE,4)
                rotation = if (index == 0) -7f else 10f
                translationY = if (index == 0) -dp(6).toFloat() else dp(6).toFloat()
                setOnClickListener { detail(photo.id) }
            }
            thumbnail(print,photo,-1,132,2)
            gap(print,6)
            txt(print,photo.dateLabel,12,false,navy,Gravity.CENTER).maxLines = 1
        }
    }
    val heading = row(content)
    txt(heading,getString(R.string.home_screen_text_005),21,true).layoutParams = LinearLayout.LayoutParams(0,-2,1f)
    icon(heading,R.drawable.ic_add,48) { importPage() }.apply {
        contentDescription = getString(R.string.home_screen_text_006)
        setPadding(dp(12),dp(12),dp(12),dp(12))
    }
    val actions = row(content)
    chip(actions,getString(R.string.home_screen_text_007)) { filter="全部"; saved() }
    chip(actions,"未整理") { filter="未整理"; saved() }
    chip(actions,"地点") { groupedPhotos(PhotoGroupingWorker.PLACE) }
    gap(content,8)
    val captions = listOf(getString(R.string.home_screen_text_008),getString(R.string.home_screen_text_009),getString(R.string.home_screen_text_010),getString(R.string.home_screen_text_011),getString(R.string.home_screen_text_012),getString(R.string.home_screen_text_013))
    smartCollectionNames.forEachIndexed { index,name -> collectionRow(name, captions[index], items) }
    section(getString(R.string.home_screen_text_014))
    myCollectionNames.forEach { collectionRow(it,getString(R.string.home_screen_text_015),items) }
}

// 为照片预览绑定缩略图。
internal fun MainActivity.thumbnail(parent:LinearLayout, photo:Memory, width:Int, height:Int, radius:Int) {
    val image = ImageView(this).apply {
        scaleType = ImageView.ScaleType.CENTER_CROP
        background = shape(pale,radius)
        clipToOutline = true
    }
    parent.addView(image,LinearLayout.LayoutParams(if(width<0) -1 else dp(width),dp(height)))
    loadImage(image,photo.uri,dp(height)*2)
}

// 统一合集封面、数量与跳转入口。
private fun MainActivity.collectionRow(name:String, caption:String, items:List<Memory>) {
    val matches = collectionItems(name,items)
    val entry = row(content).apply {
        setPadding(0,dp(7),0,dp(7))
        setOnClickListener { showCollection(name) }
    }
    val cover = matches.firstOrNull { it.kind=="photo" && it.state!="unavailable" && !it.hidden }
    val radius = if(name=="人物") 24 else 12
    if(cover!=null) thumbnail(entry,cover,48,48,radius)
    else txt(entry,collectionIcon(name),18,true,blue,Gravity.CENTER).apply {
        background = shape(pale,radius)
        layoutParams = LinearLayout.LayoutParams(dp(48),dp(48))
    }
    val info = col(entry).apply {
        setPadding(dp(14),0,0,0)
        layoutParams = LinearLayout.LayoutParams(0,-2,1f)
    }
    txt(info,name,16,true)
    gap(info,4)
    txt(info,caption,12,false,muted)
    txt(entry,"${matches.size}     ›",14,false,muted)
}
