// 连接应用容器、设置和后台索引；默认关闭，只有用户开启后才读取授权范围内的资料。
package com.bitocean.dropzone.ai

import android.content.Context
import androidx.work.*
import com.bitocean.dropzone.*
import java.io.File
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*

@OptIn(kotlinx.coroutines.FlowPreview::class)
internal class AiFeature(private val context: Context, val store: Store, val photos: PhotoLibrary) {
    private val foregroundUsers=java.util.concurrent.atomic.AtomicInteger()
    private val cacheReset=java.util.concurrent.CopyOnWriteArrayList<()->Unit>()
    fun onCacheReset(action:()->Unit) { cacheReset.add(action) }
    private fun resetCaches() { index.invalidateCaches();cacheReset.forEach { it() } }
    val foregroundBusy get()=foregroundUsers.get()>0
    // 前台问答期间后台整理让出后续批次，避免两个模型反复切换；不丢弃已有索引。
    suspend fun <T> foreground(action:suspend ()->T):T {
        foregroundUsers.incrementAndGet()
        try { return action() } finally { foregroundUsers.decrementAndGet() }
    }
    private val preferences=context.getSharedPreferences("local_ai",0)
    private val keyEnabled="enabled"
    private val keyDescriptions="descriptions"
    private val keySession="session_token"
    val runtime=ModelRuntimeManager(ModelArtifacts(File(context.filesDir,"local_models")),File(context.cacheDir,"local_models").apply{mkdirs()})
    val embedding=LiteRtEmbeddingGateway(runtime)
    val vision=LiteRtVisionGateway(runtime)
    val index=SqliteAiIndexRepository(store)
    val images=AiImagePreprocessor(context,photos)
    val memories=SqliteMemoryRepository(store,photos)
    private val scope=CoroutineScope(SupervisorJob()+Dispatchers.IO)
    private val revision=MutableStateFlow(0L)
    val changes=revision.asStateFlow()
    val enabled get()=preferences.getBoolean(keyEnabled,false)
    val descriptions get()=preferences.getBoolean(keyDescriptions,false)
    fun sessionToken(): Long = preferences.getLong(keySession,0L)
    init {
        AiDiagnosticStore.attach(context)
        // 迁移移除旧版开发者配置，App 不再保存供应商密钥。
        preferences.edit().remove("cloud_endpoint").remove("cloud_api_key").remove("cloud_enhanced").remove("model_base_url").apply()
        scope.launch { DataChanges.changes.debounce(400).collect { index.invalidateCaches();if(enabled)schedule() } }
        reconcileEnabledState()
        if(enabled)schedule()
    }
    fun changed() { revision.update{it+1} }

    fun schedule(force: Boolean=false) {
        if(!enabled)return
        val token=sessionToken()
        WorkManager.getInstance(context).enqueueUniqueWork("local-ai-index",ExistingWorkPolicy.KEEP,
            OneTimeWorkRequestBuilder<AiIndexWorker>().setInputData(workDataOf("force" to force,"session_token" to token))
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL,10,TimeUnit.SECONDS).addTag("local-ai").build())
        // 定期复核 URI 未变但像素内容已变化的照片；本地任务不要求网络。
        WorkManager.getInstance(context).enqueueUniquePeriodicWork("local-ai-recheck",ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<AiIndexWorker>(24,TimeUnit.HOURS).setInputData(workDataOf("force" to true,"session_token" to token)).addTag("local-ai").build())
    }
    fun setEnabled(value: Boolean) {
        require(!value || runtime.present(ModelKind.Embedding)) { "请先导入图文向量模型" }
        val editor=preferences.edit().putBoolean(keyEnabled,value)
        if(!value)editor.putLong(keySession,sessionToken()+1)
        editor.apply()
        if(value)schedule() else {
            resetCaches()
            WorkManager.getInstance(context).cancelAllWorkByTag("local-ai")
            runtime.cancelGeneration()
            scope.launch { runtime.unload() }
        }
        changed()
    }
    fun setDescriptions(value: Boolean) {
        require(!value || runtime.present(ModelKind.Generation)) { "请先导入视觉/生成模型" }
        preferences.edit().putBoolean(keyDescriptions,value).apply()
        if(!value) scope.launch { index.removeDescribeJobs() }
        if(enabled)schedule(force=true)
        changed()
    }
    suspend fun setEnabledForUsers(value: Boolean) {
        if (!value) { setEnabled(false); return }
        ensureLocalModelReady(ModelKind.Embedding)
        setEnabled(true)
    }
    suspend fun setDescriptionsForUsers(value: Boolean) {
        if (!value) { setDescriptions(false); return }
        ensureLocalModelReady(ModelKind.Generation)
        setDescriptions(true)
    }
    suspend fun clear() {
        setEnabled(false)
        runtime.unload()
        withContext(Dispatchers.IO){index.clear()}
        changed()
    }
    fun releaseMemory() { resetCaches();runtime.cancelGeneration();scope.launch { runtime.unload() } }
    private suspend fun ensureLocalModelReady(kind: ModelKind) {
        if (runtime.present(kind)) return
        val target = ModelCatalog.get(kind)
        val candidates = buildList {
            add(java.io.File(context.filesDir, "local_models_seed/${target.fileName}"))
            context.getExternalFilesDir(null)?.let { add(java.io.File(it, "dropzone-models/${target.fileName}")) }
        }
        val source = candidates.firstOrNull { it.isFile }
        if (source != null) {
            withContext(Dispatchers.IO) { runtime.install(kind, source.inputStream()) }
            return
        }
        error("请先下载模型")
    }
    val downloads = ModelDownloads(context, runtime, scope)
    private fun reconcileEnabledState() {
        if(!enabled)return
        if(runtime.present(ModelKind.Embedding))return
        preferences.edit().putBoolean(keyEnabled,false).putLong(keySession,sessionToken()+1).apply()
        WorkManager.getInstance(context).cancelAllWorkByTag("local-ai")
    }
}
