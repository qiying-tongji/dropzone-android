// 诊断与业务数据分开保存，最多 150 条，仅含无正文的结构化元数据。
package com.bitocean.dropzone.ai

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

internal object AiDiagnosticStore {
    @Synchronized fun attach(context: Context) {
        if(AiDiagnostics.sink != null) return
        val prefs=context.getSharedPreferences("ai_diagnostics",0)
        val saved=runCatching {
            val rows=JSONArray(prefs.getString("events","[]"))
            (0 until rows.length()).map { index -> rows.getJSONObject(index).let {
                AiDiagnosticEvent(it.getString("call"),it.getString("stage"),it.getLong("elapsed"),
                    it.getString("outcome"),it.getString("metadata"))
            } }
        }.getOrDefault(emptyList())
        AiDiagnostics.restore(saved)
        AiDiagnostics.sink = { rows ->
            val json=JSONArray(rows.map { JSONObject().put("call",it.call).put("stage",it.stage)
                .put("elapsed",it.elapsedMillis).put("outcome",it.outcome).put("metadata",it.metadata) })
            prefs.edit().putString("events",json.toString()).apply()
        }
    }
}
