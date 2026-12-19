// 记忆主题、标尺及关联资料管理。
package com.bitocean.dropzone

import android.app.*
import android.content.*
import android.graphics.*
import android.os.*
import android.view.*
import android.widget.*
import java.time.LocalDate

internal fun MainActivity.memorySands() {
  frame("记忆流沙", back=true, nav=false, backAction={flow()}); pageRefresh={memorySands()}
  txt(content,getString(R.string.milestone_screen_text_001),14,false,muted)
  for ((id, name) in uiExtras.themes()) {
   val tile = card(content)
   txt(tile, name, 17, true)
   txt(tile, getString(R.string.milestone_screen_text_002, uiExtras.milestones(id).size), 13, false, muted)
   tile.setOnClickListener { memoryTheme(id) }
  }
  gap(content, 8)
  primary(content, getString(R.string.milestone_screen_text_003)) { askName(getString(R.string.milestone_screen_text_004)) { name -> performData({ extras.saveTheme(name) }) { memorySands() } } }
 }

private fun MainActivity.memoryTheme(id: Long) {
  val name = uiExtras.themes().firstOrNull { it.first == id }?.second ?: return memorySands()
  frame(name, back=true, nav=false, backAction={memorySands()}); pageRefresh={memoryTheme(id)}
  for (mark in uiExtras.milestones(id)) {
   val tile = card(content)
   txt(tile, mark.title, 17, true)
   txt(tile, "${mark.day} · ${milestoneDistance(mark.day)}", 13, false, muted)
   tile.setOnClickListener { showMilestone(mark.id) }
  }
  gap(content, 8)
  primary(content,getString(R.string.milestone_screen_text_005)) { editMilestone(id) }
  gap(content, 8)
  subtle(content,getString(R.string.milestone_screen_text_006)) { askName(getString(R.string.milestone_screen_text_006), name) { value -> performData({ extras.saveTheme(value,id) }) { memoryTheme(id) } } }
  gap(content, 8)
  subtle(content,getString(R.string.milestone_screen_text_007)) {
   AlertDialog.Builder(this).setTitle(getString(R.string.milestone_screen_text_008)).setMessage(getString(R.string.milestone_screen_text_009))
    .setNegativeButton(getString(R.string.detail_screen_text_020),null).setPositiveButton(getString(R.string.milestone_screen_text_010)) { _,_ ->
     performData({ synchronized(Store.photoLock) {
      extras.milestones(id).forEach { reminderRepository.cancel(ReminderTarget("milestone", it.id)) }
      extras.deleteTheme(id)
     } }) { memorySands() }
    }.show()
  }
 }

// 计算标尺日期与当前日期的间隔。
private fun MainActivity.milestoneDistance(day: LocalDate): String {
  val delta = java.time.temporal.ChronoUnit.DAYS.between(LocalDate.now(), day)
  return when {
   delta > 0 -> getString(R.string.milestone_screen_text_011, delta)
   delta < 0 -> getString(R.string.milestone_screen_text_012, -delta)
   else -> getString(R.string.milestone_screen_text_013)
  }
 }

private fun MainActivity.editMilestone(theme: Long, mark: Milestone? = null) {
  frame(if (mark == null) getString(R.string.milestone_screen_text_014) else getString(R.string.milestone_screen_text_015), true, false,
   backAction={if (mark == null) memoryTheme(theme) else showMilestone(mark.id)})
  val name = EditText(this).apply { hint=getString(R.string.editor_screen_text_001); setSingleLine(); setText(mark?.title.orEmpty()); content.addView(this) }
  val body = EditText(this).apply { hint=getString(R.string.milestone_screen_text_016); minLines=3; setText(mark?.body.orEmpty()); content.addView(this) }
  var day = mark?.day ?: LocalDate.now()
  gap(content, 8)
  val date = subtle(content, getString(R.string.milestone_screen_text_017, day)) {
   pickEventDate(getString(R.string.milestone_screen_text_018), day) { selected ->
    day = selected
    (content.findViewWithTag<TextView>("milestone-date"))?.text = getString(R.string.milestone_screen_text_017, day)
   }
  }
  date.tag = "milestone-date"
  gap(content, 8)
  primary(content, getString(R.string.milestone_screen_text_019)) {
   val title = name.text.toString().trim()
   if (title.isBlank()) name.error = getString(R.string.editor_screen_text_019)
   else { val notes=body.text.toString().trim(); performData({ extras.saveMilestone(theme,mark?.id,title,day,notes) }) { showMilestone(it) } }
  }
 }

