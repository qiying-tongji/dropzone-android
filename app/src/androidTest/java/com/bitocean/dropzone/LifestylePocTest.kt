// 只读主机提供的去标注评测包。数据库、检索范围与会话均隔离，默认 CI 不触发。
package com.bitocean.dropzone

import android.content.ContentValues
import android.graphics.BitmapFactory
import android.os.SystemClock
import androidx.test.platform.app.InstrumentationRegistry
import com.bitocean.dropzone.ai.*
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.label.ImageLabeling
import com.google.mlkit.vision.label.defaults.ImageLabelerOptions
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions
import java.io.File
import java.util.concurrent.TimeUnit
import java.util.zip.ZipFile
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assume
import org.junit.Test

class LifestylePocTest {
    @Test fun evaluate() {
        val run = InstrumentationRegistry.getArguments().getString("lifestyle")
        Assume.assumeTrue(run?.matches(Regex("[a-f0-9]{12}")) == true)
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as DropZoneApplication
        val dir = File(app.filesDir,"lifestyle-$run")
        val isolated = TestDataContext(app)
        val store = Store(isolated)
        try {
            ZipFile(File(dir,"input.zip")).use { zip ->
                runBlocking { evaluate(app,store,zip,dir) }
            }
        } finally { store.close(); isolated.clean() }
    }

