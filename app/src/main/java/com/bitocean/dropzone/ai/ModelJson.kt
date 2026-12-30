// 读取模型返回的单个结构化对象；仅兼容完整代码围栏，不猜字段、不截取任意正文或补造引用。
package com.bitocean.dropzone.ai

import android.util.JsonReader
import android.util.JsonToken
import java.io.StringReader
import org.json.JSONArray
import org.json.JSONObject

internal class ModelContractException(val code: String) : IllegalArgumentException(code)

internal object ModelJson {
    private val fence = Regex("\\A```(?:json)?[ \\t]*\\r?\\n([\\s\\S]*?)\\r?\\n```\\z", RegexOption.IGNORE_CASE)

    /** 当前两个输出契约只含字符串和字符串数组；严格拒绝重复字段、错误类型和尾随内容。 */
    fun objectValue(raw: String): JSONObject {
        if (raw.length > 16_384) throw ModelContractException("JSON_TOO_LARGE")
        val text = raw.trim()
        val body = if (text.startsWith("```")) fence.matchEntire(text)?.groupValues?.get(1)
            ?: throw ModelContractException("JSON_FENCE") else text
        try {
            return JsonReader(StringReader(body)).use { reader ->
                reader.isLenient = false
                val result = JSONObject()
                val names = mutableSetOf<String>()
                reader.beginObject()
                while (reader.hasNext()) {
                    val name = reader.nextName()
                    if (!names.add(name) || names.size > 8) throw ModelContractException("JSON_FIELDS")
                    when (reader.peek()) {
                        JsonToken.STRING -> result.put(name, reader.nextString())
                        JsonToken.BEGIN_ARRAY -> {
                            val values = JSONArray()
                            reader.beginArray()
                            while (reader.hasNext()) {
                                if (reader.peek() != JsonToken.STRING || values.length() >= 50)
                                    throw ModelContractException("JSON_FIELD_TYPE")
                                values.put(reader.nextString())
                            }
                            reader.endArray()
                            result.put(name, values)
                        }
                        else -> throw ModelContractException("JSON_FIELD_TYPE")
                    }
                }
                reader.endObject()
                if (reader.peek() != JsonToken.END_DOCUMENT) throw ModelContractException("JSON_TRAILING")
                result
            }
        } catch (error: ModelContractException) { throw error }
        catch (_: Exception) { throw ModelContractException("JSON_FORMAT") }
    }

    fun fields(json: JSONObject, expected: Set<String>) {
        if (json.keys().asSequence().toSet() != expected) throw ModelContractException("JSON_FIELDS")
    }

    fun text(json: JSONObject, name: String): String = (json.opt(name) as? String)
        ?.takeIf { it.isNotBlank() } ?: throw ModelContractException("JSON_FIELD_TYPE")

    fun strings(json: JSONObject, name: String): List<String> {
        val values = json.opt(name) as? JSONArray ?: throw ModelContractException("JSON_FIELD_TYPE")
        return (0 until values.length()).map {
            values.opt(it) as? String ?: throw ModelContractException("JSON_FIELD_TYPE")
        }
    }

    fun answer(raw: String, citations: Map<String, EvidenceRef>): AgentAnswer {
        val json = objectValue(raw)
        fields(json, if(json.has("status"))setOf("answer","sources","status") else setOf("answer", "sources"))
        val answer = text(json, "answer")
        val ids = strings(json, "sources")
        if(json.optString("status")=="insufficient") {
            if(ids.isNotEmpty())throw ModelContractException("INSUFFICIENT_SOURCES")
            return AgentAnswer("目前没有找到足够相关的资料。可以补充时间、地点或更具体的线索，我再帮你查找。",emptyList(),true)
        }
        if(json.has("status") && json.optString("status")!="answered")throw ModelContractException("ANSWER_STATUS")
        if (answer.length > 8_000 || ids.isEmpty() || ids.size > citations.size || ids.distinct().size != ids.size)
            throw ModelContractException("ANSWER_SOURCES")
        return AgentAnswer(answer, ids.map { citations[it] ?: throw ModelContractException("UNKNOWN_EVIDENCE") })
    }

    fun visual(raw: String): VisualObservation {
        val json = objectValue(raw)
        // 旧版两字段输出仍合法。可选字段一旦出现，必须是字符串数组。
        val extras = setOf("entities","facts").filter { json.has(it) }
        fields(json, setOf("description", "uncertainties") + extras)
        fun optional(name: String) = if (name in extras) strings(json,name) else emptyList()
        return VisualObservation(text(json,"description"),strings(json,"uncertainties"),
            optional("entities"),optional("facts"))
    }
}
