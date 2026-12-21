package com.bitocean.dropzone.ai

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import java.io.*
import java.net.URL
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow

internal class ModelDownloads(context: Context, val runtime: ModelRuntimeManager, private val scope: CoroutineScope) {
    private val cm = context.getSystemService(ConnectivityManager::class.java)
    private val prefs = context.getSharedPreferences("model_downloads",0)
    private val dir = File(context.filesDir,"local_models").apply { mkdirs() }
    var wifiOnly: Boolean
        get() = prefs.getBoolean("wifi",true)
        set(value) { prefs.edit().putBoolean("wifi",value).apply() }
    fun partial(kind: ModelKind) = File(dir,ModelCatalog.get(kind).fileName+".download")
    fun used() = dir.listFiles()?.sumOf { it.length() } ?: 0L
    data class State(val kind: ModelKind? = null, val label: String = "", val busy: Boolean = false)
    val state = MutableStateFlow(State())
    private var job: Job? = null
    fun pause() { job?.cancel() }

    suspend fun remove(kind: ModelKind) {
        check(!state.value.busy)
        state.value = State(kind, "正在移除…", true)
        try {
            runtime.uninstall(kind)
            withContext(Dispatchers.IO) {
                val part = partial(kind)
                check(!part.exists() || part.delete())
            }
        } finally {
            state.value = State()
        }
    }

    fun start(kind: ModelKind) {
        if (state.value.busy) return
        if (job?.isCompleted == false || runtime.present(kind)) return
        val item = ModelCatalog.get(kind)
        val target = partial(kind)
        state.value = State(kind,"正在连接…",true)
        job = scope.launch {
            var message = "已暂停"
            try {
                check(dir.usableSpace >= item.size - target.length() + 128L * 1024 * 1024) { "存储不足，请释放空间" }
                if (target.length() > item.size) target.delete()
                val repo = if (kind == ModelKind.Embedding) "embeddinggemma-2-text-vision-440m" else "gemma-4-E2B-it"
                val path = "litert-community/$repo-litert-lm/resolve/" + item.revision + "/" + item.fileName
                for (host in listOf("hf-mirror.com","huggingface.co")) {
                    if (target.length() == item.size) break
                    ensureActive()
                    try {
                        fetch(URL("https://$host/$path"),item,target)
                        break
                    } catch (e: IOException) {
                        if (host == "huggingface.co") throw e
                    }
                }
                ensureActive()
                state.value = State(kind,"正在校验完整性…",true)
                runtime.adopt(kind,target)
                message = "已安装"
            } catch (e: CancellationException) { throw e }
            catch (e: IllegalStateException) { message = e.message ?: "请重试" }
            catch (_: Exception) { message = "下载中断，请检查网络和空间后重试" }
            finally { state.value = State(kind,message) }
        }
    }

    private suspend fun fetch(url: URL, item: ModelArtifact, target: File) {
        val network = checkNotNull(cm.activeNetwork) { "请先连接网络" }
        if (wifiOnly) check(cm.getNetworkCapabilities(network)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)==true) {
            "请连接 Wi-Fi 后继续"
        }
        val conn = network.openConnection(url) as javax.net.ssl.HttpsURLConnection
        val offset = target.length()
        try {
            conn.connectTimeout = 12000
            conn.readTimeout = 20000
            conn.setRequestProperty("Accept-Encoding","identity")
            if (offset > 0) conn.setRequestProperty("Range","bytes=$offset-")
            val append = when(conn.responseCode) {
                200 -> false
                206 -> {
                    if (conn.getHeaderField("Content-Range") != "bytes $offset-"+(item.size-1)+"/"+item.size)
                        throw IOException("Range")
                    true
                }
                else -> throw IOException("HTTP")
            }
            val start = if (append) offset else 0L
            if (conn.contentLengthLong >= 0 && conn.contentLengthLong != item.size-start) throw IOException("Size")
            conn.inputStream.use { input ->
                FileOutputStream(target,append).use { out ->
                    val buffer = ByteArray(256*1024)
                    var count = start
                    while (count < item.size) {
                        currentCoroutineContext().ensureActive()
                        val n = input.read(buffer)
                        if (n < 0 || count+n > item.size) throw IOException("Size")
                        out.write(buffer,0,n)
                        count += n
                        state.value = State(item.kind,"下载中  "+count*100/item.size+"%",true)
                    }
                }
            }
        } finally { conn.disconnect() }
    }
}
