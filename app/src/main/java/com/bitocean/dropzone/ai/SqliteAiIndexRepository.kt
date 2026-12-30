// 持久 AI 任务与派生结果；租约、来源代次和当前可见性在同一事务中复核后才发布。
package com.bitocean.dropzone.ai

import android.content.ContentValues
import android.database.sqlite.SQLiteDatabase
import com.bitocean.dropzone.Memory
import com.bitocean.dropzone.Store
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.UUID

internal data class AiJob(val id: Long, val memoryId: Long, val stage: String, val revision: String,
    val generation: Long, val profile: String, val lease: String)
internal data class IndexedVector(val id: Long, val modality: String, val revision: String,
    val imageFingerprint: String, val vector: FloatArray)
internal data class AiCoverage(val sources: Int, val images: Int, val text: Int, val descriptions: Int, val failed: Int)
internal data class AiQueueHealth(
    val pending: Int, val running: Int, val failed: Int, val lastErrors: List<String>
)
internal data class AiSourceTrace(val kind: String, val ref: String, val meta: String)

internal class SqliteAiIndexRepository(private val store: Store, private val clock: () -> Long = System::currentTimeMillis) {
    @Volatile private var cachedVectors: List<IndexedVector>? = null
    @Volatile private var cachedSignature: String = ""
    fun invalidateCaches() { cachedVectors=null;cachedSignature="" }
    private val db get() = store.writableDatabase
    private fun eligible(item: Memory?) = item != null && !item.hidden && item.state != "unavailable"
    private inline fun <T> transaction(block: (SQLiteDatabase) -> T): T {
        invalidateCaches()
        val database = db
        database.beginTransaction()
        try { return block(database).also { database.setTransactionSuccessful() } }
        finally { database.endTransaction() }
    }

    /** 接收授权过滤后的快照；查库复核防止排队过程中已编辑/回收的对象重新加入任务。 */
    fun prepare(items: List<Memory>, describe: Boolean, force: Boolean = false) = transaction { database ->
        // memory 更新触发器会清空 revision 并删除旧任务。只跳过当前代次、版本和模型的完整排队记录。
        // 失败/运行中的阶段也算已登记，普通扫描不重置重试次数或抢占租约。
        val registered = if (force) emptyMap() else database.rawQuery("""
            SELECT s.memory_id,s.text_revision FROM ai_source s JOIN memory m ON m.id=s.memory_id
            JOIN ai_job j ON j.memory_id=s.memory_id AND j.generation=s.generation
                AND j.source_revision=s.text_revision
            WHERE s.text_revision!='' AND s.source_kind!='' AND (
                (j.profile_id=? AND (j.stage='text' OR (m.kind='photo' AND j.stage='image')))
                OR (?='1' AND m.kind='photo' AND j.stage='describe' AND j.profile_id=?))
            GROUP BY s.memory_id
            HAVING COUNT(DISTINCT j.stage)=CASE WHEN m.kind='photo' THEN CAST(? AS INTEGER) ELSE 1 END
        """, arrayOf(ModelCatalog.embeddingProfile, if(describe)"1" else "0",
            ModelCatalog.analysisProfile, if(describe)"3" else "2")).use { c ->
            buildMap { while (c.moveToNext()) put(c.getLong(0), c.getString(1)) }
        }
        val profiles = hashSetOf<String>()
        for (item in items) {
            if (!eligible(item)) continue
            val revision = SearchDocumentBuilder.revision(item)
            if (registered[item.id] == revision || store.get(item.id) != item) continue
            val source = SearchDocumentBuilder.source(item)
            database.execSQL("INSERT OR IGNORE INTO ai_source(memory_id,text_revision,source_kind,source_ref,source_meta) VALUES(?,?,?,?,?)",
                arrayOf<Any?>(item.id, revision, source.kind, source.ref, source.display))
            database.execSQL("UPDATE ai_source SET text_revision=?,source_kind=?,source_ref=?,source_meta=? WHERE memory_id=?",
                arrayOf<Any?>(revision, source.kind, source.ref, source.display, item.id))
            val generation = database.rawQuery("SELECT generation FROM ai_source WHERE memory_id=?", arrayOf("${item.id}"))
                .use { it.moveToFirst(); it.getLong(0) }
            val stages = mutableListOf("text")
            if (item.kind == "photo") { stages.add(0, "image"); if (describe) stages += "describe" }
            for (stage in stages) {
                val profile = if (stage == "describe") ModelCatalog.analysisProfile else ModelCatalog.embeddingProfile
                if (profiles.add(profile)) database.execSQL("INSERT OR IGNORE INTO ai_profile VALUES(?,?,?,?)", arrayOf<Any?>(profile,
                    if (stage == "describe") "google/gemma-4-E2B-it" else "google/embeddinggemma-2",
                    if (stage == "describe") null else 768, clock()))
                database.execSQL("INSERT OR IGNORE INTO ai_job(memory_id,stage,source_revision,generation,profile_id) VALUES(?,?,?,?,?)",
                    arrayOf<Any?>(item.id, stage, revision, generation, profile))
                if (force) database.execSQL("UPDATE ai_job SET status='pending',attempt=0,next_run_at=0 WHERE memory_id=? AND stage=? AND (status='failed' OR (stage='image' AND status='done'))", arrayOf<Any?>(item.id,stage))
            }
        }
        // 失去授权的原始记录可能仍存在；清除其可重建 AI 资料，并使在途任务失去发布资格。
        val allowed = items.filter(::eligible).mapTo(hashSetOf()) { it.id }
        val invalid = database.rawQuery("SELECT memory_id FROM ai_source", null).use { cursor ->
            buildList { while (cursor.moveToNext()) if (cursor.getLong(0) !in allowed) add(cursor.getLong(0)) }
        }
        invalid.forEach { id ->
            for (table in listOf("ai_embedding","ai_analysis","ai_job")) database.delete(table,"memory_id=?",arrayOf("$id"))
            database.execSQL("UPDATE ai_source SET generation=generation+1,text_revision='',image_fingerprint='' WHERE memory_id=?", arrayOf(id))
        }
    }

