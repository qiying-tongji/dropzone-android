// 本地模型契约和候选配置；这里只声明能力，不下载、载入或伪装真实推理。
package com.bitocean.dropzone.ai

internal data class LocalModelProfile(
    val modelId: String,
    val artifactId: String,
    val revision: String,
    val runtime: String,
    val dimensions: Int? = null
) {
    init {
        require(modelId.isNotBlank() && artifactId.isNotBlank() && revision.isNotBlank() && runtime.isNotBlank())
        require(dimensions == null || dimensions > 0)
    }
}

internal interface LocalEmbeddingGateway {
    val profile: LocalModelProfile
    suspend fun text(text: String): FloatArray
    suspend fun image(bytes: ByteArray): FloatArray
}

internal data class VisualObservation(val description: String, val uncertainties: List<String>,
    val entities: List<String> = emptyList(), val facts: List<String> = emptyList())

internal interface LocalVisionGateway {
    suspend fun describe(image: ByteArray): VisualObservation
    suspend fun inspect(image: ByteArray, question: String): VisualObservation
}

// 仅作候选标识；实施时必须选定产物 revision，不能用候选名声称模型已就绪。
internal object LocalModelCandidates {
    const val EMBEDDING = "google/embeddinggemma-2"
    const val GENERATION = "google/gemma-4-E2B-it"
    const val GENERATION_ARTIFACT = "litert-community/gemma-4-E2B-it-litert-lm"
}