internal fun MainActivity.showMilestone(id: Long) {
  val mark = uiExtras.milestone(id) ?: return memorySands()
  frame("记忆标尺", true, false, backAction={memoryTheme(mark.theme)}); pageRefresh={showMilestone(id)}
  val header = card(content)
  txt(header, mark.title, 21, true)
  txt(header, "${mark.day} · ${milestoneDistance(mark.day)}", 14, true, blue)
  if (mark.body.isNotBlank()) { gap(header,8); txt(header,mark.body,15) }
  reminderButton(ReminderTarget("milestone", id), mark.title, mark.day) { showMilestone(id) }
  section(if (mark.byDate) getString(R.string.milestone_screen_text_020) else getString(R.string.milestone_screen_text_021))
  refreshReviewPage={showMilestone(id)}
  val visible = accessibleMemories()
  val collections = uiExtras.collectionLinks(id)
  if (collections.isNotEmpty()) {
   txt(content, getString(R.string.milestone_screen_text_022) + collections.joinToString("、"), 13, true, blue)
   txt(content, getString(R.string.milestone_screen_text_023), 12, false, muted)
  }
  val collectionItems = visible.filter { item -> tagsOf(item).any { it in collections } }.mapTo(mutableSetOf()) { it.id }
  val items = uiExtras.material(mark, visible, collectionItems)
  if (items.isEmpty()) txt(content, if (mark.byDate) getString(R.string.milestone_screen_text_024) else getString(R.string.milestone_screen_text_025), 13, false, muted)
  items.forEach { memoryRow(it, back={showMilestone(id)}) }
  gap(content, 8)
  subtle(content,getString(R.string.milestone_screen_text_026)) { chooseMilestoneLinks(mark) }
  if (!mark.byDate) {
   gap(content, 8)
   subtle(content,getString(R.string.milestone_screen_text_027)) { performData({ extras.setLinks(id,emptySet(),true) }) { showMilestone(id) } }
  }
  gap(content, 8)
  subtle(content,getString(R.string.milestone_screen_text_015)) { editMilestone(mark.theme, mark) }
  gap(content, 8)
  subtle(content,getString(R.string.milestone_screen_text_028)) {
   AlertDialog.Builder(this).setTitle(getString(R.string.milestone_screen_text_029)).setNegativeButton(getString(R.string.detail_screen_text_020),null)
    .setPositiveButton(getString(R.string.milestone_screen_text_010)) { _,_ ->
     performData({ synchronized(Store.photoLock) {
      extras.deleteMilestone(id)
      reminderRepository.cancel(ReminderTarget("milestone", id))
     } }) { memoryTheme(mark.theme) }
    }.show()
  }
 }

// 选择标尺所关联的资料。
private fun MainActivity.chooseMilestoneLinks(mark: Milestone) {
  val available = accessibleMemories()
  val membership = available.groupBy { it.kind }
  val collectionOptions = myCollectionNames.map { name ->
   val count = available.count { name in tagsOf(it) }
   val cover = membership["photo"].orEmpty().firstOrNull { name in tagsOf(it) }
   PickOption("collection:$name",getString(R.string.home_screen_text_005),name,cover,getString(R.string.milestone_screen_text_030, name, count))
  }
  val options = available.map(::pickOption) + collectionOptions
  val selected = uiExtras.links(mark.id).mapTo(mutableSetOf()) { it.toString() }
  selected.addAll(uiExtras.collectionLinks(mark.id).map { "collection:$it" })
  pickCards(getString(R.string.detail_screen_text_024),options,selected) { chosen ->
   val ids = chosen.mapNotNull(String::toLongOrNull).toSet()
   val collections = myCollectionNames.filterTo(mutableSetOf()) { "collection:$it" in chosen }
   performData({ extras.setLinks(mark.id,ids,ids.isEmpty() && collections.isEmpty(),collections) }) { showMilestone(mark.id) }
  }
 }
