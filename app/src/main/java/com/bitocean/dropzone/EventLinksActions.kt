// 供未迁移的详情页面读取当前可访问资料的事件关系。
package com.bitocean.dropzone

internal fun MainActivity.eventLinks(items: List<Memory> = accessibleMemories()): EventLinks =
    EventLinks(items, uiData.attachments)
