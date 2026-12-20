// 用标准摘要绑定结构化字段与实际字节；长度前缀避免字符串拼接产生歧义。
package com.bitocean.dropzone.ai

import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.security.MessageDigest

internal object ContentFingerprint {
    fun fields(fields: List<ByteArray>): String {
        val bytes = ByteArrayOutputStream()
        DataOutputStream(bytes).use { output ->
            for (field in fields) { output.writeInt(field.size); output.write(field) }
        }
        return MessageDigest.getInstance("SHA-256").digest(bytes.toByteArray())
            .joinToString("") { "%02x".format(it.toInt() and 255) }
    }

    fun strings(fields: List<String>): String = fields(fields.map { it.toByteArray(Charsets.UTF_8) })
}
