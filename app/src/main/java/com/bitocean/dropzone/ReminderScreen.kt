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
  val reminder = uiExtras.reminder(target)
  gap(content, 8)
  subtle(content, if (reminder == null) getString(R.string.reminder_screen_text_001) else getString(R.string.reminder_screen_text_002, reminderTime(reminder))) {
    manageReminder(target,name,date,refresh)
  }
}
internal fun MainActivity.manageReminder(target: ReminderTarget,name:String,date:LocalDate?=null,refresh:()->Unit){
    val reminder=uiExtras.reminder(target)
    val choose = { pickReminderTime(target, date, refresh) }
   if (reminder == null) choose()
   else AlertDialog.Builder(this).setTitle("$name · ${reminderTime(reminder)}")
    .setItems(arrayOf(getString(R.string.reminder_screen_text_003), getString(R.string.reminder_screen_text_004), getString(R.string.reminder_screen_text_005))) { _, index ->
     when (index) {
      0 -> choose()
      1 -> {
       performData({ reminderRepository.complete(reminder) }) { refresh() }
      }
      2 -> {
       performData({ reminderRepository.cancel(target,reminder.version) }) { refresh() }
      }
     }
    }.show()
 }

private fun MainActivity.reminderTime(reminder: Reminder): String {
  val date = java.time.Instant.ofEpochMilli(reminder.time).atZone(ZoneId.systemDefault())
  val value = date.format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"))
  val state = when (reminder.state) {
   "done" -> getString(R.string.reminder_screen_text_006)
   "sent" -> getString(R.string.reminder_screen_text_007)
   "missed" -> getString(R.string.reminder_screen_text_008)
   else -> if (reminder.time <= System.currentTimeMillis()) getString(R.string.reminder_screen_text_009) else getString(R.string.reminder_screen_text_010)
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


internal fun MainActivity.pickReminderTime(target: ReminderTarget, date: LocalDate?, refresh: () -> Unit) {
  val now = java.time.ZonedDateTime.now()
  val previous = uiExtras.reminder(target)?.let { java.time.Instant.ofEpochMilli(it.time).atZone(now.zone) }
  val suggestion = if (previous == null && target.kind == "memory") {
   uiData.get(target.id)?.takeIf { it.kind == "photo" && photos.accessible(it) }?.let { ocrReminderSuggestion(it.ocr) }
  } else null
  val initial = (previous?.toLocalDate() ?: suggestion?.toLocalDate() ?: date ?: now.toLocalDate()).coerceAtLeast(now.toLocalDate())
  pickEventDate(if(suggestion==null) getString(R.string.reminder_screen_text_011) else getString(R.string.reminder_screen_text_012), initial, now.toLocalDate()) { day ->
   val time = previous ?: suggestion?.atZone(now.zone) ?: now.plusMinutes(5)
   TimePickerDialog(this, { _,hour,minute ->
    val trigger = day.atTime(hour,minute).atZone(now.zone).toInstant().toEpochMilli()
    if (trigger <= System.currentTimeMillis()) toast(getString(R.string.reminder_screen_text_013))
    else {
     performData({ reminderRepository.schedule(target,trigger) }) {
      if (Build.VERSION.SDK_INT >= 33 && !ReminderWorker.notificationsAllowed(this))
       notificationPermission.launch(android.Manifest.permission.POST_NOTIFICATIONS)
      refresh()
     }
    }
   },time.hour,time.minute,true).apply { setTitle(getString(R.string.reminder_screen_text_014)); show() }
  }
 }

internal fun MainActivity.reminderList() {
  frame("记忆提醒", true, false, backAction={flow()}); pageRefresh={reminderList()}
  primary(content,"＋ 新建提醒"){
   val candidates=visibleItems().filter { it.kind in setOf("photo","event") && photos.accessible(it) }
   val groups=smartCollectionNames+myCollectionNames
   pickCards("选择提醒对象",candidates.map(::pickOption)+groups.map { PickOption("c:"+it,"合集",it) },emptySet(),single=true){chosen ->
    val key=chosen.single()
    val name=key.removePrefix("c:")
    val target=if(key.startsWith("c:"))ReminderTarget("collection",name.hashCode().toLong(),name)
        else ReminderTarget("memory",key.toLong())
    manageReminder(target,reminderTitle(target).orEmpty()){reminderList()}
   }
  }
  val reminders = uiExtras.reminders().filter { reminderTitle(it.target) != null }
  if (reminders.isEmpty()) txt(content,getString(R.string.reminder_screen_text_015),14,false,muted)
  for (reminder in reminders) {
   val tile = card(content)
   txt(tile, reminderTitle(reminder.target).orEmpty(), 16, true)
   txt(tile, reminderTime(reminder), 13, false, muted)
   tile.setOnClickListener { openReminderTarget(reminder.target) { reminderList() } }
  }
 }

private fun MainActivity.reminderTitle(target: ReminderTarget): String? = when (target.kind) {
  "collection" -> target.collection.takeIf { it in smartCollectionNames || it in myCollectionNames }
  "memory" -> uiData.get(target.id)?.takeIf { photos.accessible(it) }?.title
  else -> null
 }

internal fun MainActivity.openReminderTarget(target: ReminderTarget, back: () -> Unit) {
  if (reminderTitle(target) == null) { toast(getString(R.string.reminder_screen_text_016)); return }
  when (target.kind) {
   "collection" -> showCollection(target.collection)
   "memory" -> detail(target.id, back=back)
  }
 }
