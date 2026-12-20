package com.bitocean.dropzone.ai

// 统一管理本地语义检索参数，避免分散硬编码导致结果抖动。
internal object AiSearchConfig {
    const val SemanticThreshold = 0.60
    const val SemanticTopK = 50
    const val RrfK = 60
    const val RrfLimit = 50
}