    /** 仅重新核验查询发现异常的旧图像，不覆盖刚完成的新版本或在途任务。 */
    fun requestImageCheck(item: Memory, expectedFingerprint: String) {
        db.execSQL("""UPDATE ai_job SET status='pending',attempt=0,next_run_at=0
            WHERE memory_id=? AND stage='image' AND status='done' AND profile_id=? AND source_revision=?
            AND EXISTS(SELECT 1 FROM ai_source s WHERE s.memory_id=ai_job.memory_id
                AND s.generation=ai_job.generation AND s.text_revision=ai_job.source_revision
                AND s.image_fingerprint=?)""",
            arrayOf<Any?>(item.id, ModelCatalog.embeddingProfile, SearchDocumentBuilder.revision(item), expectedFingerprint))
    }

    fun claim(preferredStage: String = "image", hints: List<Long> = emptyList(),
              describe: Boolean = true): AiJob? = transaction { database ->
        val ids = hints.take(IndexBatchPolicy.maxHints)
        // 仅在满足租约、授权可见性及图像依赖的同阶段任务间提升查询相关资料。
        val priority = if (ids.isEmpty()) "" else
            "CASE j.memory_id " + ids.indices.joinToString(" ") { "WHEN ? THEN $it" } + " ELSE ${ids.size} END,"
        database.execSQL("UPDATE ai_job SET status='failed',last_error_code='LeaseExpired' WHERE status='running' AND attempt>=3 AND lease_until<?",arrayOf(clock()))
        database.rawQuery("""SELECT j.job_id,j.memory_id,j.stage,j.source_revision,j.generation,j.profile_id
            FROM ai_job j JOIN memory m ON m.id=j.memory_id
            WHERE m.deleted_at IS NULL AND m.hidden=0 AND m.state!='unavailable' AND j.attempt<3
            AND j.next_run_at<=? AND (j.status='pending' OR (j.status='running' AND j.lease_until<?))
            AND (m.kind!='photo' OR j.stage='image' OR EXISTS(SELECT 1 FROM ai_source s WHERE s.memory_id=j.memory_id AND s.image_fingerprint!=''))
            AND (?='1' OR j.stage!='describe')
            ORDER BY CASE WHEN j.stage=? THEN 0 WHEN j.stage='describe' THEN 2 ELSE 1 END,
            $priority j.memory_id DESC,
            CASE j.stage WHEN 'image' THEN 0 WHEN 'describe' THEN 1 ELSE 2 END,j.job_id LIMIT 1""",
            arrayOf("${clock()}","${clock()}",if (describe) "1" else "0",preferredStage, *ids.map { it.toString() }.toTypedArray())).use { cursor ->
            if (!cursor.moveToFirst()) null else {
                val job = AiJob(cursor.getLong(0),cursor.getLong(1),cursor.getString(2),cursor.getString(3),cursor.getLong(4),cursor.getString(5),UUID.randomUUID().toString())
                database.execSQL("UPDATE ai_job SET status='running',attempt=attempt+1,lease_until=?,lease_token=? WHERE job_id=?", arrayOf<Any?>(clock()+180_000,job.lease,job.id))
                job
            }
        }
    }

