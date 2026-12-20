package com.bitocean.dropzone

import android.app.Dialog
import android.text.InputType
import android.view.Gravity
import android.view.WindowManager
import android.widget.EditText
import android.widget.LinearLayout
import androidx.core.widget.doAfterTextChanged
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat

// 正文独立滚动。完成和系统返回均保留当前草稿，日记表单负责最终保存。
internal fun MainActivity.journalPage(onReturn:(String)->Unit) {
    val draft=editorModel.state.value.draft
    val page=Dialog(this,android.R.style.Theme_Material_Light_NoActionBar)
    val sheet=col().apply { setBackgroundColor(surface) }
    ViewCompat.setOnApplyWindowInsetsListener(sheet) { view,insets ->
        val bars=insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.ime())
        view.setPadding(bars.left,bars.top,bars.right,bars.bottom)
        insets
    }
    val bar=row(sheet).apply { setPadding(dp(8),dp(6),dp(14),dp(6)) }
    txt(bar,"←",24,false,navy,Gravity.CENTER).apply {
        layoutParams=LinearLayout.LayoutParams(dp(48),dp(48))
        contentDescription="返回日记并保留正文"
        setOnClickListener { page.dismiss() }
    }
    txt(bar,"日记正文",17,true).layoutParams=LinearLayout.LayoutParams(0,-2,1f)
    val counter=txt(bar,"",13,false,muted).apply { setPadding(0,0,dp(14),0) }
    txt(bar,"完成",15,true,surface,Gravity.CENTER).apply {
        background=shape(navy,22)
        layoutParams=LinearLayout.LayoutParams(dp(74),dp(44))
        setOnClickListener { page.dismiss() }
    }
    txt(sheet,draft.date,13,false,muted).setPadding(dp(24),dp(14),dp(24),dp(6))
    if(draft.title.isNotBlank()) txt(sheet,draft.title,24,true).apply {
        maxLines=2
        ellipsize=android.text.TextUtils.TruncateAt.END
        setPadding(dp(24),dp(4),dp(24),dp(6))
    }
    val body=EditText(this).apply {
        background=null
        gravity=Gravity.TOP or Gravity.START
        textSize=18f
        setTextColor(navy)
        hint="今天，有什么想记下来的？"
        setHintTextColor(muted)
        inputType=InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
        setHorizontallyScrolling(false)
        setLineSpacing(dp(8).toFloat(),1f)
        setPadding(dp(24),dp(12),dp(24),dp(24))
        isVerticalScrollBarEnabled=true
        setText(draft.body)
        setSelection(length())
        counter.text=length().toString()+" 字"
        doAfterTextChanged {
            counter.text=length().toString()+" 字"
            editorModel.update(editorModel.state.value.draft.copy(body=it.toString()))
        }
    }
    sheet.addView(body,LinearLayout.LayoutParams(-1,0,1f))
    page.setContentView(sheet)
    val win=requireNotNull(page.window)
    androidx.core.view.WindowCompat.setDecorFitsSystemWindows(win,false)
    win.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
    val owner=this
    val observer=object:androidx.lifecycle.DefaultLifecycleObserver {
        override fun onDestroy(owner:androidx.lifecycle.LifecycleOwner) { page.dismiss() }
    }
    lifecycle.addObserver(observer)
    page.setOnDismissListener {
        owner.lifecycle.removeObserver(observer)
        if(alive) onReturn(editorModel.state.value.draft.body)
    }
    page.show()
    win.setLayout(-1,-1)
    androidx.core.view.WindowCompat.getInsetsController(win,body).apply {
        isAppearanceLightStatusBars=true
        isAppearanceLightNavigationBars=true
    }
    body.requestFocus()
    body.post { androidx.core.view.WindowCompat.getInsetsController(win,body).show(WindowInsetsCompat.Type.ime()) }
}
