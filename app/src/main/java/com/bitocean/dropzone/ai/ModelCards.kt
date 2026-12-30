package com.bitocean.dropzone.ai

import android.widget.*
import android.graphics.drawable.GradientDrawable
import android.text.format.Formatter
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import android.view.Gravity
import android.view.View
import com.bitocean.dropzone.styleToggle

internal fun LocalModelsActivity.modelCards(root: LinearLayout, downloads: ModelDownloads, basicSwitch: Switch,
                                           descriptionSwitch: Switch, tier: AiTier) {
    fun dp(v:Int) = (resources.displayMetrics.density*v).toInt()
    fun label(title:String,size:Int) = TextView(this).apply {
        text = title
        textSize = size.toFloat()
        setTextColor(if(size>15) 0xff242321.toInt() else 0xff645f56.toInt())
        setPadding(0,dp(4),0,dp(4))
    }
    val wifi = Switch(this).apply {
        styleToggle("仅使用 Wi-Fi 下载")
        minHeight = dp(48)
        isChecked = downloads.wifiOnly
        setOnCheckedChangeListener { _,on -> downloads.wifiOnly = on }
    }
    val space = label("",14)
    for (kind in ModelKind.values()) {
        val basic = kind == ModelKind.Embedding
        val supported = tier.supports(kind)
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
        box.addView(label(if(basic) "基础搜索" else "照片描述与对话",18).apply {
            setTypeface(typeface, android.graphics.Typeface.BOLD)
        })
        box.addView(label(when {
            !supported -> "本机暂不支持此模型，已下载的文件可自行移除。"
            basic -> "388 MB  ·  按内容查找照片和文字，不含对话"
            else -> "2.48 GB  ·  下载后可对话，需先开启智能搜索"
        },14))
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
        val toggle=if(basic) basicSwitch else descriptionSwitch
        toggle.styleToggle(toggle.contentDescription.toString())
        row.addView(toggle)
        val remove = label("移除下载文件", 14).apply {
            minHeight = dp(48)
            gravity = Gravity.CENTER_VERTICAL
            setTextColor(0xffa34034.toInt())
            visibility = View.GONE
            isFocusable = true
            setOnClickListener { confirmRemoveModel(kind) }
        }
        box.addView(remove)
        lifecycleScope.launch {
            downloads.state.collect { state ->
                val ready = downloads.runtime.present(kind)
                val active = state.kind == kind
                val size = downloads.partial(kind).length()
                remove.visibility = if (!state.busy && (ready || size > 0)) View.VISIBLE else View.GONE
                status.text = when {
                    !supported -> if (ready) "已下载，未启用" else "不可用"
                    ready -> toggle.contentDescription
                    active -> state.label
                    size > 0 -> "已暂停 · "+Formatter.formatShortFileSize(this@modelCards,size)
                    else -> "未下载"
                }
                button.text = when {
                    ready -> ""
                    active && state.busy -> "暂停"
                    size > 0 -> "继续下载"
                    else -> "下载"
                }
                toggle.visibility = if(ready && supported) View.VISIBLE else View.GONE
                button.visibility = if(ready || !supported) View.GONE else View.VISIBLE
                button.isEnabled = !ready && (!state.busy || active)
                button.alpha = if(button.isEnabled) 1f else 0.45f
                wifi.isEnabled = !state.busy
                space.text = "已下载  "+Formatter.formatShortFileSize(this@modelCards,downloads.used())+
                    "    可用  "+Formatter.formatShortFileSize(this@modelCards,filesDir.usableSpace)
            }
        }
    }
    val wifiRow=LinearLayout(this).apply { gravity=Gravity.CENTER_VERTICAL }
    wifiRow.addView(label("仅使用 Wi-Fi 下载",16),LinearLayout.LayoutParams(0,-2,1f))
    wifiRow.addView(wifi)
    root.addView(wifiRow)
    root.addView(space)
    if (tier == AiTier.Assistant) root.addView(label("使用照片描述与对话时，请额外留出约 3 GB 空间。",13))
}