    private fun current(database: SQLiteDatabase, job: AiJob, original: Memory): Boolean {
        if (!eligible(original) || store.get(job.memoryId) != original || SearchDocumentBuilder.revision(original) != job.revision) return false
        return database.rawQuery("""SELECT 1 FROM ai_job j JOIN ai_source s ON s.memory_id=j.memory_id
            WHERE j.job_id=? AND j.lease_token=? AND j.status='running' AND j.lease_until>=?
            AND j.generation=s.generation AND s.text_revision=j.source_revision""",
            arrayOf("${job.id}",job.lease,"${clock()}")).use { it.moveToFirst() }
    }
    fun owns(job:AiJob):Boolean = db.rawQuery("""SELECT 1 FROM ai_job j JOIN memory m ON m.id=j.memory_id
        WHERE j.job_id=? AND j.lease_token=? AND j.status='running' AND j.lease_until>=?
        AND m.deleted_at IS NULL AND m.hidden=0 AND m.state!='unavailable'""",
        arrayOf("${job.id}",job.lease,"${clock()}")).use{it.moveToFirst()}
    /** 有界任务仍在排队/计算时续租；旧 token、回收站或已删除的任务永远不能续回。 */
    fun renew(job:AiJob):Boolean = db.update("ai_job",ContentValues().apply{put("lease_until",clock()+180_000)},
        "job_id=? AND lease_token=? AND status='running' AND lease_until>=?",
        arrayOf("${job.id}",job.lease,"${clock()}"))==1
    /** 重新读像素后复用相同模型/指纹的缓存；仅元数据编辑可重绑代次，回收站/撤权已清除缓存。 */
    fun reuseImage(job:AiJob,original:Memory,fingerprint:String):Boolean=transaction { database ->
        if(!current(database,job,original) || imageFingerprint(job.memoryId)!=fingerprint)return@transaction false
        val usable=database.rawQuery("SELECT vector,dimension FROM ai_embedding WHERE memory_id=? AND modality='image' AND profile_id=?",
            arrayOf("${job.memoryId}",job.profile)).use { cursor ->
            if(!cursor.moveToFirst() || cursor.getInt(1)!=768 || cursor.getBlob(0).size!=3072)false else {
                val buffer=ByteBuffer.wrap(cursor.getBlob(0)).order(ByteOrder.LITTLE_ENDIAN)
                runCatching{VectorMath.valid(FloatArray(768){buffer.float})}.isSuccess
            }
        }
        if(!usable)return@transaction false
        database.execSQL("UPDATE ai_embedding SET generation=?,source_revision=? WHERE memory_id=? AND modality='image' AND profile_id=?",
            arrayOf<Any?>(job.generation,job.revision,job.memoryId,job.profile))
        database.execSQL("UPDATE ai_analysis SET generation=? WHERE memory_id=? AND profile_id=?",
            arrayOf<Any?>(job.generation,job.memoryId,ModelCatalog.analysisProfile))
        done(database,job);true
    }

