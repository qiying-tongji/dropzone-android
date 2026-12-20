// 仅独立测试安装使用的搜索页面计时入口。
package com.bitocean.dropzone

import android.app.Activity
import android.app.Application
import android.content.ContentValues
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import android.provider.MediaStore
import android.util.Log
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.zip.ZipFile
import kotlin.concurrent.thread

class SearchLatencyActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (packageName != "com.bitocean.dropzone.latency") {
            finish()
            return
        }
        when {
            intent.getBooleanExtra("seed", false) -> background { seed(); "Seed complete" }
            intent.getBooleanExtra("cleanup", false) -> background { cleanup(); "Cleanup complete" }
            intent.getBooleanExtra("run", false) -> runPages()
            else -> error("Missing latency operation")
        }
    }

    private fun background(operation: () -> String) {
        thread {
            try {
                Log.i(TAG, operation())
            } catch (error: Exception) {
                Log.e(TAG, "Failed", error)
            } finally {
                runOnUiThread { finish() }
            }
        }
    }

    private fun seed() {
        val clip = ClipModels(this)
        require(clip.ready) { "Missing Chinese-CLIP files" }
        val preferences = getSharedPreferences("settings", 0)
        Store(this).use { store ->
            require(store.all().isEmpty()) { "Latency database already contains records" }
            repeat(60) { i ->
                val word = listOf("会议", "旅行", "桥梁", "海边")[i % 4]
                store.save("text", "$word 笔记 $i", "$word 的测试正文", tags = word)
            }
            repeat(20) { i ->
                val word = listOf("会议", "旅行", "桥梁", "海边")[i % 4]
                store.save("link", "$word 链接 $i", "$word 备注", "https://example.com/test/$i")
            }
            val owned = getSharedPreferences("latency_media", 0)
            ZipFile(File(filesDir, "corel-input.zip")).use { zip ->
                val entries = zip.entries().asSequence().filter { !it.isDirectory }.sortedBy { it.name }.toList()
                require(entries.size == 1000)
                clip.imageSession().use { session ->
                    repeat(20) { i ->
                        val entry = entries[i * 50]
                        val values = ContentValues().apply {
                            put(MediaStore.Images.Media.DISPLAY_NAME, "dropzone_latency_$i.jpg")
                            put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
                            put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/DropZoneLatency")
                            put(MediaStore.Images.Media.IS_PENDING, 1)
                        }
                        val uri = requireNotNull(contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values))
                        owned.edit().putString("uri_$i", uri.toString()).commit()
                        zip.getInputStream(entry).use { input ->
                            requireNotNull(contentResolver.openOutputStream(uri)).use { output -> input.copyTo(output) }
                        }
                        val id = requireNotNull(store.savePhoto(uri.toString(), uri.toString(), "照片 $i",
                            "2026-12-20", true))
                        val word = listOf("会议", "旅行", "桥梁", "海边")[i % 4]
                        store.update(id, ContentValues().apply {
                            put("ocr", "$word 记录")
                            put("labels", word)
                            put("labels_en", "")
                        })
                        val vector = clip.imageEmbedding(session, this, uri)
                        store.writeVisualEmbedding(id, ClipModels.VERSION, ClipModels.serialize(vector))
                    }
                }
            }
            require(store.all().size == 100)
        }
        preferences.edit().putBoolean("album", true).putBoolean("visual_search", false).commit()
    }

    private fun cleanup() {
        val owned = getSharedPreferences("latency_media", 0)
        for ((_, value) in owned.all) {
            val uri = Uri.parse(value as String)
            contentResolver.delete(uri, null, null)
        }
        owned.edit().clear().commit()
    }

    private fun runPages() {
        val preferences = getSharedPreferences("settings", 0)
        preferences.edit().putBoolean("visual_search", false).commit()
        val callbacks = object : Application.ActivityLifecycleCallbacks {
            override fun onActivityResumed(activity: Activity) {
                if (activity !is MainActivity) return
                application.unregisterActivityLifecycleCallbacks(this)
                activity.search()
                PageRun(activity, preferences).start()
            }
            override fun onActivityCreated(activity: Activity, state: Bundle?) = Unit
            override fun onActivityStarted(activity: Activity) = Unit
            override fun onActivityPaused(activity: Activity) = Unit
            override fun onActivityStopped(activity: Activity) = Unit
            override fun onActivitySaveInstanceState(activity: Activity, state: Bundle) = Unit
            override fun onActivityDestroyed(activity: Activity) = Unit
        }
        application.registerActivityLifecycleCallbacks(callbacks)
        startActivity(Intent(this, MainActivity::class.java))
        finish()
    }

    private class PageRun(
        private val activity: MainActivity,
        private val preferences: android.content.SharedPreferences
    ) {
        private val root = activity.window.decorView
        private val queries = listOf("会议", "旅行", "桥梁", "海边", "照片")
        private val rows = JSONArray()
        private var step = 0
        private var pending = false
        private var start = 0L
        private val listener = android.view.ViewTreeObserver.OnDrawListener {
            if (pending) {
                val state = activity.searchModel.state.value
                val hits = state.result?.hits
                if (state.phase == SearchPhase.Ready && hits != null &&
                    state.request.text == queries[step % queries.size] &&
                    descendants(root).filterIsInstance<TextView>().any {
                        it.isShown && it.text.toString() == activity.getString(R.string.result_count, hits.size)
                    } && (hits.isEmpty() || descendants(root).filterIsInstance<RecyclerView>().any { it.isShown && it.childCount > 0 })) {
                    pending = false
                    root.post { completed(hits.size) }
                }
            }
        }

        fun start() {
            root.viewTreeObserver.addOnDrawListener(listener)
            root.postDelayed({ next() }, 500)
        }

        private fun next() {
            if (step == 40) {
                root.viewTreeObserver.removeOnDrawListener(listener)
                File(activity.filesDir, "search-latency.json").writeText(rows.toString())
                preferences.edit().putBoolean("visual_search", false).commit()
                Log.i(TAG, "Page latency complete")
                return
            }
            val visual = step >= 20
            preferences.edit().putBoolean("visual_search", visual).commit()
            val input = descendants(root).filterIsInstance<EditText>().first { it.isShown }
            input.setText(queries[step % queries.size])
            start = SystemClock.elapsedRealtimeNanos()
            pending = true
            input.onEditorAction(EditorInfo.IME_ACTION_SEARCH)
            val current = step
            root.postDelayed({
                if (pending && step == current) {
                    pending = false
                    root.viewTreeObserver.removeOnDrawListener(listener)
                    Log.e(TAG, "Failed: page timeout at step $step")
                }
            }, 30000)
        }

        private fun completed(count: Int) {
            val elapsed = (SystemClock.elapsedRealtimeNanos() - start) / 1_000_000.0
            rows.put(JSONObject().put("mode", if (step < 20) "text" else "visual")
                .put("query", queries[step % queries.size]).put("round", (step % 20) / queries.size + 1)
                .put("elapsed_ms", elapsed).put("count", count))
            step++
            root.postDelayed({ next() }, 250)
        }

        companion object {
            private fun descendants(view: View): Sequence<View> = sequence {
                yield(view)
                if (view is ViewGroup) for (i in 0 until view.childCount) yieldAll(descendants(view.getChildAt(i)))
            }
        }
    }

    companion object { private const val TAG = "SearchLatency" }
}
