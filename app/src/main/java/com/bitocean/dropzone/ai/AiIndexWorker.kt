// 有界批次建立本地索引；租约恢复/独立阶段重试，生成期间不持有数据库事务或照片锁。
package com.bitocean.dropzone.ai

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkerParameters
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.bitocean.dropzone.DropZoneApplication
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.*

class AiIndexWorker(context:Context,parameters:WorkerParameters):CoroutineWorker(context,parameters) {
    override suspend fun doWork():Result=withContext(Dispatchers.IO) {
        val feature=(applicationContext as DropZoneApplication).container.ai
        val sessionToken=inputData.getLong("session_token",-1L)
        fun activeSession(): Boolean = feature.enabled && sessionToken >= 0L && feature.sessionToken()==sessionToken
        fun enqueueNextBatch() {
            if (!activeSession()) return
            val request = OneTimeWorkRequestBuilder<AiIndexWorker>()
                .setInputData(workDataOf("force" to false, "session_token" to sessionToken))
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL,10,TimeUnit.SECONDS)
                .addTag("local-ai")
                .build()
            WorkManager.getInstance(applicationContext).enqueueUniqueWork(
                "local-ai-index", ExistingWorkPolicy.APPEND_OR_REPLACE, request
            )
        }
        if(!activeSession())return@withContext Result.success()
        if(feature.foregroundBusy)return@withContext Result.retry()
        try {
            val snapshot=feature.memories.snapshot()
            feature.index.prepare(snapshot.items,feature.descriptions,inputData.getBoolean("force",false) && runAttemptCount==0)
            var processed = 0
            var descriptions = 0
            var pauseDescriptions = false
            while (processed < IndexBatchPolicy.batchSize) {
                ensureActive()
                if(!activeSession())return@withContext Result.success()
                if(feature.foregroundBusy)return@withContext Result.retry()
                val preferred = IndexBatchPolicy.stage(processed)
                val hints = if (IndexBatchPolicy.useHints(processed)) feature.indexHints.active() else emptyList()
                // 即使只剩慢速描述任务，也避免单次 Worker 连续发起 24 次视觉推理。
                val canDescribe = feature.descriptions && !pauseDescriptions && descriptions < IndexBatchPolicy.descriptionLimit
                val job = feature.index.claim(preferred, hints, canDescribe) ?: break
                if (job.stage == "describe") descriptions++
                processed++
                try {
                  coroutineScope {
                    val heartbeat=launch {
                        while(isActive){
                            delay(30_000)
                            check(activeSession()){"SessionChanged"}
                            check(feature.index.renew(job)){"LeaseLost"}
                        }
                    }
                    try {
                    val item=feature.store.get(job.memoryId) ?: error("SourceMissing")
                    check(!item.hidden && feature.memories.readable(item)) { "SourceUnavailable" }
                    var expectedImage:String?=null
                    // 排队与冷加载可能很久；真正进入模型前再次核验，而非只在领取任务时检查。
                    fun validateSource() {
                        check(activeSession() && feature.store.get(item.id)==item && feature.memories.readable(item)
                            && feature.index.owns(job) && (job.stage!="describe" || feature.descriptions)){"SourceChanged"}
                        expectedImage?.let { fingerprint ->
                            check(feature.images.fingerprint(feature.images.read(item))==fingerprint){"ImageChanged"}
                        }
                    }
                    when(job.stage) {
                        "image" -> {
                            val bytes=feature.images.read(item)
                            val fingerprint=feature.images.fingerprint(bytes)
                            expectedImage=fingerprint
                            validateSource()
                            if(feature.index.reuseImage(job,item,fingerprint))return@coroutineScope
                            val vector=feature.runtime.embed(image=bytes,validateSource=::validateSource)
                            ensureActive()
                            check(feature.images.fingerprint(feature.images.read(item))==fingerprint) { "ImageChanged" }
                            if(activeSession() && feature.memories.readable(item))feature.index.publish(job,item,listOf(fingerprint to vector),fingerprint)
                        }
                        "text" -> {
                            if(item.kind=="photo") {
                                expectedImage=feature.index.imageFingerprint(item.id)
                                check(!expectedImage.isNullOrBlank()){ "ImageIndexPending" }
                            }
                            val description=feature.index.description(item.id)
                            val chunks=SearchDocumentBuilder.chunks(SearchDocumentBuilder.text(item,description))
                            val vectors=chunks.map { text -> ContentFingerprint.strings(listOf(text)) to feature.runtime.embed(text=text,validateSource=::validateSource) }
                            ensureActive()
                            if(activeSession() && feature.memories.readable(item))feature.index.publish(job,item,vectors)
                        }
                        "describe" -> {
                            if(!feature.descriptions)error("DescriptionDisabled")
                            val bytes=feature.images.read(item)
                            expectedImage=feature.images.fingerprint(bytes)
                            if(feature.index.reuseDescription(job,item,checkNotNull(expectedImage)))return@coroutineScope
                            val observation=feature.vision.describe(bytes,::validateSource)
                            ensureActive()
                            check(feature.images.fingerprint(feature.images.read(item))==feature.images.fingerprint(bytes)) { "ImageChanged" }
                            if(activeSession() && feature.descriptions && feature.memories.readable(item))
                                feature.index.publishDescription(job,item,VisualDescription.encode(observation))
                        }
                    }
                    } finally { heartbeat.cancelAndJoin() }
                  }
                } catch(cancelled:CancellationException) {
                    withContext(NonCancellable){feature.index.fail(job,"Cancelled")}
                    throw cancelled
                }
                catch(failure:Exception) {
                    val diagnostic=AiDiagnostics.failure("index.${job.stage}",failure)
                    if (diagnostic.code == DeviceAiPolicy.TEMPORARY) {
                        feature.index.deferForMemory(job)
                        feature.changed()
                        // 生成模型暂时放不下时，仍可尝试较小的向量模型。
                        if (job.stage != "describe") return@withContext Result.retry()
                        pauseDescriptions = true
                        continue
                    }
                    feature.index.fail(job,"${diagnostic.stage}:${diagnostic.type}:${diagnostic.code}")
                }
                feature.changed()
                yield()
            }
            if(feature.index.pending(feature.descriptions)) {
                if (pauseDescriptions && processed < IndexBatchPolicy.batchSize) return@withContext Result.retry()
                // 积压较大时直接接续下一批，避免仅依赖重试退避导致长期“待处理”。
                if (processed > 0) { enqueueNextBatch(); Result.success() }
                else Result.retry()
            } else Result.success()
        } catch(cancelled:CancellationException) { throw cancelled }
        catch(_:Exception) { Result.retry() }
    }
}
