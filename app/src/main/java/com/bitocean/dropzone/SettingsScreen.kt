// 管理相册、识别与本地数据选项。
package com.bitocean.dropzone

import android.app.*
import android.content.*
import android.graphics.*
import android.os.*
import android.view.*
import android.widget.*

import android.content.res.ColorStateList
import android.text.format.Formatter
import com.bitocean.dropzone.ai.LocalModelsActivity

internal fun Switch.styleToggle(label:String) {
    val unit=context.resources.displayMetrics.density
    fun px(v:Int)=(v*unit).toInt()
    contentDescription=label
    showText=false
    splitTrack=false
    switchMinWidth=px(46)
    minHeight=px(48)
    minWidth=px(52)
    val track=android.graphics.drawable.GradientDrawable().apply {
        cornerRadius=px(16).toFloat()
        setSize(px(46),px(26))
        setColor(Color.WHITE)
    }
    trackDrawable=track
    thumbDrawable=object:android.graphics.drawable.Drawable() {
        val paint=android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { color=Color.WHITE }
        override fun getIntrinsicWidth()=px(26)
        override fun getIntrinsicHeight()=px(26)
        override fun draw(canvas:Canvas){
            canvas.drawCircle(bounds.exactCenterX(),bounds.exactCenterY(),px(10).toFloat(),paint)
        }
        override fun setAlpha(alpha:Int){paint.alpha=alpha}
        override fun setColorFilter(filter:ColorFilter?){paint.colorFilter=filter}
        override fun getOpacity()=PixelFormat.TRANSLUCENT
    }
    thumbTintList=ColorStateList.valueOf(Color.WHITE)
    trackTintList=ColorStateList(arrayOf(intArrayOf(android.R.attr.state_checked),intArrayOf()),
        intArrayOf(0xff77562e.toInt(),0xffbab8b4.toInt()))
}

private fun MainActivity.group(title:String):LinearLayout {
    gap(content,12)
    txt(content,title,13,true,blue).setPadding(dp(5),0,0,dp(2))
    return card(content,0).apply { elevation=0f }
}

private fun MainActivity.option(box:LinearLayout,title:String,sub:String="",checked:Boolean?=null,
    action:String?=null,danger:Boolean=false,click:()->Unit) {
    if(box.childCount>0) box.addView(View(this).apply {
        setBackgroundColor(line)
    },LinearLayout.LayoutParams(-1,dp(1)).apply { marginStart=dp(15);marginEnd=dp(15) })
    val bar=row(box).apply {
        setPadding(dp(15),dp(7),dp(10),dp(7))
        minimumHeight=dp(54)
    }
    val info=col(bar).apply { layoutParams=LinearLayout.LayoutParams(0,-2,1f) }
    txt(info,title,15,true,if(danger)red else navy)
    if(sub.isNotBlank()){
        gap(info,4)
        txt(info,sub,12,false,muted)
    }
    when {
        checked!=null -> bar.addView(Switch(this).apply {
            styleToggle(title)
            isChecked=checked
            setOnCheckedChangeListener { _,next ->
                if(next!=checked) {
                    // 确认和授权成功后才由持久化状态更新开关。
                    isChecked=checked
                    click()
                }
            }
        })
        action!=null -> txt(bar,action,13,true,if(danger)red else blue,Gravity.CENTER).apply {
            minimumHeight=dp(48); minimumWidth=dp(62)
            background=shape(pale,18)
            isFocusable=true
            setOnClickListener { click() }
        }
        else -> {
            txt(bar,"›",23,false,muted).setPadding(dp(10),0,dp(5),0)
            bar.isFocusable=true
            bar.setOnClickListener { click() }
        }
    }
}

private fun MainActivity.modelSettings() {
    startActivity(Intent(this,LocalModelsActivity::class.java))
}

internal fun MainActivity.settings(){
    tab="设置"
    frame("设置与隐私")
    pageRefresh={settings()}
    val album=group("相册")
    val auto=photos.autoAdd()
    option(album,"自动添加照片",when {
        auto -> "新照片自动加入，无需手动导入。关闭后保留已有照片。"
        photos.albumActive() -> "已暂停，之前添加的照片仍可查看"
        else -> "开启后会添加相册中的现有和新增照片"
    },auto) {
        if(auto) {
            prefs.edit().putBoolean("album_paused",true)
                .putLong("album_cycle",prefs.getLong("album_cycle",0)+1).apply()
            rescanRequested=false
            settings()
        } else if(photos.albumActive()) startAlbum() else enableAlbum()
    }


    if(!auto) option(album,"手动添加照片","可一次选择多张",action="选择"){pick()}

    val search=group("搜索与识别")
    val recognition=prefs.getBoolean("ocr",false)
    option(search,"自动识别照片","识别文字和物体，方便搜索和分类",recognition) {
        if(recognition) disableOcr() else consentOcr {
            visibleItems().filter { it.kind=="photo" && (it.ocrState in listOf("pending","failed") ||
                it.labelState in listOf("pending","failed")) }.forEach { ocr(it.id) }
            settings()
        }
    }
    option(search,"智能搜索与对话",if(localAi.enabled)"已开启智能搜索" else "用一句话描述你想找的照片"){modelSettings()}

    option(group("记忆回顾"),"那年今日","在记忆流沙中回顾往年的今天",prefs.getBoolean("review",true)){
        prefs.edit().putBoolean("review",!prefs.getBoolean("review",true)).apply()
        settings()
    }
    val data=group("数据与隐私")
    option(data,"最近删除","${uiData.trashCount} 项 · 保留 30 天"){trashPage()}
    option(data,"存储与数据管理"){storageSettings()}
    option(data,"隐私说明"){
        AlertDialog.Builder(this).setTitle("隐私说明").setMessage(R.string.ai_privacy_policy)
            .setPositiveButton("知道了",null).show()
    }
}

private fun MainActivity.confirmSetting(title:String,message:String,confirm:String,run:()->Unit){
    AlertDialog.Builder(this).setTitle(title).setMessage(message).setNegativeButton("取消",null)
        .setPositiveButton(confirm){_,_->run()}.show()
}

internal fun MainActivity.storageSettings(){
    frame("存储与数据管理",true,false){settings()}
    val models=group("智能搜索")
    option(models,"管理下载与对话","下载文件 "+Formatter.formatShortFileSize(this,localAi.downloads.used())+"，可单独移除或清除搜索数据与对话"){modelSettings()}
    val data=group("照片与资料")
    option(data,"清除照片识别结果","保留原图、手动标签和智能搜索设置",action="清除"){
        confirmSetting("清除识别结果？","将关闭自动识别，删除识别的文字和自动标签。重新开启后可以再次识别。","确认清除"){clearOcr()}
    }
    if(photos.albumActive()) option(data,"移除自动添加的照片","同时停止自动添加，不删除手机原图",action="移除",danger=true){disableAlbum()}
    option(group("危险操作"),"清空资料库","包括最近删除和日记，清空后无法恢复",action="清空",danger=true){confirmClear()}
}

// 统一设置项的说明和操作入口。
internal fun MainActivity.settingRow(title:String,sub:String,click:()->Unit){val r=row(content).apply{setPadding(dp(4),dp(9),dp(4),dp(9))
  setOnClickListener{click()}}
  val info=col(r).apply{layoutParams=LinearLayout.LayoutParams(0,-2,1f)}
  txt(info,title,14,false)
  gap(info,5)
  txt(info,sub,12,false,muted)
  txt(r,"›",26,false,muted)
  content.addView(View(this).apply{setBackgroundColor(line)},LinearLayout.LayoutParams(-1,dp(1)))}
