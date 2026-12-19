// 浏览和调整人物、地点分组。
package com.bitocean.dropzone

import android.app.*
import android.content.*
import android.graphics.*
import android.os.*
import android.view.*
import android.widget.*
import androidx.work.WorkManager

internal fun MainActivity.groupedPhotos(kind: String) {
  val places = kind == PhotoGroupingWorker.PLACE
  val title = if (places) "地点" else "同人分组"
  frame(title,true,false,backAction={if(places) home() else showCollection("人物")}); pageRefresh={groupedPhotos(kind)}
  refreshReviewPage={groupedPhotos(kind)}
  val enabled = PhotoGroupingWorker.enabled(this,kind)
  txt(content, if (places) getString(R.string.photo_group_screen_text_001) else
   getString(R.string.photo_group_screen_text_002),14,false,muted)
  gap(content,8)
  subtle(content,if (enabled) getString(R.string.photo_group_screen_text_003) else if (places) getString(R.string.photo_group_screen_text_004) else getString(R.string.photo_group_screen_text_005)) {
   if (enabled) {
    performData({ photoGroupRepository.setEnabled(kind,false) }) { groupedPhotos(kind) }
   } else AlertDialog.Builder(this).setTitle(if (places) getString(R.string.photo_group_screen_text_006) else getString(R.string.photo_group_screen_text_007))
    .setMessage(if (places) getString(R.string.photo_group_screen_text_008) else
     getString(R.string.photo_group_screen_text_009))
    .setNegativeButton(getString(R.string.detail_screen_text_020),null).setPositiveButton(getString(R.string.media_actions_text_004)) { _,_ ->
     if (places && !PhotoGroupingWorker.hasLocation(this)) locationPermission.launch(android.Manifest.permission.ACCESS_MEDIA_LOCATION)
     else {
      performData({ photoGroupRepository.setEnabled(kind,true) }) { groupedPhotos(kind) }
     }
    }.show()
  }
  if (places) txt(content,getString(R.string.photo_group_screen_text_010),12,false,muted)
  if (enabled) {
   val status = txt(content,"",13,false,muted)
   val manager = WorkManager.getInstance(this)
   val work = manager.getWorkInfosForUniqueWorkLiveData(PhotoGroupingWorker.key(kind))
   groupWork = work
   val list = col(content)
   fun fillGroups() {
    list.removeAllViews()
    val available = accessibleMemories().filter { it.kind=="photo" }.associateBy { it.id }
    for (group in uiExtras.groups(kind)) {
     val members = uiExtras.members(group.id).filter { it in available }
     if (members.isNotEmpty()) {
      val tile = card(list)
       val info = if (places) tile else {
        val line = row(tile)
        showFaceCover(line,group.id,available,66)
        col(line)
       }
       txt(info,groupName(kind,group),16,true)
       txt(info,getString(R.string.photo_group_screen_text_011, members.size),13,false,muted)
      tile.setOnClickListener { showPhotoGroup(kind,group.id) }
     }
    }
    if (list.childCount == 0) txt(list,getString(R.string.photo_group_screen_text_012),13,false,muted)
   }
   fillGroups()
   work.observe(this) { records ->
    val active = records.firstOrNull { !it.state.isFinished }
    val count = active?.progress?.getInt("total",0) ?: 0
    status.text = when {
     count > 0 -> getString(R.string.photo_group_screen_text_013, active?.progress?.getInt("done",0), count)
     active != null -> getString(R.string.photo_group_screen_text_014)
     records.firstOrNull()?.state == androidx.work.WorkInfo.State.FAILED -> getString(R.string.photo_group_screen_text_015)
     else -> getString(R.string.photo_group_screen_text_016)
    }
    if (active == null) fillGroups()
   }
   gap(content,8)
   subtle(content,getString(R.string.photo_group_screen_text_017)) { performData({photoGroupRepository.requestScan(kind)}) }
  } else if (places) {
   val available = accessibleMemories().mapTo(mutableSetOf()) { it.id }
   for (group in uiExtras.groups(kind)) {
    val count = uiExtras.members(group.id).count { it in available }
    if (count > 0) subtle(content,getString(R.string.photo_group_screen_text_018, groupName(kind,group), count)) { showPhotoGroup(kind,group.id) }
   }
  }
 }

