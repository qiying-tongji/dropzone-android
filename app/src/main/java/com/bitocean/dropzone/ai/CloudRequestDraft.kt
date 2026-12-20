// 封存本次授权的图片指纹和创建时间，不将上传包或授权写入持久存储。
package com.bitocean.dropzone.ai

internal data class CloudRequestDraft(val payload: CloudPayload, val pixels: Map<Long, String>,
    val created: Long = System.currentTimeMillis())
internal data class CloudAnswer(val text: String, val sources: List<EvidenceRef>,
    val origins: List<EvidenceRef> = sources)