    fun publish(job: AiJob, original: Memory, inputs: List<Pair<String, FloatArray>>, fingerprint: String = ""): Boolean = transaction { database ->
        if (!current(database,job,original)) return@transaction false
        if(job.stage=="image") {
            val oldHash=database.rawQuery("SELECT image_fingerprint FROM ai_source WHERE memory_id=?",arrayOf("${job.memoryId}"))
                .use{if(it.moveToFirst())it.getString(0) else ""}
            if(oldHash.isNotBlank() && oldHash!=fingerprint) {
                database.delete("ai_analysis","memory_id=?",arrayOf("${job.memoryId}"))
                database.delete("ai_embedding","memory_id=? AND modality='text'",arrayOf("${job.memoryId}"))
                database.execSQL("UPDATE ai_job SET status='pending',attempt=0,next_run_at=0,lease_token='' WHERE memory_id=? AND stage IN ('text','describe')",arrayOf(job.memoryId))
            }
        }
        database.delete("ai_embedding","memory_id=? AND modality=? AND profile_id=?",arrayOf("${job.memoryId}",job.stage,job.profile))
        inputs.forEachIndexed { index, (inputHash, vector) ->
            val normalized = VectorMath.valid(vector)
            val buffer = ByteBuffer.allocate(normalized.size*4).order(ByteOrder.LITTLE_ENDIAN)
            normalized.forEach(buffer::putFloat)
            database.insertOrThrow("ai_embedding",null,ContentValues().apply {
                put("memory_id",job.memoryId); put("chunk_key",if(job.stage=="image")"full" else "$index")
                put("modality",job.stage); put("profile_id",job.profile); put("generation",job.generation)
                put("source_revision",job.revision); put("input_hash",inputHash); put("vector",buffer.array())
                put("dimension",768); put("created_at",clock())
            })
        }
        if (job.stage == "image") database.execSQL("UPDATE ai_source SET image_fingerprint=? WHERE memory_id=?",arrayOf<Any?>(fingerprint,job.memoryId))
        done(database,job)
        true
    }

