package com.bitocean.dropzone

import android.app.AlertDialog
import android.view.Gravity
import android.widget.*
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.*

private val binTypes=linkedMapOf("" to "全部","photo" to "照片","link" to "链接","text" to "文字",
    "journal" to "日记","event" to "事件","theme" to "主题")

private fun MainActivity.binLoad(action:()->List<TrashEntry>,show:(List<TrashEntry>)->Unit) {
    val destination=content
    lifecycleScope.launch {
        val rows=try { withContext(Dispatchers.IO) { action() } }
        catch(e:CancellationException) { throw e }
        catch(_:Exception) { toast("读取失败，请重试");return@launch }
        if(alive && destination===content && lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED)) show(rows)
    }
}

internal fun MainActivity.trashPage(filter:String="",select:Boolean=false,chosen:Set<TrashKey> = emptySet()) {
    frame("最近删除",true,false,backAction={if(select) trashPage(filter) else settings()})
    val selected=chosen.toMutableSet()
    pageRefresh={trashPage(filter,select,selected)}
    val destination=content
    txt(content,"删除后保留 30 天。到期将永久清除，系统原图不受影响。",13,false,muted)
    val loading=txt(content,"正在读取…",14,false,muted)
    binLoad({ TrashBin(db).list() }) { entries ->
        content.removeView(loading)
        val options=HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled=false }
        if(entries.isNotEmpty()) content.addView(options)
        val chips=col().apply { orientation=LinearLayout.HORIZONTAL }
        options.addView(chips)
        for((type,label) in binTypes) {
            val chip=subtle(chips,label) { trashPage(type) }
            chip.setPadding(dp(9),dp(12),dp(9),dp(12))
            chip.layoutParams=LinearLayout.LayoutParams(-2,-2).apply { setMargins(0,dp(12),dp(6),dp(12)) }
            if(type==filter) {
                chip.background=shape(navy,12)
                chip.setTextColor(android.graphics.Color.WHITE)
                chip.post { options.scrollTo(chip.left,0) }
            }
        }
        val rows=entries.filter { filter.isEmpty() || it.kind==filter }
        if(rows.isEmpty()) {
            gap(content,48)
            txt(content,if(filter.isEmpty()) "最近删除为空" else "没有已删除的"+binTypes[filter],18,true,navy,Gravity.CENTER)
            return@binLoad
        }
        val keys=rows.map { it.key }
        selected.retainAll(keys.toSet())
        val header=row(content)
        val count=txt(header,"",15,true)
        count.layoutParams=LinearLayout.LayoutParams(0,-2,1f)
        if(select) subtle(header,if(selected.size==rows.size)"取消全选" else "全选") {
            trashPage(filter,true,if(selected.size==rows.size)emptySet() else keys.toSet())
        }
        subtle(header,if(select)"取消" else "选择") { trashPage(filter,!select) }
        fun update() { count.text=if(select)"已选 "+selected.size+" 项" else "共 "+rows.size+" 项" }
        update()
        fun batch(restore:Boolean) {
            val targets=if(select) selected.toList() else keys
            if(targets.isEmpty()) { toast("请先选择资料");return }
            confirmTrash(targets,restore,rows.any { it.key in targets && it.reminder!=null }) { trashPage(filter) }
        }
        val actions=row(content)
        val suffix=if(select)"所选" else if(filter.isEmpty())"全部" else "本类"
        for(restore in listOf(true,false)) {
            val button=subtle(actions,(if(restore)"恢复" else "永久删除")+suffix) { batch(restore) }
            if(!restore) button.setTextColor(red)
            button.layoutParams=LinearLayout.LayoutParams(0,-2,1f).apply { setMargins(dp(2),dp(8),dp(2),dp(6)) }
        }
        for(entry in rows) {
            val tile=card(content)
            val line=row(tile)
            val check=if(select) CheckBox(this).apply {
                isChecked=entry.key in selected
                isClickable=false
                line.addView(this)
            } else null
            entry.photo?.let { thumbnail(line,it,62,62,10) }
            val info=col(line).apply {
                layoutParams=LinearLayout.LayoutParams(0,-2,1f)
                setPadding(dp(8),dp(4),0,dp(4))
            }
            txt(info,entry.title,16,true).maxLines=2
            gap(info,6)
            val days=((entry.key.at+trashPeriod-System.currentTimeMillis()+86399999L)/86400000L).coerceIn(1,30)
            txt(info,binTypes[entry.kind]+"  ·  剩余 "+days+" 天",13,false,if(days<=3)red else muted)
            tile.setOnLongClickListener { trashPage(filter,true,setOf(entry.key));true }
            tile.setOnClickListener {
                if(select) {
                    if(!selected.add(entry.key)) selected.remove(entry.key)
                    check?.isChecked=entry.key in selected
                    update()
                } else trashPreview(entry.key,filter)
            }
        }
        val delayMs=entries.minOf { it.key.at }+trashPeriod-System.currentTimeMillis()
        destination.postDelayed({if(alive && content===destination) trashPage(filter,select,selected)},delayMs.coerceIn(1000L,3600000L))
    }
}

