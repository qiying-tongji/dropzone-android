// 在隔离安装中运行固定混合资料的实际 Search.find。
package com.bitocean.dropzone

import android.app.Activity
import android.os.Bundle
import android.os.Debug
import android.os.SystemClock
import android.util.Log
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import kotlin.concurrent.thread

class MixedSearchPocActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        check(packageName == "com.bitocean.dropzone.mixedpoc") { "Use the isolated PoC build" }
        thread {
            try {
                runBenchmark()
                Log.i(TAG, "Complete")
            } catch (error: Exception) {
                Log.e(TAG, "Failed", error)
            } finally {
                runOnUiThread { finish() }
            }
        }
    }

    private fun runBenchmark() {
        val fixture = JSONObject(File(filesDir, "mixed-fixture.json").readText())
        val array = fixture.getJSONArray("items")
        require(array.length() == 1000)
        val items = (0 until array.length()).map { index ->
            val row = array.getJSONObject(index)
            Memory(row.getLong("id"), row.getString("kind"), row.getString("title"), row.getString("body"),
                row.getString("uri"), row.getString("date"), row.getString("tags"), row.getString("ocr"),
                "ready", false, false, row.getString("labels"), row.getString("labelsEn"))
        }
        val baseline = items.map { it.copy(ocr = "", labels = "", labelsEn = "") }
        val queries = fixture.getJSONArray("queries")
        require(queries.length() == 55)
        val tokenizer = AndroidSearchTokenizer()
        val memory = Debug.MemoryInfo()
        var peakPssKb = 0
        fun sampleMemory() {
            Debug.getMemoryInfo(memory)
            peakPssKb = maxOf(peakPssKb, memory.totalPss)
        }
        val output = File(filesDir, "mixed-results.jsonl")
        output.bufferedWriter().use { writer ->
            fun write(row: JSONObject) { writer.write(row.toString()); writer.newLine(); writer.flush() }
            sampleMemory()
            write(JSONObject().put("type", "environment").put("items", items.size)
                .put("queries", queries.length()).put("sdk", android.os.Build.VERSION.SDK_INT)
                .put("model", android.os.Build.MODEL).put("abi", android.os.Build.SUPPORTED_ABIS.first()))
            for ((mode, records) in listOf("text" to baseline, "ocr_labels" to items)) {
                for (i in 0 until queries.length()) {
                    val query = queries.getJSONObject(i)
                    val parsed = Search.parse(query.getString("text"))
                    repeat(11) { iteration ->
                        val start = SystemClock.elapsedRealtimeNanos()
                        val hits = Search.find(records, emptyMap(), parsed, null, "", tokenizer).take(5)
                        val ms = (SystemClock.elapsedRealtimeNanos() - start) / 1_000_000.0
                        if (iteration > 0) {
                            val row = JSONObject().put("type", "query").put("mode", mode)
                                .put("query_id", query.getString("id")).put("repeat", iteration)
                                .put("query_ms", ms).put("results", JSONArray(hits.map { it.item.id }))
                            if (iteration == 1) row.put("evidence", JSONArray(hits.map { it.evidence }))
                            write(row)
                        }
                    }
                    sampleMemory()
                }
            }
            write(JSONObject().put("type", "memory").put("sampled_peak_pss_kb", peakPssKb))
        }
    }

    companion object { private const val TAG = "MixedSearchPoC" }
}