    fun publishDescription(job: AiJob, original: Memory, description: String): Boolean = transaction { database ->
        if (!current(database,job,original)) return@transaction false
        database.insertWithOnConflict("ai_analysis",null,ContentValues().apply {
            put("memory_id",job.memoryId);put("generation",job.generation);put("profile_id",job.profile)
            put("description",description);put("created_at",clock())
        },SQLiteDatabase.CONFLICT_REPLACE)
        done(database,job)
        database.execSQL("UPDATE ai_job SET status='pending',attempt=0,next_run_at=0 WHERE memory_id=? AND stage='text'",arrayOf(job.memoryId))
        true
    }
    private fun done(database: SQLiteDatabase, job: AiJob) = database.execSQL(
        "UPDATE ai_job SET status='done',lease_until=0,last_error_code='' WHERE job_id=? AND lease_token=?",arrayOf<Any?>(job.id,job.lease))
    // 内存不足不属于资料错误。只退回本次领取的次数，不能改写已被其他任务接手的租约。
    fun deferForMemory(job: AiJob) = db.execSQL("""UPDATE ai_job SET status='pending',
        attempt=MAX(0,attempt-1),next_run_at=?,lease_until=0,lease_token='',last_error_code='MEMORY_PRESSURE'
        WHERE job_id=? AND status='running' AND lease_token=? AND generation=?""",
        arrayOf<Any?>(clock()+30_000,job.id,job.lease,job.generation))
    fun fail(job: AiJob, code: String) = db.execSQL("UPDATE ai_job SET status=CASE WHEN attempt>=3 THEN 'failed' ELSE 'pending' END,next_run_at=?,lease_until=0,last_error_code=? WHERE job_id=? AND lease_token=?",
        arrayOf<Any?>(clock()+30_000,code.take(80),job.id,job.lease))
    fun description(id: Long): String = VisualDescription.search(storedDescription(id))
    fun storedDescription(id: Long): String = db.rawQuery("""SELECT a.description FROM ai_analysis a JOIN ai_source s ON s.memory_id=a.memory_id
        JOIN memory m ON m.id=a.memory_id WHERE a.memory_id=? AND a.profile_id=? AND a.generation=s.generation
        AND m.deleted_at IS NULL AND m.hidden=0 AND m.state!='unavailable'""",arrayOf("$id",ModelCatalog.analysisProfile))
        .use { if(it.moveToFirst())it.getString(0) else "" }
    fun imageFingerprint(id:Long):String=db.rawQuery("SELECT image_fingerprint FROM ai_source WHERE memory_id=?",arrayOf("$id"))
        .use{if(it.moveToFirst())it.getString(0) else ""}
    /** 描述批量读取，代次/可见性过滤始终在 SQL 内执行，避免每张照片一次查询。 */
    fun descriptions(): Map<Long,String> = db.rawQuery("""SELECT a.memory_id,a.description FROM ai_analysis a
        JOIN ai_source s ON s.memory_id=a.memory_id JOIN memory m ON m.id=a.memory_id
        WHERE a.profile_id=? AND a.generation=s.generation AND m.deleted_at IS NULL AND m.hidden=0 AND m.state!='unavailable'""",
        arrayOf(ModelCatalog.analysisProfile)).use { c -> buildMap {
            while(c.moveToNext()) put(c.getLong(0),VisualDescription.search(c.getString(1)))
        } }

    /** 复用进程内已解码向量；源内容、授权、指纹仍由检索和最终阅读分别核验。 */
    @Synchronized fun vectors(): List<IndexedVector> {
        val signature=db.rawQuery("SELECT COUNT(*),COALESCE(SUM(created_at),0),COALESCE(SUM(generation),0) FROM ai_embedding WHERE profile_id=?",
            arrayOf(ModelCatalog.embeddingProfile)).use { c -> c.moveToFirst();"${c.getLong(0)}:${c.getLong(1)}:${c.getLong(2)}" } +
            db.rawQuery("PRAGMA data_version",null).use { c -> c.moveToFirst();":${c.getLong(0)}" }
        cachedVectors?.takeIf { cachedSignature==signature }?.let { return it }
        val vectors=db.rawQuery("""SELECT e.memory_id,e.modality,e.source_revision,s.image_fingerprint,e.vector,e.dimension
        FROM ai_embedding e JOIN ai_source s ON s.memory_id=e.memory_id JOIN memory m ON m.id=e.memory_id
        WHERE e.profile_id=? AND e.generation=s.generation AND e.source_revision=s.text_revision
        AND m.deleted_at IS NULL AND m.hidden=0 AND m.state!='unavailable'""",arrayOf(ModelCatalog.embeddingProfile)).use { cursor ->
        buildList { while(cursor.moveToNext()) {
            val bytes=cursor.getBlob(4)
            if(cursor.getInt(5)!=768 || bytes.size!=768*4)continue
            val buffer=ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
            val vector=runCatching { VectorMath.valid(FloatArray(768){buffer.float}) }.getOrNull() ?: continue
            add(IndexedVector(cursor.getLong(0),cursor.getString(1),cursor.getString(2),cursor.getString(3),vector))
        } }
        }
        cachedSignature=signature;cachedVectors=vectors
        return vectors
    }

