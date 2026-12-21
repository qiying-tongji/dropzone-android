package com.bitocean.dropzone.ai

import android.widget.*
import android.graphics.drawable.GradientDrawable
import android.text.format.Formatter
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import android.view.Gravity

internal fun LocalModelsActivity.modelCards(root: LinearLayout, downloads: ModelDownloads) {
    fun dp(v:Int) = (resources.displayMetrics.density*v).toInt()
    fun label(title:String,size:Int) = TextView(this).apply {
        text = title
        textSize = size.toFloat()
        setTextColor(if(size>15) 0xff242321.toInt() else 0xff645f56.toInt())
        setPadding(0,dp(4),0,dp(4))
    }
    val wifi = Switch(this).apply {
        text = "仅允许 Wi-Fi 下载"
        minHeight = dp(48)
        isChecked = downloads.wifiOnly
        setOnCheckedChangeListener { _,on -> downloads.wifiOnly = on }
    }
    val space = label("",14)
    for (kind in ModelKind.values()) {
        val basic = kind == ModelKind.Embedding
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16),dp(12),dp(16),dp(12))
            background = GradientDrawable().apply {
                setColor(-1)
                cornerRadius = dp(18).toFloat()
                setStroke(dp(1),0xffe8e4db.toInt())
            }
        }
        root.addView(box,LinearLayout.LayoutParams(-1,-2).apply { topMargin=dp(10) })
        box.addView(label(if(basic) "本机语义检索" else "图片理解与记忆助手",18).apply {
            setTypeface(typeface,android.graphics.Typeface.BOLD)
        })
        box.addView(label(if(basic) "388 MB  ·  按内容查找照片和文字" else "2.48 GB  ·  图片描述与连续追问，需基础模型",14))
        val row = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        box.addView(row)
        val status = label("",14)
        row.addView(status,LinearLayout.LayoutParams(0,-2,1f))
        val button = Button(this).apply {
            minWidth = dp(104)
            minHeight = dp(48)
            setTextColor(-1)
            background = GradientDrawable().apply {
                setColor(0xff272522.toInt())
                cornerRadius = dp(24).toFloat()
            }
            setOnClickListener {
                if(downloads.state.value.busy) downloads.pause() else downloads.start(kind)
            }
        }
        row.addView(button)
        lifecycleScope.launch {
            downloads.state.collect { state ->
                val ready = downloads.runtime.present(kind)
                val active = state.kind == kind
                val size = downloads.partial(kind).length()
                status.text = when {
                    ready -> "已安装"
                    active -> state.label
                    size > 0 -> "已暂停 · "+Formatter.formatShortFileSize(this@modelCards,size)
                    else -> "未下载"
                }
                button.text = when {
                    ready -> "已就绪"
                    active && state.busy -> "暂停"
                    size > 0 -> "继续下载"
                    else -> "联网下载"
                }
                button.isEnabled = !ready && (!state.busy || active)
                button.alpha = if(button.isEnabled) 1f else 0.45f
                wifi.isEnabled = !state.busy
                space.text = "模型占用  "+Formatter.formatShortFileSize(this@modelCards,downloads.used())+
                    "    可用  "+Formatter.formatShortFileSize(this@modelCards,filesDir.usableSpace)
            }
        }
    }
    root.addView(wifi)
    root.addView(space)
    root.addView(label("从 HF Mirror 或 Hugging Face 下载。安装后请开启智能整理。高级模型运行时另需约 3 GB 可用空间。",13))
}
