package com.kaporvia.android.data.photo

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.media.ExifInterface
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class PhotoCodecTest {
    @Test fun compressesAndNormalizesLargePhoto() {
        val bitmap = Bitmap.createBitmap(2300,1200,Bitmap.Config.ARGB_8888)
        val original = try {
            bitmap.eraseColor(Color.BLUE)
            ByteArrayOutputStream().also { check(bitmap.compress(Bitmap.CompressFormat.PNG,100,it)) }.toByteArray()
        } finally { bitmap.recycle() }
        val bytes = PhotoCodec.encode(original)
        assertTrue(PhotoPolicy.jpeg(bytes))
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes,0,bytes.size,opts)
        assertEquals(1600,opts.outWidth)
        assertTrue(opts.outHeight in 1..1600)
        assertEquals("image/jpeg",opts.outMimeType)
        assertNull(ExifInterface(ByteArrayInputStream(bytes)).getAttribute(ExifInterface.TAG_GPS_LATITUDE))
    }
    @Test fun rejectsNonImageAndCrossAccountCachePath() {
        try { PhotoCodec.encode("not an image".toByteArray()); fail("Expected rejection") }
        catch (_: IllegalArgumentException) { }
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val owner = UUID.randomUUID().toString(); val item = UUID.randomUUID().toString()
        val other = UUID.randomUUID().toString(); val files = PhotoFiles(context)
        try {
            val path = PhotoPolicy.path(owner,item)
            assertFalse(files.ready(other,item,path))
            try { files.read(other,item,path); fail("Expected cross-owner rejection") }
            catch (_: IllegalArgumentException) { }
        } finally { File(context.noBackupFilesDir,"wardrobe-photos/$owner").deleteRecursively() }
    }
}
