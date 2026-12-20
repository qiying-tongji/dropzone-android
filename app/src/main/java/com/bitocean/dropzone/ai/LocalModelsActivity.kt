// 隐私协议与用户控制：区分端侧处理、逐次云端授权和本地派生资料删除。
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
    private lateinit var cloudSwitch: Switch
    private lateinit var descriptionSwitch: Switch
    private var binding = false
    private var working = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val padding = (20 * resources.displayMetrics.density).toInt()
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setPadding(padding, padding, padding, padding)
        }
        fun text(value: Int, size: Float = 15f) {
            column.addView(TextView(this).apply { setText(value); textSize = size; setPadding(0, 12, 0, 12) })
        }
        fun button(value: Int, action: () -> Unit) {
            column.addView(Button(this).apply { setText(value); setOnClickListener { action() } })
        }
        text(R.string.ai_settings_title, 24f)
        text(R.string.ai_privacy)
        button(R.string.ai_privacy_full) {
            val policy = TextView(this).apply {
                setText(R.string.ai_privacy_policy); setPadding(padding, padding, padding, padding)
                setTextIsSelectable(true); textSize = 15f
            }
            AlertDialog.Builder(this).setTitle(R.string.ai_privacy_full)
                .setView(ScrollView(this).apply { addView(policy) })
                .setPositiveButton(android.R.string.ok, null).show()
        }
        localSwitch = Switch(this).apply {
            setText(R.string.ai_enable_local)
            setOnCheckedChangeListener { _, enabled ->
                if (!binding) {
                    if (!enabled) operation { feature.setEnabledForUsers(false) }
                    else consent(R.string.ai_local_consent) { feature.setEnabledForUsers(true) }
                }
            }
        }; column.addView(localSwitch)
        descriptionSwitch = Switch(this).apply {
            setText(R.string.ai_descriptions)
            setOnCheckedChangeListener { _, enabled ->
                if (!binding) operation { feature.setDescriptionsForUsers(enabled) }
            }
        }; column.addView(descriptionSwitch)
        cloudSwitch = Switch(this).apply {
            setText(R.string.ai_enable_cloud)
            setOnCheckedChangeListener { _, enabled ->
                if (!binding) {
                    if (!enabled) operation { feature.setCloudEnhanced(false); container.cloudEnhancement.revokeAll() }
                    else consent(R.string.ai_cloud_consent) { feature.setCloudEnhanced(true) }
                }
            }
        }; column.addView(cloudSwitch)
        status = TextView(this).apply { setPadding(0, 18, 0, 18) }; column.addView(status)
        button(R.string.ai_refresh_index) { operation { feature.schedule(force = true) } }
        button(R.string.ai_clear) {
            AlertDialog.Builder(this).setTitle(R.string.ai_clear).setMessage(R.string.ai_clear_notice)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.ai_clear_confirm) { _, _ ->
                    operation {
                        container.cloudEnhancement.revokeAll()
                        feature.clear()
                        container.conversations.clear()
                        withContext(Dispatchers.IO) { container.agentSessions.clearAll() }
                    }
                }.show()
        }
        button(R.string.ai_authorization_history) {
            val content = container.cloudEnhancement.historySnapshot().joinToString("\n").ifBlank { getString(R.string.ai_no_history) }
            AlertDialog.Builder(this).setTitle(R.string.ai_authorization_history).setMessage(content)
                .setPositiveButton(android.R.string.ok, null).show()
        }
        button(R.string.ai_back) { finish() }
        setContentView(ScrollView(this).apply { addView(column) })
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                merge(feature.runtime.state.map { Unit }, feature.changes.map { Unit }).collect { render() }
            }
        }
    }

    private fun consent(message: Int, action: suspend () -> Unit) {
        AlertDialog.Builder(this).setTitle(R.string.ai_privacy_full).setMessage(message)
            .setNegativeButton(android.R.string.cancel) { _, _ -> lifecycleScope.launch { render() } }
            .setOnCancelListener { lifecycleScope.launch { render() } }
            .setPositiveButton(R.string.ai_agree) { _, _ -> operation(action) }.show()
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
        val coverage = withContext(Dispatchers.IO) { feature.index.coverage() }
        val health = withContext(Dispatchers.IO) { feature.index.queueHealth() }
        binding = true
        localSwitch.isChecked = feature.enabled
        cloudSwitch.isChecked = feature.cloudEnhanced
        descriptionSwitch.isChecked = feature.descriptions
        localSwitch.isEnabled = !working
        cloudSwitch.isEnabled = !working
        descriptionSwitch.isEnabled = !working && feature.enabled
        binding = false
        val runtime = feature.runtime.state.value
        val message = when {
            working -> getString(R.string.ai_preparing)
            !feature.enabled -> getString(R.string.ai_local_off)
            runtime.phase == "error" && runtime.message.contains("存储空间不足") -> getString(R.string.ai_storage_shortage)
            runtime.phase == "error" -> getString(R.string.ai_runtime_failed)
            runtime.phase == "generating" || runtime.phase == "busy" -> getString(R.string.ai_processing)
            else -> getString(R.string.ai_local_on)
        }
        status.text = message + "\n" + getString(R.string.ai_index_summary,
            coverage.text, coverage.images, coverage.descriptions, health.pending, health.failed)
    }
}
