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
  frame(title,true,false,backAction={if(places) home() else showCollection("人物")})
  refreshReviewPage={groupedPhotos(kind)}
  val enabled = PhotoGroupingWorker.enabled(this,kind)
  txt(content, if (places) "根据照片自带的拍摄坐标在本机分组，也可以在照片详情手动指定地点。" else
   "在本机检测脸部并建议同人分组。可命名、合并分组或调整误分的照片。",14,false,muted)
  gap(content,8)
  subtle(content,if (enabled) "关闭并清除自动分组" else if (places) "开启拍摄地点归类" else "开启同人分组") {
   if (enabled) {
    PhotoGroupingWorker.setEnabled(this,extras,kind,false)
    groupedPhotos(kind)
   } else AlertDialog.Builder(this).setTitle(if (places) "允许读取照片的拍摄地点？" else "允许在设备上分析照片中的人脸？")
    .setMessage(if (places) "仅分析已加入且仍有访问权的照片。地点数据只保存在本机。" else
     "仅分析已加入且仍有访问权的照片。脸部特征只保存在本机，可随时清除。")
    .setNegativeButton("取消",null).setPositiveButton("开启") { _,_ ->
     if (places && !PhotoGroupingWorker.hasLocation(this)) locationPermission.launch(android.Manifest.permission.ACCESS_MEDIA_LOCATION)
     else {
      PhotoGroupingWorker.setEnabled(this,extras,kind,true)
      groupedPhotos(kind)
     }
    }.show()
  }
  if (places) txt(content,"城市名为离线估算 · 地名数据来自 GeoNames",12,false,muted)
  if (enabled) {
   val status = txt(content,"",13,false,muted)
   val manager = WorkManager.getInstance(this)
   val work = manager.getWorkInfosForUniqueWorkLiveData(PhotoGroupingWorker.key(kind))
   groupWork = work
   val list = col(content)
   fun fillGroups() {
    list.removeAllViews()
    val available = accessibleMemories().filter { it.kind=="photo" }.associateBy { it.id }
    for (group in extras.groups(kind)) {
     val members = extras.members(group.id).filter { it in available }
     if (members.isNotEmpty()) {
      val tile = card(list)
       val info = if (places) tile else {
        val line = row(tile)
        showFaceCover(line,group.id,available,66)
        col(line)
       }
       txt(info,groupName(kind,group),16,true)
       txt(info,"${members.size} 张照片",13,false,muted)
      tile.setOnClickListener { showPhotoGroup(kind,group.id) }
     }
    }
    if (list.childCount == 0) txt(list,"暂时没有可显示的分组",13,false,muted)
   }
   fillGroups()
   work.observe(this) { records ->
    val active = records.firstOrNull { !it.state.isFinished }
    val count = active?.progress?.getInt("total",0) ?: 0
    status.text = when {
     count > 0 -> "本机整理中 · ${active?.progress?.getInt("done",0)} / $count"
     active != null -> "等待本机整理…"
     records.firstOrNull()?.state == androidx.work.WorkInfo.State.FAILED -> "本次整理未完成，可重新整理"
     else -> "已更新"
    }
    if (active == null) fillGroups()
   }
   gap(content,8)
   subtle(content,"整理新照片") { PhotoGroupingWorker.enqueue(this,kind) }
  } else if (places) {
   val available = accessibleMemories().mapTo(mutableSetOf()) { it.id }
   for (group in extras.groups(kind)) {
    val count = extras.members(group.id).count { it in available }
    if (count > 0) subtle(content,"${groupName(kind,group)} · $count 张") { showPhotoGroup(kind,group.id) }
   }
  }
 }

internal fun MainActivity.groupName(kind: String, group: PhotoGroup): String {
  if (group.name.isNotBlank()) return group.name
  if (kind != PhotoGroupingWorker.PLACE) return "未命名人物"
  val lat = group.latitude ?: return "未命名地点"
  val lon = group.longitude ?: return "未命名地点"
  return offlinePlaces.nearbyCity(lat,lon)?.plus("附近")
   ?: String.format(java.util.Locale.ROOT, "拍摄地 %.3f°, %.3f°", lat, lon)
 }

private fun MainActivity.showPhotoGroup(kind: String,id: Long) {
  val groups = extras.groups(kind)
  val group = groups.firstOrNull { it.id == id } ?: return groupedPhotos(kind)
  if (kind == PhotoGroupingWorker.FACE && !PhotoGroupingWorker.enabled(this,kind)) return groupedPhotos(kind)
  val name = groupName(kind,group)
  frame(name,true,false,backAction={groupedPhotos(kind)})
  refreshReviewPage={showPhotoGroup(kind,id)}
  val members = extras.members(id)
  val available = accessibleMemories().filter { it.kind=="photo" }.associateBy { it.id }
  val items = available.values.filter { it.id in members }
  if (kind == PhotoGroupingWorker.FACE) {
   val header = row(content)
   showFaceCover(header,id,items.associateBy { it.id },86)
   txt(header,"该人物的照片",16,true)
  }
  for (item in items) memoryRow(item,back={showPhotoGroup(kind,id)})
  gap(content,8)
  subtle(content,"重命名分组") { askName("重命名分组",name) { extras.renameGroup(id,it);showPhotoGroup(kind,id) } }
  gap(content,8)
  if (items.isNotEmpty()) subtle(content,"调整误分照片") {
   pickCards("选择要调整的照片",items.map(::pickOption),emptySet(),single=true) { chosen ->
    val item = items.first { it.id.toString() in chosen }
    val destinations = groups.filter { it.id != id }
    val choices = listOf(PickOption("remove","分组","移出分组"),PickOption("split","分组","拆到新分组")) +
     destinations.map { groupOption(kind,it,available) }
    pickCards("选择移动目标",choices,emptySet(),single=true) { selection ->
     when(val option = selection.single()) {
      "remove" -> { extras.moveMember(id,item.id,null);showPhotoGroup(kind,id) }
      "split" -> askName("新分组名称") { extras.moveMember(id,item.id,extras.createGroup(kind,it));showPhotoGroup(kind,id) }
      else -> { extras.moveMember(id,item.id,option.toLong());showPhotoGroup(kind,id) }
     }
    }
   }
  }
  val otherGroups = groups.filter { it.id != id && extras.members(it.id).isNotEmpty() }
  if (otherGroups.isNotEmpty()) {
   gap(content,8)
   subtle(content,"合并到其他分组") {
    pickCards("选择目标分组",otherGroups.map { groupOption(kind,it,available) },emptySet(),single=true) { chosen ->
     val destination = chosen.single().toLong()
     extras.mergeGroups(id,destination)
     showPhotoGroup(kind,destination)
    }
   }
  }
 }

// 手动指定照片的地点分组。
internal fun MainActivity.assignPlace(item: Memory, back: () -> Unit) {
  val kind = PhotoGroupingWorker.PLACE
  val groups = extras.groups(kind)
  val choices = listOf("新建地点","移出地点分组") + groups.map { groupName(kind,it) }
  AlertDialog.Builder(this).setTitle("手动指定地点").setItems(choices.toTypedArray()) { _, index ->
   if (index == 0) askName("地点名称") { name ->
    extras.setPlace(item.id,extras.createGroup(kind,name));back()
   } else {
    extras.setPlace(item.id,if(index == 1) null else groups[index-2].id)
    back()
   }
  }.show()
 }