    /** 查询得到的通用描述也可增量落库；绑定生成前代次、当前像素和固定模型版本。 */
    fun generation(id:Long):Long?=db.rawQuery("SELECT generation FROM ai_source WHERE memory_id=?",arrayOf("$id"))
        .use { if(it.moveToFirst())it.getLong(0) else null }
    fun cacheDescription(item:Memory,expectedGeneration:Long,fingerprint:String,description:String):Boolean=transaction { database ->
        if(!eligible(item) || store.get(item.id)!=item || generation(item.id)!=expectedGeneration ||
            imageFingerprint(item.id)!=fingerprint || description.isBlank())return@transaction false
        database.insertWithOnConflict("ai_analysis",null,ContentValues().apply {
            put("memory_id",item.id);put("generation",expectedGeneration);put("profile_id",ModelCatalog.analysisProfile)
            put("description",description);put("created_at",clock())
        },SQLiteDatabase.CONFLICT_REPLACE)
        database.execSQL("UPDATE ai_job SET status='pending',attempt=0,next_run_at=0,lease_token='' WHERE memory_id=? AND stage='text'",arrayOf(item.id))
        true
    }
    fun reuseDescription(job:AiJob,item:Memory,fingerprint:String):Boolean=transaction { database ->
        if(!current(database,job,item) || imageFingerprint(item.id)!=fingerprint || description(item.id).isBlank())return@transaction false
        done(database,job);true
    }
    fun contentBytes(): Long = db.rawQuery("""
        SELECT COALESCE((SELECT SUM(length(vector)) FROM ai_embedding),0) +
               COALESCE((SELECT SUM(length(CAST(description AS BLOB))) FROM ai_analysis),0)
    """,null).use { it.moveToFirst(); it.getLong(0) }

    fun pending(describe: Boolean = true): Boolean = db.rawQuery(
        """SELECT 1 FROM ai_job WHERE (?='1' OR stage!='describe')
            AND ((status='pending' AND attempt<3) OR status='running') LIMIT 1""",
        arrayOf(if (describe) "1" else "0")).use { it.moveToFirst() }
    fun clear() = transaction { database -> AiIndexSchema.clear(database) }
    fun removeDescribeJobs() {
        db.delete("ai_job","stage='describe'",null)
    }
    fun coverage(): AiCoverage {
        fun count(sql: String, args: Array<String>? = null)=db.rawQuery(sql,args).use { it.moveToFirst();it.getInt(0) }
        return AiCoverage(count("SELECT COUNT(*) FROM ai_source WHERE text_revision!=''"),
            count("SELECT COUNT(DISTINCT memory_id) FROM ai_embedding WHERE modality='image' AND profile_id=?",arrayOf(ModelCatalog.embeddingProfile)),
            count("SELECT COUNT(DISTINCT memory_id) FROM ai_embedding WHERE modality='text' AND profile_id=?",arrayOf(ModelCatalog.embeddingProfile)),
            count("SELECT COUNT(*) FROM ai_analysis WHERE profile_id=?",arrayOf(ModelCatalog.analysisProfile)),
            count("SELECT COUNT(*) FROM ai_job WHERE status='failed'"))
    }

    fun queueHealth(): AiQueueHealth {
        fun count(status: String)=db.rawQuery("SELECT COUNT(*) FROM ai_job WHERE status=?", arrayOf(status))
            .use { it.moveToFirst();it.getInt(0) }
        val errors=db.rawQuery("""SELECT stage,last_error_code FROM ai_job
            WHERE status='failed' AND last_error_code!='' ORDER BY job_id DESC LIMIT 3""",null).use { cursor ->
            buildList {
                while(cursor.moveToNext()) add("${cursor.getString(0)}:${cursor.getString(1)}")
            }
        }
        return AiQueueHealth(count("pending"),count("running"),count("failed"),errors)
    }

    fun sourceTrace(id: Long): AiSourceTrace? = db.rawQuery(
        "SELECT source_kind,source_ref,source_meta FROM ai_source WHERE memory_id=?", arrayOf("$id")
    ).use {
        if (!it.moveToFirst()) null else AiSourceTrace(it.getString(0), it.getString(1), it.getString(2))
    }
}
