// 编辑资料、事件日期和日记关联。
package com.bitocean.dropzone

import android.app.*
import android.content.*
import android.graphics.*
import android.os.*
import android.view.*
import android.widget.*
import java.time.LocalDate
import java.time.ZoneId

internal fun MainActivity.edit(kind:String,existing:Memory?=null,target:Memory?=null,after:(Long)->Unit={id->
  if(kind=="journal"||kind=="event")detail(id) else render()
 }){
  val form=col().apply{setPadding(dp(20),0,dp(20),0)}
  fun field(label:String,value:String)=EditText(this).apply{
   hint=label;setText(value);setPadding(dp(12),dp(12),dp(12),dp(12));background=shape(surface,10,line)
   form.addView(this,LinearLayout.LayoutParams(-1,-2).apply{setMargins(0,dp(5),0,dp(5))})
  }
  val title=field("标题",existing?.title.orEmpty())
  val body=field(if(kind=="journal")"日记正文" else "保存的文字或备注",existing?.body.orEmpty())
  val uri=if(kind=="link")field("https://…",existing?.uri.orEmpty()) else null
  val datedKind=kind in listOf("photo","journal")
  val date=if(kind=="event")null else field(when(kind){"photo"->"拍摄日期（可留空）";"journal"->"日记日期 YYYY-MM-DD";else->"日期 YYYY-MM-DD"},
   when{
    existing!=null&&datedKind->existing.occurredDate
    existing!=null->existing.date
    else->target?.occurredDate?.takeIf{it.isNotBlank()}?:LocalDate.now().toString()
   })
  var eventStart=runCatching{LocalDate.parse(existing?.occurredDate.orEmpty())}.getOrNull()?:LocalDate.now()
  var eventEnd=runCatching{LocalDate.parse(existing?.eventEndDate.orEmpty())}.getOrNull()?.takeIf{it>=eventStart}
  if(kind=="event"){
   lateinit var startButton:TextView
   lateinit var endButton:TextView
   lateinit var clearEnd:TextView
   // 同步日期选择结果与界面显示。
   fun updateDates(){
    startButton.text="开始日期 · $eventStart"
    endButton.text=eventEnd?.let{"结束日期 · $it"}?:"结束日期（可选）"
    clearEnd.visibility=if(eventEnd==null)View.GONE else View.VISIBLE
   }
   startButton=subtle(form,"开始日期"){
    pickEventDate("开始日期",eventStart){chosen->
     eventStart=chosen
     if(eventEnd?.let{it<chosen}==true){
      eventEnd=null
      toast("请重新选择结束日期")
     }
     updateDates()
    }
   }
   gap(form,6)
   endButton=subtle(form,"结束日期"){
    pickEventDate("结束日期",eventEnd?:eventStart,eventStart){chosen->
     eventEnd=chosen
     updateDates()
    }
   }
   clearEnd=txt(form,"清除结束日期",13,true,blue).apply{
    setPadding(dp(10),dp(10),dp(10),dp(10))
    setOnClickListener{eventEnd=null;updateDates()}
   }
   updateDates()
  }
  val tags=field("标签，例如：旅行 北京",existing?.tags.orEmpty())
  var journalTarget=existing?.journalTarget?:target?.id
  if(kind=="journal"){
   fun targetLabel()=db.get(journalTarget?:-1)?.takeIf{photos.accessible(it)}?.title?:"仅关联日期"
   lateinit var targetButton:TextView
   targetButton=subtle(form,"关联：${targetLabel()}"){
    chooseJournalTarget(journalTarget){chosen->
     journalTarget=chosen
     targetButton.text="关联：${targetLabel()}"
    }
   }
  }
  val dialog=AlertDialog.Builder(this).setTitle("${if(existing==null)"新建" else "编辑"}${kindName(kind)}")
   .setView(ScrollView(this).apply{addView(form)})
   .setNegativeButton("取消",null).setPositiveButton("保存",null).create()
  dialog.setOnShowListener{dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener{
   if(title.text.isBlank()){title.error="请输入标题";return@setOnClickListener}
   val enteredDate=if(kind=="event")eventStart.toString() else date?.text?.toString()?.trim()?.ifBlank{null}
   if((enteredDate==null&&kind!="photo")||(enteredDate!=null&&runCatching{LocalDate.parse(enteredDate)}.isFailure)){
    date?.error="请使用 YYYY-MM-DD";return@setOnClickListener
   }
   val url=uri?.text?.toString()?.trim()
   if(uri!=null&&(url==null||Search.linkKey(url)==null)){uri.error="请输入 http 或 https 链接";return@setOnClickListener}
   val cleanTitle=title.text.toString().trim()
   val notes=body.text.toString()
   val userTags=tags.text.toString()
   val targetId=journalTarget?.takeIf{id->db.get(id)?.let{photos.accessible(it,includeUnavailable=false)}==true}
   val endDate=if(kind=="event")eventEnd?.toString() else null
   val id=when{
    existing!=null->existing.id.also{db.edit(it,kind,cleanTitle,notes,enteredDate,userTags,url,targetId,endDate)}
    url!=null->db.saveLink(cleanTitle,notes,url,enteredDate!!,"用户填写").also{id->
     if(userTags.isNotBlank())db.update(id,ContentValues().apply{put("tags",userTags)})
    }
    else->db.save(kind,cleanTitle,notes,date=enteredDate?:LocalDate.now().toString(),tags=userTags,journalTarget=targetId,eventEnd=endDate)
   }
   dialog.dismiss()
   after(id)
  }}
  dialog.show()
 }
internal fun MainActivity.pickEventDate(label:String,initial:LocalDate,minimum:LocalDate?=null,selected:(LocalDate)->Unit){
  val picker=DatePickerDialog(this,{_,year,month,day->selected(LocalDate.of(year,month+1,day))},
   initial.year,initial.monthValue-1,initial.dayOfMonth)
  if(minimum!=null)picker.datePicker.minDate=minimum.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
  picker.setTitle(label)
  picker.show()
 }
// 选择日记挂载对象，区别于普通事件附件。
private fun MainActivity.chooseJournalTarget(current: Long?, save: (Long?) -> Unit) {
  val items = accessibleMemories().filter { it.kind in listOf("photo","event") }.map(::pickOption)
  val choices = listOf(PickOption("date", "照片", "仅关联日记日期")) + items
  pickCards("关联照片、事件或日期",choices,setOf(current?.toString() ?: "date"),single=true) {
   save(it.single().toLongOrNull())
  }
 }
