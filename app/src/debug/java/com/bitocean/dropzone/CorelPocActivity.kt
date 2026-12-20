package com.bitocean.dropzone

import android.app.Activity
import android.graphics.BitmapFactory
import android.os.Bundle
import android.os.SystemClock
import android.util.Log
import android.widget.TextView
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.label.ImageLabeling
import com.google.mlkit.vision.label.defaults.ImageLabelerOptions
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.TimeUnit
import java.util.zip.ZipFile
import kotlin.math.roundToInt

// 仅调试版使用固定的私有测试包，调用实际识别器和检索规则。
class CorelPocActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val status = TextView(this).apply { text = "Corel PoC running" }
        setContentView(status)
        Thread {
            try {
                runBenchmark()
                runOnUiThread { status.text = "Corel PoC complete" }
                Log.i("CorelPoC", "Complete")
            } catch (error: Exception) {
                Log.e("CorelPoC", "Failed", error)
                runOnUiThread { status.text = "Corel PoC failed: ${error.message}" }
            }
        }.start()
    }

    private fun runBenchmark() {
        val input = File(filesDir, "corel-input.zip")
        require(input.isFile) { "Missing corel-input.zip" }
        val output = File(filesDir, "corel-results.jsonl")
        val recognizer = TextRecognition.getClient(ChineseTextRecognizerOptions.Builder().build())
        val labeler = ImageLabeling.getClient(ImageLabelerOptions.Builder().setConfidenceThreshold(0.6f).build())
        val items = mutableListOf<Memory>()
        val classes = mutableMapOf<Long, String>()
        val labelRows = mutableListOf<JSONObject>()
        val compareClip = intent.getBooleanExtra("clipComparison", false)
        val clip = if (compareClip) ClipModels(this).also { require(it.ready) { "Chinese-CLIP models not ready" } } else null
        val clipSession = clip?.imageSession()
        val vectors = mutableMapOf<Long, ByteArray>()
        var clipIndexNanos = 0L
        val started = SystemClock.elapsedRealtime()
        try {
            ZipFile(input).use { zip ->
                val entries = zip.entries().asSequence().filter { !it.isDirectory }.sortedBy { it.name }.toList()
                require(entries.size == 1000) { "Expected 1000 images, got ${entries.size}" }
                entries.forEachIndexed { index, entry ->
                    val parts = entry.name.split("/")
                    require(parts.size == 2) { "Invalid image entry ${entry.name}" }
                    val id = parts[1].substringBeforeLast('.').toLong()
                    val bitmap = zip.getInputStream(entry).use { BitmapFactory.decodeStream(it) }
                        ?: error("Cannot decode ${entry.name}")
                    val image = InputImage.fromBitmap(bitmap, 0)
                    val text: String
                    val labels: String
                    try {
                        text = Tasks.await(recognizer.process(image), 60, TimeUnit.SECONDS).text
                        val predictions = Tasks.await(labeler.process(image), 60, TimeUnit.SECONDS)
                            .sortedByDescending { it.confidence }.take(8)
                        labels = predictions.joinToString(" · ") { "${it.text} ${(it.confidence * 100).roundToInt()}%" }
                        if (intent.getBooleanExtra("labelsOnly", false)) {
                            val values = JSONArray()
                            predictions.forEach { prediction ->
                                values.put(JSONObject().put("text", prediction.text).put("confidence", prediction.confidence.toDouble()))
                            }
                            labelRows.add(JSONObject().put("id", id).put("class", parts[0]).put("labels", values))
                        }
                        if (clip != null && clipSession != null) {
                            val begin = SystemClock.elapsedRealtimeNanos()
                            vectors[id] = ClipModels.serialize(clip.imageEmbedding(clipSession, bitmap))
                            clipIndexNanos += SystemClock.elapsedRealtimeNanos() - begin
                        }
                    } finally {
                        bitmap.recycle()
                    }
                    items.add(Memory(id, "photo", "image", "", "", "2026-01-01", "", text,
                        "ready", false, false, LabelTranslator.localizeLine(labels), labels))
                    classes[id] = parts[0]
                    if ((index + 1) % 50 == 0) Log.i("CorelPoC", "Indexed ${index + 1}/1000")
                }
            }
            val indexMs = SystemClock.elapsedRealtime() - started
            if (clip != null) {
                require(vectors.size == 1000) { "Incomplete visual index" }
                val independent = intent.getBooleanExtra("independentQueries", false)
                val queryFile = File(filesDir, if (independent) "corel-independent-queries.json" else "corel-manual-queries.json")
                require(queryFile.isFile) { "Missing ${queryFile.name}" }
                val groups = JSONArray(queryFile.readText())
                val tokenizer = AndroidSearchTokenizer()
                clip.textSession().use { textSession ->
                    File(filesDir, if (independent) "corel-independent-results.jsonl" else "corel-clip-results.jsonl").bufferedWriter().use { writer ->
                        fun write(row: JSONObject) { writer.write(row.toString()); writer.newLine(); writer.flush() }
                        write(JSONObject().put("type", "index").put("count", items.size).put("index_ms", indexMs)
                            .put("clip_index_ms", clipIndexNanos / 1_000_000.0))
                        for (i in 0 until groups.length()) {
                            val group = groups.getJSONObject(i)
                            val category = if (independent) "" else group.getString("class")
                            val relevant = classes.filterValues { it == category }.keys
                            if (!independent) require(relevant.size == 10)
                            val queries = group.getJSONArray("queries")
                            for (j in 0 until queries.length()) {
                                val query = queries.getString(j)
                                val parsed = Search.parse(query)
                                repeat(11) { iteration ->
                                    val start = SystemClock.elapsedRealtimeNanos()
                                    val textHits = Search.find(items, emptyMap(), parsed, null, "", tokenizer)
                                    val textMs = (SystemClock.elapsedRealtimeNanos() - start) / 1_000_000.0
                                    val visualStart = SystemClock.elapsedRealtimeNanos()
                                    val queryVector = clip.textEmbedding(textSession, parsed.terms.joinToString(" "))
                                    val visual = items.map { it.id to ClipModels.similarity(vectors.getValue(it.id), queryVector) }
                                        .filter { it.second >= .35f }
                                        .sortedWith(compareByDescending<Pair<Long, Float>> { it.second }.thenByDescending { it.first })
                                        .take(10).map { it.first }
                                    val textIds = textHits.map { it.item.id }
                                    val merged = (textIds + visual.filter { it !in textIds }).take(5)
                                    val visualMs = (SystemClock.elapsedRealtimeNanos() - visualStart) / 1_000_000.0
                                    if (iteration > 0) {
                                        val baseline = textIds.take(5)
                                        val row = JSONObject().put("type", "query").put("query", query)
                                            .put("repeat", iteration).put("text_ms", textMs).put("clip_ms", textMs + visualMs)
                                            .put("baseline", JSONArray(baseline)).put("combined", JSONArray(merged))
                                        if (independent) row.put("category", group.getString("type"))
                                        else row.put("class", category).put("baseline_hits", baseline.count { it in relevant })
                                            .put("combined_hits", merged.count { it in relevant })
                                            .put("new_relevant", merged.count { it !in baseline && it in relevant })
                                            .put("new_wrong", merged.count { it !in baseline && it !in relevant })
                                        write(row)
                                    }
                                }
                            }
                        }
                    }
                }
                Log.i("CorelPoC", if (independent) "Independent queries complete" else "CLIP comparison complete")
                return
            }
            if (intent.getBooleanExtra("labelsOnly", false)) {
                require(labelRows.size == 1000) { "Incomplete label export" }
                File(filesDir, "corel-labels.jsonl").bufferedWriter().use { writer ->
                    labelRows.forEach { row -> writer.write(row.toString()); writer.newLine() }
                }
                Log.i("CorelPoC", "Labels exported: ${labelRows.size}, index_ms=$indexMs")
                return
            }
            if (intent.getBooleanExtra("manualQueries", false)) {
                val queryFile = File(filesDir, "corel-manual-queries.json")
                require(queryFile.isFile) { "Missing corel-manual-queries.json" }
                val groups = JSONArray(queryFile.readText())
                val tokenizer = AndroidSearchTokenizer()
                File(filesDir, "corel-manual-results.jsonl").bufferedWriter().use { writer ->
                    fun write(row: JSONObject) { writer.write(row.toString()); writer.newLine(); writer.flush() }
                    write(JSONObject().put("type", "index").put("count", items.size).put("index_ms", indexMs)
                        .put("mode", "ocr_labels"))
                    for (i in 0 until groups.length()) {
                        val group = groups.getJSONObject(i)
                        val category = group.getString("class")
                        val queries = group.getJSONArray("queries")
                        val relevant = classes.filterValues { it == category }.keys
                        require(relevant.size == 10) { "Invalid class $category" }
                        for (j in 0 until queries.length()) {
                            val query = queries.getString(j)
                            val parsed = Search.parse(query)
                            repeat(11) { iteration ->
                                val begin = SystemClock.elapsedRealtimeNanos()
                                val hits = Search.find(items, emptyMap(), parsed, null, "", tokenizer).take(5)
                                val elapsed = (SystemClock.elapsedRealtimeNanos() - begin) / 1_000_000.0
                                if (iteration > 0) {
                                    val ids = hits.map { it.item.id }
                                    write(JSONObject().put("type", "query").put("class", category)
                                        .put("query", query).put("repeat", iteration).put("query_ms", elapsed)
                                        .put("results", JSONArray(ids)).put("relevant_hits", ids.count { it in relevant })
                                        .put("relevant_total", relevant.size))
                                }
                            }
                        }
                    }
                }
                Log.i("CorelPoC", "Manual queries complete")
                return
            }
            output.bufferedWriter().use { writer ->
                fun write(row: JSONObject) { writer.write(row.toString()); writer.newLine(); writer.flush() }
                write(JSONObject().put("type", "index").put("count", items.size).put("index_ms", indexMs))
                for ((category, members) in items.groupBy { classes.getValue(it.id) }.toSortedMap()) {
                    val exemplar = members.first()
                    val query = exemplar.labelsEn.substringBefore(" · ").replace(Regex("\\s+\\d+%$"), "")
                    if (query.isBlank()) {
                        write(JSONObject().put("type", "skipped").put("class", category).put("reason", "no exemplar label"))
                        continue
                    }
                    // 查询词来自示例图的首标签，示例本身从候选库排除。
                    val candidates = items.filter { it.id != exemplar.id }
                    val parsed = Search.parse(query)
                    val tokenizer = AndroidSearchTokenizer()
                    repeat(11) { iteration ->
                        val begin = SystemClock.elapsedRealtimeNanos()
                        val hits = Search.find(candidates, emptyMap(), parsed, null, "", tokenizer).take(5)
                        val elapsed = (SystemClock.elapsedRealtimeNanos() - begin) / 1_000_000.0
                        if (iteration > 0) {
                            val ids = hits.map { it.item.id }
                            write(JSONObject().put("type", "query").put("class", category)
                                .put("query", query).put("exemplar", exemplar.id).put("repeat", iteration)
                                .put("query_ms", elapsed).put("results", JSONArray(ids))
                                .put("relevant_hits", ids.count { classes[it] == category })
                                .put("relevant_total", members.size - 1))
                        }
                    }
                }
            }
        } finally {
            clipSession?.close()
            recognizer.close()
            labeler.close()
        }
    }
}
