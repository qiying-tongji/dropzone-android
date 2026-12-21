// 管理固定版本模型的本地导入、完整性校验和私有文件；不下载、不联网。
package com.bitocean.dropzone.ai

import java.io.File
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

internal enum class ModelKind { Embedding, Generation }
internal data class ModelArtifact(val kind: ModelKind, val fileName: String, val size: Long,
    val sha256: String, val revision: String)

internal object ModelCatalog {
    val embedding = ModelArtifact(ModelKind.Embedding, "embeddinggemma-2-text-vision-440m.litertlm",
        387710976, "92dcbea108899e5d6e30d919b0744f90d9967e80c67a4ab5503ac16d54f62eb0",
        "538e6574db281b4fe17993a3212f10c73bd678c6")
    val generation = ModelArtifact(ModelKind.Generation, "gemma-4-E2B-it.litertlm", 2481831936,
        "3bbd6af6e175fec302cf1a0ebbbf13a0dd15a446215e20abec980042d9f27415",
        "c6a1202a829ddd234650c1adaebfa7215c935c8b")
    fun get(kind: ModelKind) = if (kind == ModelKind.Embedding) embedding else generation
    const val embeddingProfile = "local:embeddinggemma2:538e6574:768:prefix1:image768-v1"
    const val analysisProfile = "local:gemma4e2b:c6a1202a:describe-v1:image768-v1"
}

internal class ModelArtifacts(private val directory: File,
    private val catalog: (ModelKind) -> ModelArtifact = ModelCatalog::get) {
    private val verified = mutableMapOf<ModelKind, Pair<Long, Long>>()
    fun file(kind: ModelKind) = File(directory, catalog(kind).fileName)
    fun present(kind: ModelKind) = file(kind).let { it.isFile && it.length() == catalog(kind).size }

    /** 同一进程内只复用相同长度/修改时间的已校验文件；重启后重新完整校验。 */
    fun uninstall(kind: ModelKind) {
        val target = file(kind)
        check(!target.exists() || target.delete())
        verified.remove(kind)
    }

    suspend fun verify(kind: ModelKind): File {
        val target = file(kind)
        val artifact = catalog(kind)
        require(present(kind)) { "请先导入 ${artifact.fileName}" }
        val stamp = target.length() to target.lastModified()
        if (verified[kind] != stamp) {
            target.inputStream().use { require(digest(it, artifact.size) == artifact.sha256) { "模型校验失败，请重新导入" } }
            verified[kind] = stamp
        }
        return target
    }

    /** 写入临时文件且完整校验后原子替换；失败和取消不损坏原模型。由运行管理器互斥调用。 */
    suspend fun install(kind: ModelKind, input: InputStream) {
        directory.mkdirs()
        val artifact = catalog(kind)
        val temporary = File(directory, artifact.fileName + ".part")
        try {
            val sha = MessageDigest.getInstance("SHA-256")
            var count = 0L
            temporary.outputStream().use { output ->
                val buffer = ByteArray(1024 * 1024)
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val size = input.read(buffer)
                    if (size < 0) break
                    count += size
                    require(count <= artifact.size) { "模型文件过大或产物版本不符" }
                    sha.update(buffer, 0, size); output.write(buffer, 0, size)
                }
            }
            require(count == artifact.size && hex(sha.digest()) == artifact.sha256) { "模型大小或 SHA-256 不匹配" }
            Files.move(temporary.toPath(), file(kind).toPath(), StandardCopyOption.ATOMIC_MOVE,
                StandardCopyOption.REPLACE_EXISTING)
            verified.remove(kind)
        } finally { temporary.delete() }
    }

    suspend fun adopt(kind: ModelKind, source: File) {
        val artifact = catalog(kind)
        if (source.length() != artifact.size ||
            source.inputStream().use { digest(it, artifact.size) } != artifact.sha256) {
            source.delete()
            error("文件校验失败，请重新下载")
        }
        currentCoroutineContext().ensureActive()
        Files.move(source.toPath(), file(kind).toPath(), StandardCopyOption.ATOMIC_MOVE,
            StandardCopyOption.REPLACE_EXISTING)
        verified.remove(kind)
    }

    suspend fun installFromFile(kind: ModelKind, file: File) {
        require(file.isFile) { "模型资源不存在：${file.path}" }
        file.inputStream().use { install(kind, it) }
    }

    private suspend fun digest(input: InputStream, expected: Long): String {
        val sha = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(1024 * 1024)
        var count = 0L
        while (true) {
            currentCoroutineContext().ensureActive()
            val size = input.read(buffer)
            if (size < 0) break
            count += size; sha.update(buffer, 0, size)
        }
        require(count == expected) { "模型校验期间文件发生变化" }
        return hex(sha.digest())
    }
    private fun hex(bytes: ByteArray) = bytes.joinToString("") { "%02x".format(it.toInt() and 255) }
}