internal fun MainActivity.groupName(kind: String, group: PhotoGroup): String {
  if (group.name.isNotBlank()) return group.name
  if (kind != PhotoGroupingWorker.PLACE) return getString(R.string.photo_group_screen_text_019)
  val lat = group.latitude ?: return getString(R.string.photo_group_screen_text_020)
  val lon = group.longitude ?: return getString(R.string.photo_group_screen_text_020)
  return offlinePlaces.nearbyCity(lat,lon)?.plus(getString(R.string.photo_group_screen_text_021))
   ?: String.format(java.util.Locale.ROOT, getString(R.string.photo_group_screen_text_022), lat, lon)
 }

private fun MainActivity.showPhotoGroup(kind: String,id: Long) {
  val groups = uiExtras.groups(kind)
  val group = groups.firstOrNull { it.id == id } ?: return groupedPhotos(kind)
  if (kind == PhotoGroupingWorker.FACE && !PhotoGroupingWorker.enabled(this,kind)) return groupedPhotos(kind)
  val name = groupName(kind,group)
  frame(name,true,false,backAction={groupedPhotos(kind)}); pageRefresh={showPhotoGroup(kind,id)}
  refreshReviewPage={showPhotoGroup(kind,id)}
  val members = uiExtras.members(id)
  val available = accessibleMemories().filter { it.kind=="photo" }.associateBy { it.id }
  val items = available.values.filter { it.id in members }
  if (kind == PhotoGroupingWorker.FACE) {
   val header = row(content)
   showFaceCover(header,id,items.associateBy { it.id },86)
   txt(header,getString(R.string.photo_group_screen_text_023),16,true)
  }
  memoryList(items,back={showPhotoGroup(kind,id)})
  gap(content,8)
  subtle(content,getString(R.string.photo_group_screen_text_024)) { askName(getString(R.string.photo_group_screen_text_024),name) { value -> performData({ photoGroupRepository.rename(id,value) }) { showPhotoGroup(kind,id) } } }
  gap(content,8)
  if (items.isNotEmpty()) subtle(content,getString(R.string.photo_group_screen_text_025)) {
   pickCards(getString(R.string.photo_group_screen_text_026),items.map(::pickOption),emptySet(),single=true) { chosen ->
    val item = items.first { it.id.toString() in chosen }
    val destinations = groups.filter { it.id != id }
    val choices = listOf(PickOption("remove",getString(R.string.photo_group_screen_text_027),getString(R.string.photo_group_screen_text_028)),PickOption("split",getString(R.string.photo_group_screen_text_027),getString(R.string.photo_group_screen_text_029))) +
     destinations.map { groupOption(kind,it,available) }
    pickCards(getString(R.string.photo_group_screen_text_030),choices,emptySet(),single=true) { selection ->
     when(val option = selection.single()) {
      "remove" -> { performData({ photoGroupRepository.move(id,item.id,null) }) { showPhotoGroup(kind,id) } }
      "split" -> askName(getString(R.string.photo_group_screen_text_031)) { value -> performData({ photoGroupRepository.split(id,item.id,value) }) { showPhotoGroup(kind,id) } }
      else -> { performData({ photoGroupRepository.move(id,item.id,option.toLong()) }) { showPhotoGroup(kind,id) } }
     }
    }
   }
  }
  val otherGroups = groups.filter { it.id != id && uiExtras.members(it.id).isNotEmpty() }
  if (otherGroups.isNotEmpty()) {
   gap(content,8)
   subtle(content,getString(R.string.photo_group_screen_text_032)) {
    pickCards(getString(R.string.photo_group_screen_text_033),otherGroups.map { groupOption(kind,it,available) },emptySet(),single=true) { chosen ->
     val destination = chosen.single().toLong()
     performData({ photoGroupRepository.merge(id,destination) }) { showPhotoGroup(kind,destination) }
    }
   }
  }
 }

// 手动指定照片的地点分组。
internal fun MainActivity.assignPlace(item: Memory, back: () -> Unit) {
  val kind = PhotoGroupingWorker.PLACE
  val groups = uiExtras.groups(kind)
  val choices = listOf(getString(R.string.photo_group_screen_text_034),getString(R.string.photo_group_screen_text_035)) + groups.map { groupName(kind,it) }
  AlertDialog.Builder(this).setTitle(getString(R.string.detail_screen_text_010)).setItems(choices.toTypedArray()) { _, index ->
   if (index == 0) askName(getString(R.string.photo_group_screen_text_036)) { name ->
    performData({ photoGroupRepository.assignNewPlace(item.id,name) }) { back() }
   } else {
    performData({ photoGroupRepository.assignPlace(item.id,if(index == 1) null else groups[index-2].id) }) { back() }
   }
  }.show()
 }
