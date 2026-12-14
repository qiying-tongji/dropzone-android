// 编辑提醒时间并跳转到关联资料。
package com.bitocean.dropzone

import android.app.*
import android.content.*
import android.graphics.*
import android.os.*
import android.view.*
import android.widget.*
import java.time.LocalDate
import java.time.ZoneId

internal fun MainActivity.reminderButton(target: ReminderTarget, name: String, date: LocalDate? = null, refresh: () -> Unit) {
  val reminder = extras.reminder(target)
  gap(content, 8)
  subtle(content, if (reminder == null) "设提醒" else "管理提醒 · ${reminderTime(reminder)}") {
   val choose = { pickReminderTime(target, date, refresh) }
   if (reminder == null) choose()
   else AlertDialog.Builder(this).setTitle("$name · ${reminderTime(reminder)}")
    .setItems(arrayOf("改期", "标记完成", "取消提醒")) { _, index ->
     when (index) {
      0 -> choose()
      1 -> {
       synchronized(Store.photoLock) {
        extras.setReminderState(reminder,"done")
        ReminderWorker.cancel(this,target)
       }
       refresh()
      }
      2 -> {
       synchronized(Store.photoLock) {
        extras.deleteReminder(target)
        ReminderWorker.cancel(this,target)
       }
       refresh()
      }
     }
    }.show()
  }
 }

private fun MainActivity.reminderTime(reminder: Reminder): String {
  val date = java.time.Instant.ofEpochMilli(reminder.time).atZone(ZoneId.systemDefault())
  val value = date.format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"))
  val state = when (reminder.state) {
   "done" -> "已完成"
   "sent" -> "已通知"
   "missed" -> "未送达"
   else -> if (reminder.time <= System.currentTimeMillis()) "已到期" else "待提醒"
  }
  return "$value · $state"
 }

// 从识别文本提取候选时间，交由用户确认。
private fun MainActivity.ocrReminderSuggestion(text: String): java.time.LocalDateTime? {
  val pattern = Regex("""(?<!\d)(20\d{2})\s*[年./-]\s*(\d{1,2})\s*[月./-]\s*(\d{1,2})\s*日?(?:[ \t]+(\d{1,2})[:：](\d{2}))?(?!\d)""")
  val now = java.time.LocalDateTime.now()
  return pattern.findAll(java.text.Normalizer.normalize(text,java.text.Normalizer.Form.NFKC)).mapNotNull { match ->
   val (year,month,day,hour,minute) = match.destructured
   runCatching {
    LocalDate.of(year.toInt(),month.toInt(),day.toInt()).atTime(hour.toIntOrNull() ?: 9,minute.toIntOrNull() ?: 0)
   }.getOrNull()
  }.firstOrNull { it.isAfter(now) }
 }


private fun MainActivity.pickReminderTime(target: ReminderTarget, date: LocalDate?, refresh: () -> Unit) {
  val now = java.time.ZonedDateTime.now()
  val previous = extras.reminder(target)?.let { java.time.Instant.ofEpochMilli(it.time).atZone(now.zone) }
  val suggestion = if (previous == null && target.kind == "memory") {
   db.get(target.id)?.takeIf { it.kind == "photo" && photos.accessible(it) }?.let { ocrReminderSuggestion(it.ocr) }
  } else null
  val initial = (previous?.toLocalDate() ?: suggestion?.toLocalDate() ?: date ?: now.toLocalDate()).coerceAtLeast(now.toLocalDate())
  pickEventDate(if(suggestion==null) "提醒日期" else "请确认识别出的提醒日期", initial, now.toLocalDate()) { day ->
   val time = previous ?: suggestion?.atZone(now.zone) ?: now.plusMinutes(5)
   TimePickerDialog(this, { _,hour,minute ->
    val trigger = day.atTime(hour,minute).atZone(now.zone).toInstant().toEpochMilli()
    if (trigger <= System.currentTimeMillis()) toast("请选择未来的时间")
    else {
     ReminderWorker.schedule(this, extras, target, trigger)
     if (Build.VERSION.SDK_INT >= 33 && !ReminderWorker.notificationsAllowed(this))
      notificationPermission.launch(android.Manifest.permission.POST_NOTIFICATIONS)
     refresh()
    }
   },time.hour,time.minute,true).apply { setTitle("提醒时间"); show() }
  }
 }

internal fun MainActivity.reminderList() {
  frame("记忆提醒", true, false, backAction={flow()})
  val reminders = extras.reminders().filter { reminderTitle(it.target) != null }
  if (reminders.isEmpty()) txt(content,"还没有提醒。可从照片、合集或标尺详情设置。",14,false,muted)
  for (reminder in reminders) {
   val tile = card(content)
   txt(tile, reminderTitle(reminder.target).orEmpty(), 16, true)
   txt(tile, reminderTime(reminder), 13, false, muted)
   tile.setOnClickListener { openReminderTarget(reminder.target) { reminderList() } }
  }
 }

private fun MainActivity.reminderTitle(target: ReminderTarget): String? = when (target.kind) {
  "milestone" -> extras.milestone(target.id)?.title
  "collection" -> target.collection.takeIf { it in smartCollectionNames || it in myCollectionNames }
  "memory" -> db.get(target.id)?.takeIf { photos.accessible(it) }?.title
  else -> null
 }

internal fun MainActivity.openReminderTarget(target: ReminderTarget, back: () -> Unit) {
  if (reminderTitle(target) == null) { toast("提醒关联的资料已不可用"); return }
  when (target.kind) {
   "milestone" -> showMilestone(target.id)
   "collection" -> showCollection(target.collection)
   "memory" -> detail(target.id, back=back)
  }
 }
