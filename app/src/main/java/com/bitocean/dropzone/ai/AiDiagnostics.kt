// 本机有界诊断仅保存阶段、类型和耗时；不收集提示词、资料正文或模型原文。
package com.bitocean.dropzone.ai

import java.util.UUID

internal data class AiFailure(val stage: String, val category: String, val type: String, val code: String = "")
internal class AiStageException(val failure: AiFailure, cause: Exception) : IllegalStateException(
    "${failure.stage}: ${failure.category} (${failure.type}/${failure.code})", cause)
internal data class AiDiagnosticEvent(val call: String, val stage: String, val elapsedMillis: Long,
    val outcome: String, val metadata: String)

internal object AiDiagnostics {
    private val events = ArrayDeque<AiDiagnosticEvent>()
    @Volatile var sink: ((List<AiDiagnosticEvent>)->Unit)? = null
    @Synchronized fun record(call: String, stage: String, started: Long, outcome: String, metadata: String = "") {
        events.addLast(AiDiagnosticEvent(call,stage,(System.nanoTime()/1_000_000-started).coerceAtLeast(0),outcome,metadata.take(240)))
        while(events.size>150) events.removeFirst()
        sink?.invoke(events.toList())
    }
    @Synchronized fun restore(saved: List<AiDiagnosticEvent>) { if(events.isEmpty()) events.addAll(saved.takeLast(150)) }
    @Synchronized fun snapshot() = events.toList()
    fun shape(output: GenerationOutput): String {
        val text=output.text.trim()
        val form=when { text.startsWith("{") -> "object";text.startsWith("```") -> "fence";text.isBlank() -> "empty";else -> "other" }
        return "chars=${text.length};form=$form;closed=${text.endsWith("}")};calls=${output.calls.size};finish=${output.finishReason?.take(24)}"
    }
    fun failure(stage: String, error: Exception): AiFailure {
        if(error is AiStageException) return error.failure
        val type = error.javaClass.simpleName
        val category = when {
            error is ModelBudgetException -> "设备资源限制"
            error is ModelContractException -> "输出契约错误"
            type == "JSONException" -> "JSON契约错误"
            error is kotlinx.coroutines.TimeoutCancellationException -> "超时"
            error is kotlinx.coroutines.CancellationException -> "取消"
            error is IllegalArgumentException -> "参数或输出契约错误"
            error is java.io.IOException -> "文件或IO错误"
            else -> "执行错误"
        }
        // 只映射已知字段/约束，禁止把可能含模型原文的 JSONException.message 直接保存。
        val message=error.message.orEmpty()
        val code=when {
            error is ModelBudgetException -> error.reason
            error is ModelContractException -> error.code
            "No value for description" in message -> "MISSING_DESCRIPTION"
            "No value for uncertainties" in message -> "MISSING_UNCERTAINTIES"
            "No value for answer" in message -> "MISSING_ANSWER"
            "No value for sources" in message -> "MISSING_SOURCES"
            "Unterminated" in message -> "JSON_INCOMPLETE"
            type == "JSONException" -> "JSON_INVALID_OR_FIELD_TYPE"
            type == "DateTimeParseException" -> "INVALID_DATE"
            message == "模型没有返回唯一合法工具调用" -> "TOOL_CALL_COUNT"
            message == "非法证据编号" || message == "模型引用了未知资料" -> "UNKNOWN_EVIDENCE"
            "存储空间不足" in message -> "STORAGE_INSUFFICIENT"
            else -> "UNCLASSIFIED"
        }
        return AiFailure(stage,category,type,code)
    }
    suspend fun <T> trace(stage: String, metadata: (T)->String = { "" }, operation: suspend ()->T): T {
        val call=UUID.randomUUID().toString().take(8)
        val started=System.nanoTime()/1_000_000
        record(call,stage,started,"开始")
        try { return operation().also { record(call,stage,started,"成功",metadata(it)) } }
        catch(error: kotlinx.coroutines.CancellationException) {
            record(call,stage,started,if(error is kotlinx.coroutines.TimeoutCancellationException) "超时" else "取消")
            throw error
        } catch(error: Exception) {
            val failure=failure(stage,error)
            record(call,stage,started,"失败",failure.category+":"+failure.type+":"+failure.code)
            throw if(error is AiStageException) error else AiStageException(failure,error)
        }
    }
}
