// 设备能力和实时内存分开判断。以下为首轮保护性预算，需按真机数据校准。
package com.bitocean.dropzone.ai

internal enum class AiTier(val label: String) {
    Fields("资料搜索"),
    Semantic("语义搜索"),
    Assistant("语义搜索与对话");

    fun supports(kind: ModelKind) = when (kind) {
        ModelKind.Embedding -> this != Fields
        ModelKind.Generation -> this == Assistant
    }
}

internal data class DeviceMemory(
    val totalMiB: Long,
    val availableMiB: Long,
    val thresholdMiB: Long,
    val low: Boolean
)

internal class ModelBudgetException(val reason: String) : IllegalStateException(reason)

internal object DeviceAiPolicy {
    const val TEMPORARY = "MEMORY_PRESSURE"
    const val UNSUPPORTED = "DEVICE_TIER"
    const val retryMessage = "当前可用内存不足，已暂停模型调用。可先用资料搜索，释放内存后再试。"

    // 以系统报告的物理内存为准，不把交换空间和厂商的内存扩展算进去。
    fun tier(totalMiB: Long, is64Bit: Boolean, lowRamDevice: Boolean): AiTier = when {
        !is64Bit || lowRamDevice || totalMiB < 3072 -> AiTier.Fields
        totalMiB < 6144 -> AiTier.Semantic
        else -> AiTier.Assistant
    }

    // 冷启动预留引擎和系统空间，已驻留时只检查额外工作空间，避免反复卸载重载。
    fun allows(memory: DeviceMemory, kind: ModelKind, resident: Boolean): Boolean {
        if (memory.low) return false
        val extra = when {
            resident -> 128L
            kind == ModelKind.Generation -> 2560L
            else -> 896L
        }
        return memory.availableMiB - maxOf(memory.thresholdMiB, 384L) >= extra
    }

    fun idleMillis(kind: ModelKind) = if (kind == ModelKind.Generation) 60_000L else 120_000L
}
