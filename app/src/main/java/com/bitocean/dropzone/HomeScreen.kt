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
    txt(content,"随机回顾   ↻",14,true,blue).apply {
        setPadding(0,dp(8),0,dp(8))
        minHeight=dp(48)
        gravity=Gravity.CENTER_VERTICAL
        setOnClickListener { homePictures=emptyList(); home() }
    }
    if (pictures.isEmpty()) {
        empty(getString(R.string.home_screen_text_003),getString(R.string.home_screen_text_004)) { importPage() }
    } else {
        val gallery = row(content).apply {
            gravity = Gravity.CENTER
            setPadding(0,dp(22),0,dp(24))
        }
        val current=pictures.associateBy { it.id }
        val keep=homePictures.mapNotNull(current::get)
        val selection=keep+pictures.filterNot { it.id in homePictures }.shuffled().take(2-keep.size)
        homePictures=selection.map { it.id }
        selection.forEachIndexed { index, photo ->
            val print = col(gallery).apply {
                layoutParams = LinearLayout.LayoutParams(dp((resources.configuration.screenWidthDp * .38).toInt().coerceAtMost(184)),-2).apply {
                    setMargins(dp(2),dp(3),dp(2),dp(3))
                }
                setPadding(dp(8),dp(8),dp(8),dp(8))
                background = shape(Color.WHITE,4)
                rotation = if (index == 0) -7f else 10f
                translationY = if (index == 0) -dp(6).toFloat() else dp(6).toFloat()
                elevation = dp(1).toFloat()
                setOnClickListener { detail(photo.id) }
            }
            thumbnail(print,photo,-1,132,2)
            gap(print,6)
            txt(print,photo.dateLabel,12,false,navy,Gravity.CENTER).maxLines = 1
        }
    }
    val library=row(content).apply {
        setPadding(dp(16),dp(14),dp(16),dp(14))
        background=shape(Color.WHITE,16,line)
        isFocusable=true
        setOnClickListener { openLibrary() }
    }
    icon(library,R.drawable.ic_library_grid,26,blue)
    val label=col(library).apply {
        layoutParams=LinearLayout.LayoutParams(0,-2,1f).apply { marginStart=dp(14) }
    }
    txt(label,"资料库",17,true)
    gap(label,3)
    txt(label,"照片、日记、事件、链接和文字",13,false,muted)
    txt(library,items.size.toString()+" 项  ›",14,true,blue)
    gap(content,10)
    val heading=row(content)
    txt(heading,"我的合集",18,true).layoutParams=LinearLayout.LayoutParams(0,-2,1f)
    txt(heading,"＋ 新建合集",14,true,blue,Gravity.CENTER).apply {
        minimumHeight=dp(48)
        setOnClickListener { askName("新建合集") { raw ->
            val name=raw.trim()
            when {
                name.isBlank() || name.any { it.isWhitespace() || it in ",，" } -> toast("合集名不能包含空格或逗号")
                name in smartCollectionNames || name in myCollectionNames -> showCollection(name)
                else -> {
                    prefs.edit().putStringSet("collections",prefs.getStringSet("collections",emptySet()).orEmpty()+name).apply()
                    showCollection(name)
                }
            }
        } }
    }
    val personal=myCollectionNames.filter { it in prefs.getStringSet("collections",emptySet()).orEmpty() || collectionItems(it,items).isNotEmpty() }
    if(personal.isEmpty())txt(content,"按旅行、工作等主题整理照片和日记",13,false,muted)
    personal.forEach { collectionRow(it,"",items) }
    section("自动分类")
    val places=row(content).apply {
        setPadding(0,dp(7),0,dp(7))
        isFocusable=true
        setOnClickListener { groupedPhotos(PhotoGroupingWorker.PLACE) }
    }
    icon(places,R.drawable.ic_place_pin,48,blue).apply {
        background=shape(pale,12)
        setPadding(dp(10),dp(10),dp(10),dp(10))
    }
    val placeLabel=col(places).apply {
        layoutParams=LinearLayout.LayoutParams(0,-2,1f).apply { marginStart=dp(14) }
    }
    txt(placeLabel,"地点",16,true)
    gap(placeLabel,4)
    txt(placeLabel,"按拍摄地点浏览照片",13,false,muted)
    txt(places,"›",16,false,muted)
    val captions = listOf(getString(R.string.home_screen_text_008),getString(R.string.home_screen_text_009),getString(R.string.home_screen_text_010),getString(R.string.home_screen_text_011),getString(R.string.home_screen_text_012),getString(R.string.home_screen_text_013))
    smartCollectionNames.forEachIndexed { index,name -> collectionRow(name, captions[index], items) }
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
    if(caption.isNotBlank()){ gap(info,4);txt(info,caption,13,false,muted) }
    txt(entry,"${matches.size}     ›",14,false,muted)
}
