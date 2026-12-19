// 可在 JVM 验证的编辑规则，平台仓储在执行 SQL 前统一调用。
package com.bitocean.dropzone

import java.time.LocalDate

internal object ItemValidation {
    fun check(draft: ItemDraft) {
        require(draft.title.isNotBlank()) { "请输入标题" }
        require(draft.kind in setOf("photo","link","text","journal","event")) { "资料类型无效" }
        val date=draft.date.trim().ifBlank { null }
        require(date!=null || draft.kind=="photo") { "请输入日期" }
        val parsed=date?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
        require(date==null || parsed!=null) { "请使用 YYYY-MM-DD" }
        if(draft.end.isNotBlank()) {
            val end=runCatching { LocalDate.parse(draft.end) }.getOrNull()
            require(draft.kind=="event" && parsed!=null && end!=null && end>=parsed) { "结束日期不能早于开始日期" }
        }
        if(draft.kind=="link")require(Search.linkKey(draft.uri.trim())!=null) { "请输入 http 或 https 链接" }
    }
}
