// 编辑页面只处理控件、日期选择和草稿绑定，保存由 ViewModel 与仓储完成。
package com.bitocean.dropzone

import android.app.AlertDialog
import android.app.DatePickerDialog
import android.view.View
import android.widget.*
import java.time.LocalDate
import java.time.ZoneId

internal fun MainActivity.edit(kind:String,existing:Memory?=null,target:Memory?=null,
    after:(Long)->Unit={ id -> if(kind=="journal"||kind=="event")detail(id) else render() }) {
    val date = when {
        existing != null && kind in setOf("photo","journal") -> existing.occurredDate
        existing != null -> existing.date
        else -> target?.occurredDate?.takeIf(String::isNotBlank) ?: LocalDate.now().toString()
    }
    editorModel.begin(ItemDraft(existing?.id,kind,existing?.title.orEmpty(),existing?.body.orEmpty(),
        existing?.uri.orEmpty(),date,existing?.eventEndDate.orEmpty(),existing?.tags.orEmpty(),
        existing?.journalTarget ?: target?.id))
    showEditor(after)
}

internal fun MainActivity.restoreEditor() {
    if(editorModel.state.value.active) showEditor { detail(it) }
}

private fun MainActivity.showEditor(after:(Long)->Unit) {
    editorDialog?.setOnDismissListener(null)
    editorDialog?.dismiss()
    val initial=editorModel.state.value.draft
    val kind=initial.kind
    val form=col().apply { setPadding(dp(20),0,dp(20),0) }
    fun field(label:String,value:String,changed:(String)->Unit):EditText =
        EditText(this).apply {
            hint=label; setText(value)
            setPadding(dp(12),dp(12),dp(12),dp(12)); background=shape(surface,10,line)
            form.addView(this,LinearLayout.LayoutParams(-1,-2).apply { setMargins(0,dp(5),0,dp(5)) })
            addTextChangedListener(object:android.text.TextWatcher {
                override fun beforeTextChanged(text:CharSequence?,start:Int,count:Int,after:Int)=Unit
                override fun onTextChanged(text:CharSequence?,start:Int,before:Int,count:Int) { changed(text.toString()) }
                override fun afterTextChanged(text:android.text.Editable?)=Unit
            })
        }
    val title=field(getString(R.string.editor_screen_text_001),initial.title) { editorModel.update(editorModel.state.value.draft.copy(title=it)) }
    if(kind=="journal") {
        val preview=col(form).apply {
            setPadding(dp(12),dp(12),dp(12),dp(12))
            background=shape(surface,10,line)
            layoutParams=LinearLayout.LayoutParams(-1,-2).apply { setMargins(0,dp(5),0,dp(5)) }
        }
        val header=row(preview)
        txt(header,"日记正文",14,true).layoutParams=LinearLayout.LayoutParams(0,-2,1f)
        txt(header,"展开书写  ›",13,true,blue)
        gap(preview,8)
        val excerpt=txt(preview,"",15,false,navy).apply {
            minLines=2
            maxLines=3
            ellipsize=android.text.TextUtils.TruncateAt.END
            hint="点这里，写下今天的故事…"
            setHintTextColor(muted)
        }
        excerpt.text=initial.body
        preview.setOnClickListener {
            if(!editorModel.state.value.saving) journalPage { excerpt.text=it }
        }
    } else field(getString(R.string.editor_screen_text_003),initial.body) {
        editorModel.update(editorModel.state.value.draft.copy(body=it))
    }
    if(kind=="link") field("https://…",initial.uri) {
        editorModel.update(editorModel.state.value.draft.copy(uri=it))
    }
    if(kind!="event") field(if(kind=="photo")getString(R.string.editor_screen_text_004) else getString(R.string.editor_screen_text_005),initial.date) {
        editorModel.update(editorModel.state.value.draft.copy(date=it))
    } else {
        val startButton=subtle(form,getString(R.string.editor_screen_text_006)) {}
        val endButton=subtle(form,getString(R.string.editor_screen_text_007)) {}
        fun updateDates() {
            val draft=editorModel.state.value.draft
            startButton.text=getString(R.string.editor_screen_text_008, draft.date)
            endButton.text=draft.end.ifBlank { getString(R.string.editor_screen_text_009) }
        }
        startButton.setOnClickListener {
            val draft=editorModel.state.value.draft
            pickEventDate(getString(R.string.editor_screen_text_006),LocalDate.parse(draft.date)) { day ->
                editorModel.update(draft.copy(date=day.toString(),
                    end=draft.end.takeIf { it.isNotBlank() && LocalDate.parse(it)>=day }.orEmpty()))
                updateDates()
            }
        }
        endButton.setOnClickListener {
            val draft=editorModel.state.value.draft
            val start=LocalDate.parse(draft.date)
            pickEventDate(getString(R.string.editor_screen_text_007),draft.end.takeIf(String::isNotBlank)?.let(LocalDate::parse) ?: start,start) {
                editorModel.update(draft.copy(end=it.toString())); updateDates()
            }
        }
        subtle(form,getString(R.string.editor_screen_text_010)) { editorModel.update(editorModel.state.value.draft.copy(end="")); updateDates() }
        updateDates()
    }
    field(getString(R.string.editor_screen_text_011),initial.tags) {
        editorModel.update(editorModel.state.value.draft.copy(tags=it))
    }
    if(kind=="journal") {
        lateinit var targetButton:TextView
        fun label() = uiData.get(editorModel.state.value.draft.target ?: -1)?.title ?: getString(R.string.editor_screen_text_012)
        targetButton=subtle(form,getString(R.string.editor_screen_text_013, label())) {
            val choices=listOf(PickOption("date","照片",getString(R.string.editor_screen_text_014)))+
                accessibleMemories().filter { it.kind in setOf("photo","event") }.map(::pickOption)
            pickCards(getString(R.string.editor_screen_text_015),choices,
                setOf(editorModel.state.value.draft.target?.toString() ?: "date"),single=true) {
                editorModel.update(editorModel.state.value.draft.copy(target=it.single().toLongOrNull()))
                targetButton.text=getString(R.string.editor_screen_text_013, label())
            }
        }
    }
    val error=txt(form,"",13,false,red).apply { visibility=View.GONE }
    val dialog=AlertDialog.Builder(this).setTitle(getString(R.string.editor_screen_text_018, if(initial.id==null)getString(R.string.editor_screen_text_016) else getString(R.string.editor_screen_text_017), kindName(kind)))
        .setView(ScrollView(this).apply { addView(form) })
        .setNegativeButton(getString(R.string.detail_screen_text_020)) { _,_ -> editorModel.cancel() }
        .setPositiveButton(getString(R.string.detail_screen_text_021),null).create()
    editorDialog=dialog
    editorRenderer = { state ->
        dialog.getButton(AlertDialog.BUTTON_POSITIVE)?.isEnabled=!state.saving
        dialog.getButton(AlertDialog.BUTTON_NEGATIVE)?.isEnabled=!state.saving
        dialog.setCancelable(!state.saving)
        error.text=state.error.orEmpty()
        error.visibility=if(state.error==null)View.GONE else View.VISIBLE
        if(state.savedId!=null) {
            val id=state.savedId
            editorModel.consumed()
            editorRenderer=null; editorDialog=null
            dialog.setOnDismissListener(null); dialog.dismiss()
            after(id)
        }
    }
    dialog.setOnShowListener {
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            if(title.text.isBlank())title.error=getString(R.string.editor_screen_text_019) else editorModel.save()
        }
        editorRenderer?.invoke(editorModel.state.value)
    }
    dialog.setOnDismissListener {
        if(editorDialog===dialog) {
            editorDialog=null; editorRenderer=null; editorModel.cancel()
        }
    }
    dialog.show()
}

// 日期对话框仅负责展示；日期范围与保存校验仍由仓储执行。
internal fun MainActivity.pickEventDate(label:String,initial:LocalDate,minimum:LocalDate?=null,selected:(LocalDate)->Unit) {
    val picker=DatePickerDialog(this,{_,year,month,day -> selected(LocalDate.of(year,month+1,day)) },
        initial.year,initial.monthValue-1,initial.dayOfMonth)
    if(minimum!=null)picker.datePicker.minDate=minimum.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
    picker.setTitle(label); picker.show()
}