private fun MainActivity.trashPreview(key:TrashKey,filter:String) {
    frame("删除预览",true,false,backAction={trashPage(filter)})
    pageRefresh={trashPreview(key,filter)}
    binLoad({TrashBin(db).list()}) { rows ->
        val entry=rows.find { it.key==key } ?: return@binLoad trashPage(filter)
        entry.photo?.let { thumbnail(content,it,-1,240,14) }
        gap(content,12)
        txt(content,entry.title,21,true)
        gap(content,8)
        txt(content,entry.preview,15,false,muted)
        gap(content,20)
        for(restore in listOf(true,false)) {
            val action={ confirmTrash(listOf(key),restore,entry.reminder!=null) { trashPage(filter) } }
            if(restore) primary(content,"恢复",action)
            else subtle(content,"永久删除",action).setTextColor(red)
        }
        val destination=content
        destination.postDelayed({ if(alive && destination===content) trashPage(filter) },
            (key.at+trashPeriod-System.currentTimeMillis()).coerceIn(500L,3600000L))
    }
}

internal fun MainActivity.confirmTrash(keys:List<TrashKey>,restore:Boolean,reminders:Boolean,
                                      reimport:Boolean=false,done:()->Unit) {
    val label=if(restore)"恢复" else "永久删除"
    val dialog=AlertDialog.Builder(this).setTitle(if(reimport)"照片已在最近删除中" else label+" "+keys.size+" 项？")
        .setMessage(if(restore)"只恢复有效关联。仍在最近删除中的资料不会一起恢复，已永久删除的关联无法找回。若原图不可用，请先恢复原图或检查权限。"
            else "此操作无法撤销。其他独立资料和系统相册原图将保留。")
        .setNegativeButton("取消",null)
    val resume=CheckBox(this).apply { text="同时恢复尚未到期的提醒" }
    if(restore && reminders) dialog.setView(resume)
    dialog.setPositiveButton(label) { _,_ ->
        val notify=resume.isChecked

        performData({TrashBin(db).apply(keys,restore,notify)}) { result ->
            val message="已"+label+" "+result.succeeded+" 项"+
                (if(result.failed>0)"，"+result.failed+" 项已失效或原图不可读" else "")+
                (if(result.remindersFailed>0)"，部分提醒未恢复" else "")
            if(reimport) importProgress=message
            toast(message)
            if(restore) { schedulePhotoGrouping(); worker.execute { visualSearch.schedule() } }
            done()
        }
    }.show()
}

internal fun MainActivity.binLoadForImport(keys:List<TrashKey>) {
    binLoad({TrashBin(db).list().filter { it.key in keys }}) { entries ->
        if(entries.isEmpty()) toast("照片暂时不可用，请检查相册权限")
        else confirmTrash(entries.map { it.key },true,entries.any { it.reminder!=null },true) { importPage() }
    }
}
