// 每次初始化原生引擎前重建并实际验证缓存目录，容忍系统在进程存活期间清理 cache。
package com.bitocean.dropzone.ai

import java.io.File

internal object ModelCacheDirectory {
    fun prepare(directory: File, minimumFreeBytes: Long = 0): String {
        require(minimumFreeBytes >= 0)
        check(directory.isDirectory || directory.mkdirs() || directory.isDirectory) {
            "无法准备本地 AI 缓存，请检查设备可用空间后重试"
        }
        // 原生 XNNPack 写满磁盘会直接 abort，不能依赖 Kotlin catch 捕获。
        check(directory.usableSpace >= minimumFreeBytes) {
            "本地 AI 所需存储空间不足，请释放空间后重试；仍可使用精准搜索或逐次授权云端增强"
        }
        // canWrite 在部分 Android 文件系统上不足以证明可写，使用临时文件验证。
        val probe = try { File.createTempFile("model-cache-", ".tmp", directory) }
        catch (failure: java.io.IOException) {
            throw IllegalStateException("本地 AI 缓存不可写，请检查设备可用空间后重试", failure)
        }
        try { probe.outputStream().use { it.write(0) } } finally { probe.delete() }
        return directory.absolutePath
    }
}
