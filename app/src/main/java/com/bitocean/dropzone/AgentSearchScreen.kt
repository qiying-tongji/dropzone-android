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
    chip(shortcuts, getString(R.string.agent_exact)) {
        searchModel.useSearch(appContainer.traditionalSearchService, false)
        traditionalSearch()
    }
    chip(shortcuts, getString(R.string.agent_new)) { agentModel.newThread() }
    chip(shortcuts, getString(R.string.agent_privacy)) { startActivity(Intent(this, LocalModelsActivity::class.java)) }
    val messages = col(content).apply { tag="agent_messages" }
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
        if (agentModel.state.value.running) { agentModel.stop() }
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
    val restoreY=agentModel.scrollOffset
    scroll.setOnScrollChangeListener { _,_,y,_,_ -> agentModel.scrollOffset=y }
    var gesture=0L
    scroll.setOnTouchListener { _,event -> if(event.actionMasked==android.view.MotionEvent.ACTION_DOWN || event.actionMasked==android.view.MotionEvent.ACTION_MOVE)gesture++;false }
    val rows=linkedMapOf<String,Pair<ConversationLine,android.view.View>>()
    var lastLines:List<ConversationLine>?=null
    var renderVersion=0L
    var restoreAnchor=true
    val status=txt(content,"",13,false,muted)
    val progressText=txt(content,"",14,false,muted)
    scroll.post { scroll.scrollTo(0,restoreY) }
    agentRenderer = { state ->
        if(lastLines!=state.lines) {
        val version=++renderVersion;val touch=gesture;val y=scroll.scrollY
        val restoring=restoreAnchor
        if(!state.restoring)restoreAnchor=false
        val anchor=rows.entries.firstOrNull { it.value.second.bottom+messages.top>y }
        val offset=anchor?.let { y-(it.value.second.top+messages.top) } ?: 0
        val bottom=scroll.getChildAt(0).height-scroll.height-y<dp(48)
        val submitted=lastLines!=null && state.lines.lastOrNull()?.user==true && state.lines.lastOrNull()?.key!=lastLines?.lastOrNull()?.key
        if(lastLines.isNullOrEmpty())messages.removeAllViews()
        val keys=state.lines.map { it.key }.toSet()
        rows.keys.filter { it !in keys }.toList().forEach { key -> messages.removeView(rows.remove(key)!!.second) }
        if (state.lines.isEmpty()) {
            gap(messages, 36)
            txt(messages, getString(R.string.agent_welcome), 23, true)
            gap(messages, 12)
            txt(messages, getString(R.string.agent_intro), 14, false, muted)
            subtle(messages, getString(R.string.agent_sample)) {
                input.setText(getString(R.string.agent_sample)); input.setSelection(input.length())
            }
        }
        state.lines.forEachIndexed { index,message ->
            if(rows[message.key]?.first==message)return@forEachIndexed
            rows.remove(message.key)?.let { messages.removeView(it.second) }
            val card = card(messages).apply { if(message.user) background = shape(pale, 16) }
            card.tag=message.key
            txt(card, getString(if(message.user) R.string.agent_you else R.string.agent_local), 12, true, muted)
            gap(card, 8)
            txt(card, message.text, 15).setTextIsSelectable(true)
            if(message.sources.isNotEmpty())txt(card,getString(R.string.agent_references),12,true,muted)
            message.sources.forEach { ref -> sourceCard(card,ref) }
            if(message.candidates.isNotEmpty())txt(card,getString(R.string.agent_candidates),12,true,muted)
            message.candidates.forEach { ref -> sourceCard(card,ref) }
            messages.removeView(card);messages.addView(card,index)
            rows[message.key]=message to card
        }
        lastLines=state.lines
        scroll.post {
            if(version==renderVersion && touch==gesture) {
                if(restoring)scroll.scrollTo(0,restoreY)
                else if(submitted || bottom)scroll.fullScroll(android.view.View.FOCUS_DOWN)
                else scroll.scrollTo(0,anchor?.let { rows[it.key]?.second?.top?.plus(messages.top)?.plus(offset) } ?: y)
            }
        }
        }
        val notice=state.message.orEmpty()
        if(status.text.toString()!=notice)status.text=notice
        status.visibility=if(notice.isBlank())android.view.View.GONE else android.view.View.VISIBLE
        val progress=if(state.running)getString(R.string.agent_ack)+"\n"+state.progress.joinToString("\n") { event ->
            when(event.step) {
                AgentStep.Deciding -> getString(R.string.agent_deciding)
                AgentStep.Searching -> getString(R.string.agent_searching)
                AgentStep.Found -> getString(R.string.agent_found,event.count)
                AgentStep.Reading -> getString(R.string.agent_reading,event.count)
                AgentStep.Read -> getString(R.string.agent_read,event.count)
                AgentStep.Composing -> getString(R.string.agent_composing)
            }
        } else ""
        if(progressText.text.toString()!=progress)progressText.text=progress
        progressText.visibility=if(state.running)android.view.View.VISIBLE else android.view.View.GONE
        send.setText(if(state.running) R.string.agent_stop else R.string.agent_send)
        send.isEnabled=!state.restoring

    }
    agentRenderer?.invoke(agentModel.state.value)
    agentModel.revalidate()
}

private fun MainActivity.openAgentSource(ref: EvidenceRef) {
    lifecycleScope.launch {
        val item = withContext(Dispatchers.IO) {
            ref.id.toLongOrNull()?.let(localAi.memories::find)?.takeIf {
                !it.hidden && localAi.memories.readable(it) && localAi.memories.revision(it) == ref.revision }
        }
        if(item == null) { toast(getString(R.string.agent_source_changed)); agentModel.revalidate() }
        else detail(item.id, back = { search() })
    }
}

// 引用只在后台核验后显示用户可识别的信息；旧回调不写入已离开的页面。
private fun MainActivity.sourceCard(parent:LinearLayout,ref:EvidenceRef) {
    val holder=row(parent).apply { minimumHeight=dp(76) }
    lifecycleScope.launch {
        val item=withContext(Dispatchers.IO) {
            ref.id.toLongOrNull()?.let(localAi.memories::find)?.takeIf {
                !it.hidden && localAi.memories.readable(it) && localAi.memories.revision(it)==ref.revision }
        }
        if(!holder.isAttachedToWindow || agentRenderer==null)return@launch
        if(item==null) { parent.removeView(holder);return@launch }
        holder.setPadding(0,dp(8),0,dp(8))
        if(item.kind=="photo")thumbnail(holder,item,56,56,10)
        val info=col(holder).apply { setPadding(dp(10),0,0,0);layoutParams=LinearLayout.LayoutParams(0,-2,1f) }
        txt(info,item.title.ifBlank { kindName(item.kind) },14,true).apply {
            maxLines=2;ellipsize=android.text.TextUtils.TruncateAt.END;contentDescription=item.title
        }
        txt(info,item.dateLabel+" · "+kindName(item.kind),12,false,muted)
        holder.setOnClickListener { openAgentSource(ref) }
    }
}
