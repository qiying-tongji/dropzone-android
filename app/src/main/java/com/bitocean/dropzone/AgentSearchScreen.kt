// 记忆拾取对话页：消息区独立滚动，输入固定在底部；精准搜索作为单独入口。
package com.bitocean.dropzone

import android.app.AlertDialog
import android.content.Intent
import android.view.Gravity
import android.widget.*
import androidx.lifecycle.lifecycleScope
import com.bitocean.dropzone.ai.*
import kotlinx.coroutines.*

internal fun MainActivity.search() {
    tab = "搜索"
    val scroll = frame(getString(R.string.agent_title))
    val shortcuts = row(content)
    chip(shortcuts, getString(R.string.agent_exact)) { traditionalSearch() }
    chip(shortcuts, getString(R.string.agent_new)) { agentModel.newThread() }
    chip(shortcuts, getString(R.string.agent_privacy)) { startActivity(Intent(this, LocalModelsActivity::class.java)) }
    val messages = col(content)
    // 将输入区插到滚动区和底栏之间；消息变化不重建页面或移动输入框。
    val composer = row().apply { setPadding(0, dp(10), 0, dp(8)); gravity = Gravity.BOTTOM }
    val input = EditText(this).apply {
        hint = getString(R.string.agent_input); maxLines = 4; minLines = 2; textSize = 15f
        setText(agentModel.state.value.draft)
        background = shape(pale, 16)
        setPadding(dp(14), dp(12), dp(14), dp(12))
        imeOptions = android.view.inputmethod.EditorInfo.IME_ACTION_SEND
        inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE
    }
    composer.addView(input, LinearLayout.LayoutParams(0, -2, 1f))
    val send = Button(this).apply { setText(R.string.agent_send) }
    composer.addView(send)
    root.addView(composer, root.indexOfChild(scroll) + 1, LinearLayout.LayoutParams(-1, -2))
    fun submit() {
        if (agentModel.state.value.running || agentModel.state.value.cloudRunning) { agentModel.stop(); cloudJob?.cancel() }
        else { agentModel.draft(input.text.toString()); agentModel.send(); input.setText("") }
    }
    send.setOnClickListener { submit() }
    input.setOnEditorActionListener { _, action, _ ->
        if(action == android.view.inputmethod.EditorInfo.IME_ACTION_SEND) { submit(); true } else false
    }
    input.addTextChangedListener(object : android.text.TextWatcher {
        override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
        override fun afterTextChanged(s: android.text.Editable?) = Unit
        override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) { agentModel.draft(s.toString()) }
    })
    agentRenderer = { state ->
        messages.removeAllViews()
        if (state.lines.isEmpty()) {
            gap(messages, 36)
            txt(messages, getString(R.string.agent_welcome), 23, true)
            gap(messages, 12)
            txt(messages, getString(R.string.agent_intro), 14, false, muted)
            subtle(messages, getString(R.string.agent_sample)) {
                input.setText(getString(R.string.agent_sample)); input.setSelection(input.length())
            }
        }
        (if(state.checking) state.lines.filter { it.user } else state.lines).forEach { message ->
            val card = card(messages).apply { if(message.user) background = shape(pale, 16) }
            txt(card, getString(if(message.user) R.string.agent_you else if(message.cloud) R.string.agent_cloud else R.string.agent_local), 12, true, muted)
            gap(card, 8)
            txt(card, message.text, 15).setTextIsSelectable(true)
            message.sources.forEach { ref ->
                subtle(card, getString(R.string.agent_source, ref.id)) { openAgentSource(ref) }
            }
        }
        state.message?.let { txt(messages, it, 13, false, muted) }
        send.setText(if(state.running || state.cloudRunning) R.string.agent_stop else R.string.agent_send)
        if (!state.running && !state.cloudRunning && state.id != null && state.lines.any { !it.user }) {
            subtle(messages, getString(R.string.agent_cloud_action)) {
                if(!localAi.cloudEnhanced) {
                    AlertDialog.Builder(this).setTitle(R.string.ai_enable_cloud).setMessage(R.string.ai_cloud_consent)
                        .setNegativeButton(android.R.string.cancel,null)
                        .setPositiveButton(R.string.ai_agree) { _, _ -> localAi.setCloudEnhanced(true); chooseCloudEvidence() }.show()
                } else chooseCloudEvidence()
            }
        }
    }
    agentRenderer?.invoke(agentModel.state.value)
    agentModel.revalidate()
}

private fun MainActivity.openAgentSource(ref: EvidenceRef) {
    lifecycleScope.launch {
        val item = withContext(Dispatchers.IO) {
            localAi.memories.snapshot().items.firstOrNull {
                it.id.toString() == ref.id && !it.hidden && localAi.memories.readable(it) && localAi.memories.revision(it) == ref.revision
            }
        }
        if(item == null) { toast(getString(R.string.agent_source_changed)); agentModel.revalidate() }
        else detail(item.id, back = { search() })
    }
}
