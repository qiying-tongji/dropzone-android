// 集中分组写入的授权、类型校验与事务；创建并移动必须同时成功。
package com.bitocean.dropzone

import android.content.Context
import android.net.Uri

internal class PhotoGroupRepository(
    context: Context, private val store: Store, photos: PhotoLibrary,
    private val accessible: (Memory) -> Boolean = {
        photos.accessible(it) && photos.readable(Uri.parse(it.uri))
    }
) {
    private val context = context.applicationContext
    private val extras = MemoryExtras(store)

    private fun kind(value: String) {
        require(value in setOf(PhotoGroupingWorker.FACE, PhotoGroupingWorker.PLACE)) { "分组类型无效" }
    }
    private fun group(id: Long): Pair<String, PhotoGroup> {
        for (type in listOf(PhotoGroupingWorker.FACE, PhotoGroupingWorker.PLACE)) {
            extras.groups(type).firstOrNull { it.id == id }?.let { return type to it }
        }
        error("分组已移除")
    }
    private fun photo(id: Long) = requireNotNull(store.get(id)?.takeIf {
        it.kind == "photo" && it.state != "unavailable" && accessible(it)
    }) { "照片已无法访问" }

    fun setEnabled(type: String, enabled: Boolean) = synchronized(Store.photoLock) {
        kind(type)
        require(!enabled || type != PhotoGroupingWorker.PLACE || PhotoGroupingWorker.hasLocation(context)) {
            "未授权读取拍摄地点"
        }
        PhotoGroupingWorker.setEnabled(context, extras, type, enabled)
        DataChanges.committed()
    }

    fun requestScan(type: String) {
        kind(type)
        require(PhotoGroupingWorker.enabled(context, type)) { "分组尚未开启" }
        PhotoGroupingWorker.enqueue(context, type)
    }
    fun scheduleIfEnabled(type: String) {
        kind(type)
        if(PhotoGroupingWorker.enabled(context,type))PhotoGroupingWorker.enqueue(context,type)
    }

    fun rename(id: Long, name: String) = synchronized(Store.photoLock) {
        require(name.isNotBlank()) { "请输入分组名称" }
        group(id)
        require(extras.members(id).any { member ->
            store.get(member)?.let { it.kind=="photo" && it.state!="unavailable" && accessible(it) } == true
        }) { "分组已无可访问照片" }
        extras.renameGroup(id, name.trim())
    }

    fun move(source: Long, item: Long, destination: Long?) = synchronized(Store.photoLock) {
        val type = group(source).first
        photo(item)
        require(item in extras.members(source)) { "照片分组已变化" }
        destination?.let { require(group(it).first == type) { "不能跨类型移动分组" } }
        extras.moveMember(source, item, destination)
    }

    fun split(source: Long, item: Long, name: String): Long = synchronized(Store.photoLock) {
        require(name.isNotBlank()) { "请输入分组名称" }
        val type = group(source).first
        photo(item)
        require(item in extras.members(source)) { "照片分组已变化" }
        var created = 0L
        extras.transaction {
            created = extras.createGroup(type, name.trim())
            extras.moveMember(source, item, created)
        }
        created
    }

    fun merge(source: Long, destination: Long) = synchronized(Store.photoLock) {
        require(source != destination) { "不能合并到自身" }
        require(group(source).first == group(destination).first) { "不能跨类型合并分组" }
        (extras.members(source) + extras.members(destination)).forEach { photo(it) }
        extras.mergeGroups(source, destination)
    }

    fun assignPlace(item: Long, destination: Long?) = synchronized(Store.photoLock) {
        photo(item)
        destination?.let { require(group(it).first == PhotoGroupingWorker.PLACE) { "目标不是地点分组" } }
        extras.setPlace(item, destination)
    }

    fun assignNewPlace(item: Long, name: String): Long = synchronized(Store.photoLock) {
        require(name.isNotBlank()) { "请输入地点名称" }
        photo(item)
        var created = 0L
        extras.transaction {
            created = extras.createGroup(PhotoGroupingWorker.PLACE, name.trim())
            extras.setPlace(item, created)
        }
        created
    }
}
