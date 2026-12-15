package com.kaporvia.android.data.photo

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import androidx.core.util.AtomicFile
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.io.IOException
import kotlin.math.roundToInt

/** Private, non-backed-up immutable files. A file is durable before Room references it. */
internal class PhotoFiles(context: Context) {
    private val root = File(context.applicationContext.noBackupFilesDir, "wardrobe-photos")
    private fun file(owner: String, item: String, path: String) = File(root, PhotoPolicy.validate(owner,item,path))
    fun ready(owner: String, item: String, path: String?) = path != null &&
        runCatching { file(owner,item,path).let { it.isFile && it.length() in 1L..PhotoPolicy.MAX_BYTES.toLong() } }.getOrDefault(false)
    fun read(owner: String, item: String, path: String): ByteArray? {
        val f = file(owner,item,path)
        return if (!f.isFile) null else f.inputStream().use { bounded(it,PhotoPolicy.MAX_BYTES) }
    }
    fun write(owner: String, item: String, path: String, bytes: ByteArray) {
        require(bytes.size in 1..PhotoPolicy.MAX_BYTES)
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes,0,bytes.size,bounds)
        require(bounds.outWidth in 1..8192 && bounds.outHeight in 1..8192 && bounds.outWidth.toLong()*bounds.outHeight <= 32_000_000)
        val mime = when(path.substringAfterLast('.')) { "jpg" -> "image/jpeg"; "png" -> "image/png"; else -> "image/webp" }
        require(bounds.outMimeType == mime)
        requireNotNull(PhotoCodec.thumbnail(bytes)).recycle()
        val f = file(owner,item,path)
        if (f.isFile) { require(read(owner,item,path)?.contentEquals(bytes) == true); return }
        check(f.parentFile?.let { it.isDirectory || it.mkdirs() } == true)
        val atomic = AtomicFile(f)
        val stream = atomic.startWrite()
        try { stream.write(bytes); atomic.finishWrite(stream) }
        catch (e: Exception) { atomic.failWrite(stream); throw e }
    }
    fun storeNew(owner: String, item: String, bytes: ByteArray): String {
        require(PhotoPolicy.jpeg(bytes))
        val path = PhotoPolicy.path(owner,item)
        write(owner,item,path,bytes)
        return path
    }
    fun thumbnail(owner: String,item: String,path: String?): Bitmap? = runCatching {
        if (path == null) null else read(owner,item,path)?.let { PhotoCodec.thumbnail(it) }
    }.getOrNull()
}

internal fun bounded(input: InputStream, limit: Int): ByteArray {
    val result = ByteArrayOutputStream()
    val buffer = ByteArray(8192)
    var total = 0
    while (true) {
        val n = input.read(buffer)
        if (n < 0) break
        total += n
        if (total > limit) throw IOException("Image exceeds size limit")
        result.write(buffer,0,n)
    }
    return result.toByteArray()
}

internal object PhotoCodec {
    fun importImage(context: Context, uri: Uri): ByteArray = context.contentResolver.openInputStream(uri)?.use {
        encode(bounded(it,PhotoPolicy.MAX_SOURCE_BYTES))
    } ?: throw IOException("Cannot open image")
    fun thumbnail(bytes: ByteArray): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes,0,bytes.size,bounds)
        if (bounds.outWidth !in 1..8192 || bounds.outHeight !in 1..8192) return null
        val sample = BitmapFactory.Options().apply {
            inSampleSize = 1
            while (maxOf(bounds.outWidth,bounds.outHeight)/inSampleSize > 640) inSampleSize *= 2
        }
        return BitmapFactory.decodeByteArray(bytes,0,bytes.size,sample)
    }
    fun encode(source: ByteArray): ByteArray {
        require(source.size in 1..PhotoPolicy.MAX_SOURCE_BYTES)
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(source,0,source.size,bounds)
        require(bounds.outWidth in 1..32768 && bounds.outHeight in 1..32768 && bounds.outWidth.toLong()*bounds.outHeight <= 150_000_000)
        val options = BitmapFactory.Options().apply {
            inSampleSize = 1
            while (maxOf(bounds.outWidth,bounds.outHeight)/inSampleSize > PhotoPolicy.MAX_EDGE*2) inSampleSize *= 2
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        var bitmap = BitmapFactory.decodeByteArray(source,0,source.size,options) ?: throw IOException("Invalid image")
        try {
            val orientation = runCatching { ExifInterface(ByteArrayInputStream(source)).getAttributeInt(ExifInterface.TAG_ORIENTATION,1) }.getOrDefault(1)
            val matrix = Matrix().apply {
                when (orientation) {
                    2 -> setScale(-1f,1f)
                    3 -> setRotate(180f)
                    4 -> setScale(1f,-1f)
                    5 -> { setRotate(90f); postScale(-1f,1f) }
                    6 -> setRotate(90f)
                    7 -> { setRotate(-90f); postScale(-1f,1f) }
                    8 -> setRotate(-90f)
                }
            }
            if (!matrix.isIdentity) {
                val next = Bitmap.createBitmap(bitmap,0,0,bitmap.width,bitmap.height,matrix,true)
                if (next !== bitmap) { bitmap.recycle(); bitmap = next }
            }
            val ratio = minOf(1f, PhotoPolicy.MAX_EDGE.toFloat()/maxOf(bitmap.width,bitmap.height))
            if (ratio < 1f) {
                val next = Bitmap.createScaledBitmap(bitmap,(bitmap.width*ratio).roundToInt().coerceAtLeast(1),(bitmap.height*ratio).roundToInt().coerceAtLeast(1),true)
                if (next !== bitmap) { bitmap.recycle(); bitmap = next }
            }
            // Flatten transparency and strip all source EXIF/metadata by encoding pixels anew.
            val flattened = Bitmap.createBitmap(bitmap.width,bitmap.height,Bitmap.Config.ARGB_8888)
            try {
                Canvas(flattened).apply { drawColor(Color.WHITE); drawBitmap(bitmap,0f,0f,null) }
                for (quality in listOf(85,75,65,50,35,20)) {
                    val output = ByteArrayOutputStream()
                    check(flattened.compress(Bitmap.CompressFormat.JPEG,quality,output))
                    val bytes = output.toByteArray()
                    if (PhotoPolicy.jpeg(bytes)) return bytes
                }
            } finally { flattened.recycle() }
            throw IOException("Cannot compress image")
        } finally { bitmap.recycle() }
    }
}
