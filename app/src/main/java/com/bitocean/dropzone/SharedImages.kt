// 仅为无法保留读取授权的外部分享保存私有副本。
package com.bitocean.dropzone

import android.content.Context
import android.graphics.BitmapFactory
import android.net.Uri
import android.webkit.MimeTypeMap
import androidx.core.content.FileProvider
import java.io.File
import java.security.MessageDigest

class SharedImageProvider : FileProvider()

internal class SharedImages(private val context: Context) {
    private val directory = File(context.filesDir, "shared-images")
    private val authority = context.packageName + ".sharedimages"
    private val validName = Regex("[0-9a-f]{64}[.][a-z0-9]+")
    private fun uri(file: File) = FileProvider.getUriForFile(context, authority, file)

    fun addTo(grants: MutableSet<String>) {
        directory.listFiles()?.forEach {
            if (validName.matches(it.name)) grants.add(uri(it).toString())
        }
    }

    fun release(value: Uri): Boolean {
        if (value.authority != authority) return false
        val name = value.lastPathSegment.orEmpty()
        if (validName.matches(name)) {
            val file = File(directory, name)
            if (uri(file) == value) file.delete()
        }
        return true
    }

    fun copy(source: Uri): Uri {
        require(source.scheme == "content" && source.authority != authority)
        directory.mkdirs()
        val temp = File.createTempFile("incoming", ".part", directory)
        try {
            val digest = MessageDigest.getInstance("SHA-256")
            requireNotNull(context.contentResolver.openInputStream(source)).use { input ->
                temp.outputStream().buffered().use { output ->
                    val buffer = ByteArray(65536)
                    var size = 0L
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        size += count
                        require(size <= 100L * 1024 * 1024)
                        digest.update(buffer, 0, count)
                        output.write(buffer, 0, count)
                    }
                }
            }
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(temp.path, bounds)
            require(bounds.outWidth > 0 && bounds.outHeight > 0)
            val ext = MimeTypeMap.getSingleton().getExtensionFromMimeType(bounds.outMimeType) ?: "img"
            val hash = digest.digest().joinToString("") { "%02x".format(it) }
            val target = File(directory, "$hash.$ext")
            require(validName.matches(target.name))
            check(target.isFile || temp.renameTo(target))
            return uri(target)
        } finally {
            temp.delete()
        }
    }
}
