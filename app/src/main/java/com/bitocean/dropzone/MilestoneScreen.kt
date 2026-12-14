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
  frame("记忆流沙", back=true, nav=false, backAction={flow()})
  txt(content,"把重要日期留在自己的主题里，未来可以倒数，过去可以回看。",14,false,muted)
  for ((id, name) in extras.themes()) {
   val tile = card(content)
   txt(tile, name, 17, true)
   txt(tile, "${extras.milestones(id).size} 个记忆标尺", 13, false, muted)
   tile.setOnClickListener { memoryTheme(id) }
  }
  gap(content, 8)
  primary(content, "＋ 新建主题合集") { askName("新建主题合集") { extras.saveTheme(it); memorySands() } }
 }

private fun MainActivity.memoryTheme(id: Long) {
  val name = extras.themes().firstOrNull { it.first == id }?.second ?: return memorySands()
  frame(name, back=true, nav=false, backAction={memorySands()})
  for (mark in extras.milestones(id)) {
   val tile = card(content)
   txt(tile, mark.title, 17, true)
   txt(tile, "${mark.day} · ${milestoneDistance(mark.day)}", 13, false, muted)
   tile.setOnClickListener { showMilestone(mark.id) }
  }
  gap(content, 8)
  primary(content,"＋ 新建记忆标尺") { editMilestone(id) }
  gap(content, 8)
  subtle(content,"重命名主题") { askName("重命名主题", name) { extras.saveTheme(it, id); memoryTheme(id) } }
  gap(content, 8)
  subtle(content,"删除主题") {
   AlertDialog.Builder(this).setTitle("删除这个主题及其中的标尺？").setMessage("已有照片、事件和日记会保留。")
    .setNegativeButton("取消",null).setPositiveButton("删除") { _,_ ->
     synchronized(Store.photoLock) {
      extras.milestones(id).forEach { ReminderWorker.cancel(this, ReminderTarget("milestone", it.id)) }
      extras.deleteTheme(id)
     }
     memorySands()
    }.show()
  }
 }

// 计算标尺日期与当前日期的间隔。
private fun MainActivity.milestoneDistance(day: LocalDate): String {
  val delta = java.time.temporal.ChronoUnit.DAYS.between(LocalDate.now(), day)
  return when {
   delta > 0 -> "还有 ${delta} 天"
   delta < 0 -> "已过去 ${-delta} 天"
   else -> "就是今天"
  }
 }

private fun MainActivity.editMilestone(theme: Long, mark: Milestone? = null) {
  frame(if (mark == null) "新建记忆标尺" else "编辑记忆标尺", true, false,
   backAction={if (mark == null) memoryTheme(theme) else showMilestone(mark.id)})
  val name = EditText(this).apply { hint="标题"; setSingleLine(); setText(mark?.title.orEmpty()); content.addView(this) }
  val body = EditText(this).apply { hint="这一天发生了什么？"; minLines=3; setText(mark?.body.orEmpty()); content.addView(this) }
  var day = mark?.day ?: LocalDate.now()
  gap(content, 8)
  val date = subtle(content, "日期 · $day") {
   pickEventDate("选择重要日期", day) { selected ->
    day = selected
    (content.findViewWithTag<TextView>("milestone-date"))?.text = "日期 · $day"
   }
  }
  date.tag = "milestone-date"
  gap(content, 8)
  primary(content, "保存记忆标尺") {
   val title = name.text.toString().trim()
   if (title.isBlank()) name.error = "请输入标题"
   else showMilestone(extras.saveMilestone(theme, mark?.id, title, day, body.text.toString().trim()))
  }
 }

internal fun MainActivity.showMilestone(id: Long) {
  val mark = extras.milestone(id) ?: return memorySands()
  frame("记忆标尺", true, false, backAction={memoryTheme(mark.theme)})
  val header = card(content)
  txt(header, mark.title, 21, true)
  txt(header, "${mark.day} · ${milestoneDistance(mark.day)}", 14, true, blue)
  if (mark.body.isNotBlank()) { gap(header,8); txt(header,mark.body,15) }
  reminderButton(ReminderTarget("milestone", id), mark.title, mark.day) { showMilestone(id) }
  section(if (mark.byDate) "当天拍摄" else "已关联的资料")
  refreshReviewPage={showMilestone(id)}
  val visible = accessibleMemories()
  val collections = extras.collectionLinks(id)
  if (collections.isNotEmpty()) {
   txt(content, "我的合集 · " + collections.joinToString("、"), 13, true, blue)
   txt(content, "合集里的资料更新时，这里也会更新。", 12, false, muted)
  }
  val collectionItems = visible.filter { item -> tagsOf(item).any { it in collections } }.mapTo(mutableSetOf()) { it.id }
  val items = extras.material(mark, visible, collectionItems)
  if (items.isEmpty()) txt(content, if (mark.byDate) "记忆库里还没有当天拍摄的照片" else "暂时没有可访问的关联资料", 13, false, muted)
  items.forEach { memoryRow(it, back={showMilestone(id)}) }
  gap(content, 8)
  subtle(content,"选择照片、事件或我的合集") { chooseMilestoneLinks(mark) }
  if (!mark.byDate) {
   gap(content, 8)
   subtle(content,"改为自动显示当天照片") { extras.setLinks(id, emptySet(), true); showMilestone(id) }
  }
  gap(content, 8)
  subtle(content,"编辑记忆标尺") { editMilestone(mark.theme, mark) }
  gap(content, 8)
  subtle(content,"删除记忆标尺") {
   AlertDialog.Builder(this).setTitle("删除这张记忆标尺？").setNegativeButton("取消",null)
    .setPositiveButton("删除") { _,_ ->
     synchronized(Store.photoLock) {
      extras.deleteMilestone(id)
      ReminderWorker.cancel(this, ReminderTarget("milestone", id))
     }
     memoryTheme(mark.theme)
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
   PickOption("collection:$name","我的合集",name,cover,"$name · $count 项")
  }
  val options = available.map(::pickOption) + collectionOptions
  val selected = extras.links(mark.id).mapTo(mutableSetOf()) { it.toString() }
  selected.addAll(extras.collectionLinks(mark.id).map { "collection:$it" })
  pickCards("选择关联资料",options,selected) { chosen ->
   val ids = chosen.mapNotNull(String::toLongOrNull).toSet()
   val collections = myCollectionNames.filterTo(mutableSetOf()) { "collection:$it" in chosen }
   extras.setLinks(mark.id,ids,ids.isEmpty() && collections.isEmpty(),collections)
   showMilestone(mark.id)
  }
 }
