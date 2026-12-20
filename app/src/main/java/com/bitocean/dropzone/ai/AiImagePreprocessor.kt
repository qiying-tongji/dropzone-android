// 复用已有照片授权，按比例缩小并重编码；纠正方向且剥离原 EXIF，不复制原图到资料库。
package com.bitocean.dropzone.ai

import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import com.bitocean.dropzone.Memory
import com.bitocean.dropzone.PhotoLibrary
import android.content.Context
import java.io.ByteArrayOutputStream

internal class AiImagePreprocessor(private val context: Context, private val photos: PhotoLibrary) {
    fun read(item: Memory): ByteArray {
        require(item.kind=="photo" && !item.hidden && photos.accessible(item) && photos.readable(Uri.parse(item.uri))) { "照片权限或来源已失效" }
        val bitmap=ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver,Uri.parse(item.uri))) { decoder,info,_ ->
            decoder.allocator=ImageDecoder.ALLOCATOR_SOFTWARE
            val scale=768.0/maxOf(info.size.width,info.size.height).coerceAtLeast(768)
            decoder.setTargetSize((info.size.width*scale).toInt().coerceAtLeast(1),(info.size.height*scale).toInt().coerceAtLeast(1))
        }
        try {
            val bytes=ByteArrayOutputStream().use { output ->
                check(bitmap.compress(Bitmap.CompressFormat.JPEG,85,output));output.toByteArray()
            }
            require(bytes.size<=2*1024*1024)
            require(photos.accessible(item) && photos.readable(Uri.parse(item.uri))) { "读取期间照片权限变化" }
            return bytes
        } finally { bitmap.recycle() }
    }
    fun fingerprint(bytes: ByteArray)=ContentFingerprint.fields(listOf(bytes))
}