    private suspend fun evaluate(app:DropZoneApplication,store:Store,zip:ZipFile,dir:File) {
        fun bytes(name:String) = zip.getInputStream(zip.getEntry(name)).use { it.readBytes() }
        val config = JSONObject(bytes("run.json").decodeToString())
        val queries = config.getJSONArray("queries")
        val mode = config.getString("mode")
        val ai = app.container.ai
        if (mode != "field") check(ai.enabled && ai.runtime.present(ModelKind.Embedding))
        check(mode in setOf("field","hybrid","image","text","no_rerank","vlm","agent"))
        val describe = mode == "agent" || mode == "vlm"
        if (describe) check(ai.chatReady)
        val ids = linkedMapOf<Long,String>()
        val items = mutableListOf<Memory>()
        val output = File(dir,"output.jsonl")
        check(output.createNewFile())
        val ocr = TextRecognition.getClient(ChineseTextRecognizerOptions.Builder().build())
        val labels = ImageLabeling.getClient(ImageLabelerOptions.Builder().setConfidenceThreshold(.6f).build())
        val start = SystemClock.elapsedRealtime()
        try {
            for (name in zip.entries().asSequence().map { it.name }.filter { it.endsWith(".jpg") }) {
                val data = bytes(name)
                val bitmap = checkNotNull(BitmapFactory.decodeByteArray(data,0,data.size))
                try {
                    val image = InputImage.fromBitmap(bitmap,0)
                    val text = Tasks.await(ocr.process(image),60,TimeUnit.SECONDS).text
                    val tags = Tasks.await(labels.process(image),60,TimeUnit.SECONDS)
                        .sortedByDescending { it.confidence }.take(8).joinToString(" · ") { it.text }
                    val id = store.save("photo","image",uri="content://fixture/$name",date="2026-01-01")
                    store.update(id,ContentValues().apply {
                        put("ocr",text); put("labels_en",tags); put("labels",LabelTranslator.localizeLine(tags))
                    })
                    ids[id] = name.removeSuffix(".jpg")
                    items += checkNotNull(store.get(id))
                } finally { bitmap.recycle() }
            }
        } finally { ocr.close(); labels.close() }
        check(items.size == config.getInt("count"))
        val ocrMs = SystemClock.elapsedRealtime()-start
        val repo = object: MemoryRepository {
            override fun snapshot() = MemorySnapshot(items,emptyMap())
            override fun readable(item:Memory) = item.id in ids
        }
        val visual = object:VisualSearchGateway {
            override fun state() = VisualSearchState()
            override fun merge(hits:List<Search.Match>,snapshot:MemorySnapshot,query:Search.Query,request:SearchRequest)=hits
            override fun setEnabled(enabled:Boolean) {}
        }
        val index = SqliteAiIndexRepository(store)
        val hashes = mutableMapOf<Long,String>()
        // 记录各阶段首个样本耗时，含首次调用开销，不能视作单独加载时间。
        val firstJobMs = JSONObject()
        val totalJobMs = JSONObject()
        if (mode != "field") {
            index.prepare(items,describe)
            while (true) {
                val job = index.claim("image",describe=describe) ?: break
                val jobStart = SystemClock.elapsedRealtime()
                val item = checkNotNull(store.get(job.memoryId))
                val data = bytes(ids.getValue(item.id)+".jpg")
                val hash = hashes.getOrPut(item.id) { ai.images.fingerprint(data) }
                check(when(job.stage) {
                    "image" -> index.publish(job,item,listOf(hash to ai.embedding.image(data)),hash)
                    "describe" -> index.publishDescription(job,item,VisualDescription.encode(ai.vision.describe(data)))
                    "text" -> index.publish(job,item,SearchDocumentBuilder.chunks(
                        SearchDocumentBuilder.text(item,index.description(item.id))).map {
                        ContentFingerprint.strings(listOf(it)) to ai.embedding.text(it)
                    })
                    else -> error("unknown stage")
                })
                val elapsed = SystemClock.elapsedRealtime()-jobStart
                if (!firstJobMs.has(job.stage)) firstJobMs.put(job.stage,elapsed)
                totalJobMs.put(job.stage,totalJobMs.optLong(job.stage,0L)+elapsed)
            }
            val cover = index.coverage()
            check(cover.images==items.size && cover.text==items.size && (!describe || cover.descriptions==items.size))
        }
        val coverage = index.coverage()
        output.appendText(JSONObject().put("indexed",items.size).put("ms",SystemClock.elapsedRealtime()-start)
            .put("first_job_ms",firstJobMs).put("total_job_ms",totalJobMs)
            .put("embedding_profile",if(mode=="field") "" else ModelCatalog.embeddingProfile)
            .put("vision_profile",if(describe) ModelCatalog.analysisProfile else "")
            .put("ocr_and_store_ms",ocrMs).put("images",coverage.images).put("text",coverage.text)
            .put("descriptions",coverage.descriptions).toString()+"\n")
        val basic = SearchService(repo,visual,AndroidSearchTokenizer())
        val hybrid = SearchService(repo,visual,AndroidSearchTokenizer(),AiSearchGateway(
            {true},{"fixture"},index,ai.embedding::query,repo::readable,{hashes.getValue(it.id)},{},
            onlyModality=mode.takeIf { it=="image" || it=="text" },enableRerank=mode!="no_rerank"))
        val sessions = InMemoryAgentSessions()
        fun desc(item:Memory) = VisualDescription.evidence(index.storedDescription(item.id))
        val agent = MemoryAgent(LiteRtAgentModel(ai.runtime),SearchAgentMemorySource(hybrid,repo,
            { item,_,validate -> validate(); desc(item) },{ desc(it) }),sessions,bootstrapSearch=true)
        val scope = AgentScope(ids.keys.map { it.toString() }.toSet(),"fixture")
        for (i in 0 until queries.length()) {
            val q = queries.getJSONObject(i)
            val qid = q.getString("id")
            val question = q.getString("text")
            val begin = SystemClock.elapsedRealtime()
            val row = JSONObject().put("id",qid).put("mode",mode)
            try {
                if(mode=="agent") {
                    val parent = q.optString("parent","")
                    val key = parent.ifBlank { qid }
                    if(parent.isBlank()) sessions.create(key,question,scope)
                    else {
                        val old = sessions.get(key)
                        val refs = old.checkpoint.answer?.sources ?: old.checkpoint.evidence.take(3).map { it.ref }
                        sessions.follow(old,question,ConversationTurnPolicy.scopeFor(question,scope,refs,refs),
                            old.checkpoint.answer?.text ?: old.checkpoint.question.orEmpty())
                    }
                    val cp = agent.run(key)
                    row.put("status",cp.status.name).put("answer",cp.answer?.text ?: cp.question.orEmpty())
                        .put("ids",JSONArray(cp.answer?.sources.orEmpty().map { ids.getValue(it.id.toLong()) }))
                } else {
                    val result = (if(mode=="field") basic else hybrid).search(SearchRequest(question,kind="photo"))
                    check(result.warning==null && (mode=="field" || result.ai?.scores?.isNotEmpty()==true || result.ai?.coverage!=null))
                    row.put("ids",JSONArray(result.hits.map { ids.getValue(it.item.id) }))
                    result.ai?.let { row.put("timings",JSONObject(it.timings)) }
                }
            } catch(e:Exception) { row.put("error",e.javaClass.simpleName) }
            output.appendText(row.put("ms",SystemClock.elapsedRealtime()-begin).toString()+"\n")
        }
    }
}
