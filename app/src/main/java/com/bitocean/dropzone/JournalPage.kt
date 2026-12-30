package com.bitocean.dropzone

import android.app.*
import android.view.*
import android.widget.*
import androidx.core.widget.doAfterTextChanged
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import java.time.LocalDate

internal fun MainActivity.journalPage(after:(Long)->Unit) {
    val initial=editorModel.state.value.draft
    val page=Dialog(this,android.R.style.Theme_Material_Light_NoActionBar)
    editorDialog=page
    val paper=col().apply { setBackgroundColor(surface) }
    ViewCompat.setOnApplyWindowInsetsListener(paper){v,ins ->
        val edges=ins.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.ime())
        v.setPadding(dp(20)+edges.left,edges.top+dp(6),dp(20)+edges.right,edges.bottom+dp(8))
        ins
    }
    val header=row(paper)
    val close=txt(header,"取消",15,false,muted,Gravity.CENTER).apply { minHeight=dp(48);minWidth=dp(48) }
    txt(header,if(initial.id==null)"写日记" else "编辑日记",17,true,navy,Gravity.CENTER).layoutParams=LinearLayout.LayoutParams(0,-2,1f)
    val save=txt(header,"保存",15,true,android.graphics.Color.WHITE,Gravity.CENTER).apply {
        background=shape(navy,24);minWidth=dp(68);minHeight=dp(48)
    }
    val form=col()
    paper.addView(ScrollView(this).apply { addView(form) },LinearLayout.LayoutParams(-1,0,1f))
    fun draft()=editorModel.state.value.draft
    fun input(value:String,prompt:String,size:Int,write:(String)->Unit)=EditText(this).apply {
        setText(value);hint=prompt;textSize=size.toFloat()
        setTextColor(navy);setHintTextColor(muted);background=null
        setPadding(0,dp(12),0,dp(12));gravity=Gravity.TOP
        setLineSpacing(dp(5).toFloat(),1f)
        form.addView(this,LinearLayout.LayoutParams(-1,-2))
        doAfterTextChanged { write(it.toString()) }
    }
    val title=input(initial.title,"标题（可选）",22){editorModel.update(draft().copy(title=it))}.apply {
        setSingleLine();setTypeface(typeface, android.graphics.Typeface.BOLD)
    }
    val date=txt(form,initial.date.ifBlank{"选择日期"}+"  ▾",14,false,blue,Gravity.CENTER_VERTICAL).apply{minHeight=dp(48)}
    date.setOnClickListener {
        pickEventDate("日记日期",runCatching{LocalDate.parse(draft().date)}.getOrDefault(LocalDate.now())) {
            editorModel.update(draft().copy(date=it.toString()));date.text="$it  ▾"
        }
    }
    val body=input(initial.body,"今天，有什么想记下来的？",17){editorModel.update(draft().copy(body=it))}.apply{minLines=9}
    input(initial.tags,"标签（可选）",15){editorModel.update(draft().copy(tags=it))}
    fun label()=uiData.get(draft().target ?: -1)?.let { if(it.kind=="photo") "关联照片 · "+it.photoDate() else "关联事件 · "+it.title } ?: "＋ 关联照片或事件"
    val target=subtle(form,label()){}
    target.setOnClickListener {
        val choices=listOf(PickOption("date","照片","不关联"))+accessibleMemories().filter { it.kind in setOf("photo","event") }.map(::pickOption)
        pickCards("关联照片或事件",choices,setOf(draft().target?.toString()?:"date"),single=true){
            editorModel.update(draft().copy(target=it.single().toLongOrNull()))
            target.text=label()
        }
    }
    val error=txt(paper,"",14,false,red)
    fun leave(){
        if(editorModel.state.value.saving)return
        if(initial==draft()) page.dismiss()
        else AlertDialog.Builder(this).setTitle("放弃未保存的修改？").setNegativeButton("继续写",null)
            .setPositiveButton("放弃"){_,_->page.dismiss()}.show()
    }
    close.setOnClickListener {leave()}
    page.setCancelable(false)
    page.setOnKeyListener { _,code,e ->
        if(code!=KeyEvent.KEYCODE_BACK)false else { if(e.action==KeyEvent.ACTION_UP)leave();true }
    }
    save.setOnClickListener {
        if(title.text.isBlank() && body.text.isBlank())body.error="写点内容再保存吧"
        else {
            if(title.text.isBlank()) title.setText(body.text.toString().trim().lineSequence().first().take(24))
            editorModel.save()
        }
    }
    editorRenderer={state ->
        error.text=state.error.orEmpty()
        error.visibility=if(state.error==null) View.GONE else View.VISIBLE
        save.isEnabled=!state.saving
        if(state.savedId!=null){
            editorModel.consumed();editorDialog=null;editorRenderer=null
            page.setOnDismissListener(null);page.dismiss();after(state.savedId)
        }
    }
    page.setOnDismissListener { if(editorDialog===page){ editorModel.cancel();editorRenderer=null;editorDialog=null } }
    page.setContentView(paper)
    page.window?.decorView?.systemUiVisibility = View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
    page.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
    page.show()
    page.window?.setLayout(-1,-1)
    editorRenderer?.invoke(editorModel.state.value)
}
