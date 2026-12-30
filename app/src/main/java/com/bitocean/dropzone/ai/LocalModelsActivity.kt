// 管理本机模型与资料处理权限。
package com.bitocean.dropzone.ai

import android.app.AlertDialog
import android.os.Bundle
import android.widget.*
import androidx.activity.ComponentActivity
import androidx.lifecycle.*
import com.bitocean.dropzone.DropZoneApplication
import com.bitocean.dropzone.R
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*

class LocalModelsActivity : ComponentActivity() {
    private val container get() = (application as DropZoneApplication).container
    private val feature get() = container.ai
    private lateinit var status: TextView
    private lateinit var localSwitch: Switch
    private lateinit var descriptionSwitch: Switch
    private var binding = false
    private var working = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.decorView.systemUiVisibility = android.view.View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
        val padding = (20 * resources.displayMetrics.density).toInt()
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setPadding(padding, padding, padding, padding)
        }
        fun text(value: Int, size: Float = 15f) {
            column.addView(TextView(this).apply { setText(value); textSize = size; setTextColor(0xff292723.toInt()); if(size>20) setTypeface(typeface,android.graphics.Typeface.BOLD); setPadding(0, 12, 0, 12) })
        }
        fun button(value: Int, action: () -> Unit) {
            column.addView(TextView(this).apply {
                setText(value)
                textSize=15f
                gravity=android.view.Gravity.CENTER_VERTICAL
                minHeight=padding*5/2
                setTextColor(if(value==R.string.ai_clear) 0xffa34034.toInt() else 0xff765733.toInt())
                setOnClickListener { action() }
                isFocusable=true
            })
        }
        val title = LinearLayout(this).apply { gravity = android.view.Gravity.CENTER_VERTICAL }
        title.addView(Button(this).apply {
            text = "‹"
            textSize = 29f
            contentDescription = "返回"
            background = null
            setOnClickListener { finish() }
        }, padding*5/2,padding*5/2)
        title.addView(TextView(this).apply {
            setText(R.string.ai_settings_title)
            textSize = 22f
            setTypeface(typeface,android.graphics.Typeface.BOLD)
            setTextColor(0xff292723.toInt())
        })
        column.addView(title)
        text(R.string.ai_privacy)
        localSwitch = Switch(this).apply {
            minHeight=padding*5/2
            contentDescription=getString(R.string.ai_enable_local)
            setOnCheckedChangeListener { _, enabled ->
                if (!binding) {
                    if (!enabled) operation { feature.setEnabledForUsers(false) }
                    else consent(R.string.ai_local_consent) { feature.setEnabledForUsers(true) }
                }
            }
        }
        descriptionSwitch = Switch(this).apply {
            minHeight=padding*5/2
            contentDescription=getString(R.string.ai_descriptions)
            setOnCheckedChangeListener { _, enabled ->
                if (!binding) operation { feature.setDescriptionsForUsers(enabled) }
            }
        }
        column.addView(TextView(this).apply {
            text = "本机能力 · ${feature.tier.label}\n${feature.tierNotice}"
            textSize = 14f
            setTextColor(0xff645f56.toInt())
            setPadding(0,padding/2,0,padding/2)
        })
        modelCards(column,feature.downloads,localSwitch,descriptionSwitch,feature.tier)

        status = TextView(this).apply { setPadding(0, 18, 0, 18) }; column.addView(status)
        val usage = TextView(this).apply { textSize = 14f; setTextColor(0xff645f56.toInt()) }
        column.addView(usage)
        fun updateUsage() {
            lifecycleScope.launch {
                usage.text = withContext(Dispatchers.IO) {
                    val bytes = feature.index.contentBytes()
                    val chats = listOf("agent_conversations","local_ai_sessions").sumOf {
                        java.io.File(applicationInfo.dataDir, "shared_prefs/$it.xml").length()
                    }
                    fun size(n:Long) = android.text.format.Formatter.formatShortFileSize(this@LocalModelsActivity,n)
                    "搜索数据与描述约 " + size(bytes) + "  ·  对话约 " + size(chats)
                }
            }
        }
        updateUsage()
        button(R.string.ai_diagnostics) {
            val text=AiDiagnostics.snapshot().takeLast(80).joinToString("\n") {
                "${it.call} ${it.stage} ${it.outcome} ${it.elapsedMillis}ms ${it.metadata}"
            }.ifBlank { "本次进程尚无诊断记录；请重试失败操作后查看。" }
            val body=TextView(this).apply { setText(text);setTextIsSelectable(true);setPadding(padding,padding,padding,padding) }
            AlertDialog.Builder(this).setTitle(R.string.ai_diagnostics)
                .setView(ScrollView(this).apply { addView(body) }).setPositiveButton(android.R.string.ok,null).show()
        }
        button(R.string.ai_clear) {
            AlertDialog.Builder(this).setTitle(R.string.ai_clear).setMessage(R.string.ai_clear_notice)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.ai_clear_confirm) { _, _ ->
                    operation {
                        feature.clear()
                        container.conversations.clear()
                        withContext(Dispatchers.IO) { container.agentSessions.clearAll() }
                        updateUsage()
                    }
                }.show()
        }

        button(R.string.ai_privacy_full) {
            AlertDialog.Builder(this).setTitle(R.string.ai_privacy_full)
                .setMessage(R.string.ai_privacy_policy).setPositiveButton(android.R.string.ok,null).show()
        }
        setContentView(ScrollView(this).apply {
            setBackgroundColor(0xfffaf9f6.toInt())
            setOnApplyWindowInsetsListener { v, i -> v.setPadding(0,i.systemWindowInsetTop,0,i.systemWindowInsetBottom); i }
            addView(column)
        })
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                merge(feature.runtime.state.map { Unit }, feature.changes.map { Unit },
                    feature.downloads.state.map { Unit }).collect { render() }
            }
        }
    }

    private fun consent(message: Int, action: suspend () -> Unit) {
        AlertDialog.Builder(this).setTitle(R.string.ai_privacy_full).setMessage(message)
            .setNegativeButton(android.R.string.cancel) { _, _ -> lifecycleScope.launch { render() } }
            .setOnCancelListener { lifecycleScope.launch { render() } }
            .setPositiveButton(R.string.ai_agree) { _, _ -> operation(action) }.show()
    }

    internal fun confirmRemoveModel(kind: ModelKind) {
        val basic = kind == ModelKind.Embedding
        val name = if (basic) "基础搜索" else "照片描述与对话"
        val effect = if (basic) "智能搜索和对话将关闭。" else "照片描述与对话将关闭。"
        AlertDialog.Builder(this).setTitle("移除「$name」的下载文件？")
            .setMessage(effect + "照片、日记和对话记录会保留。以后可以重新下载。")
            .setNegativeButton("取消", null)
            .setPositiveButton("移除") { _, _ ->
                operation {
                    if (feature.downloads.state.value.busy) return@operation
                    if (basic) feature.setEnabledForUsers(false)
                    feature.setDescriptionsForUsers(false)
                    feature.downloads.remove(kind)
                    feature.changed()
                }
            }.show()
    }

    private fun operation(action: suspend () -> Unit) {
        if (working) return
        working = true
        lifecycleScope.launch {
            try { render(); action() }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { Toast.makeText(this@LocalModelsActivity, R.string.ai_user_operation_failed, Toast.LENGTH_LONG).show() }
            finally { working = false; render() }
        }
    }

    private suspend fun render() {
        binding = true
        localSwitch.isChecked = feature.enabled
        descriptionSwitch.isChecked = feature.descriptions
        localSwitch.isEnabled = !working && feature.tier.supports(ModelKind.Embedding) && feature.runtime.present(ModelKind.Embedding)
        descriptionSwitch.isEnabled = !working && feature.chatReady
        descriptionSwitch.alpha = if(descriptionSwitch.isEnabled) 1f else 0.45f
        binding = false
        val runtime = feature.runtime.state.value
        val message = when {
            working -> getString(R.string.ai_preparing)
            feature.tier == AiTier.Fields -> "已保留原有资料和设置。"
            !feature.enabled && feature.runtime.present(ModelKind.Embedding) -> "打开智能搜索，就能按画面内容查找照片。"
            !feature.enabled -> getString(R.string.ai_local_off)
            runtime.phase == "paused" -> runtime.message
            runtime.phase == "error" && runtime.message.contains("存储空间不足") -> getString(R.string.ai_storage_shortage)
            runtime.phase == "error" -> getString(R.string.ai_runtime_failed)
            runtime.phase == "generating" || runtime.phase == "busy" -> getString(R.string.ai_processing)
            else -> getString(R.string.ai_local_on)
        }
        status.text = message
        status.visibility = if(message.isBlank()) android.view.View.GONE else android.view.View.VISIBLE

    }
}
