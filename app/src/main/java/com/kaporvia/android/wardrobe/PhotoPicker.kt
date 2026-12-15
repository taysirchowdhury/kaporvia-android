package com.kaporvia.android.wardrobe

import android.net.Uri
import android.content.ClipData
import android.content.Context
import android.content.Intent
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.FileProvider
import androidx.lifecycle.lifecycleScope
import com.kaporvia.android.data.photo.PhotoCodec
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

// A dedicated provider avoids device-specific issues with direct FileProvider declaration.
class KaporviaPhotoProvider : FileProvider()

internal class PhotoPicker(private val activity: AppCompatActivity) {
    private var callback: ((ByteArray?, Boolean) -> Unit)? = null
    private var cameraFile: File? = null
    private val gallery = activity.registerForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri -> receive(uri) }
    private val camera = activity.registerForActivityResult(object : ActivityResultContracts.TakePicture() {
        override fun createIntent(context: Context, input: Uri): Intent = super.createIntent(context,input).apply {
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
            clipData = ClipData.newRawUri("capture",input)
        }
    }) { success ->
        val file = cameraFile
        cameraFile = null
        receive(if (success && file != null) Uri.fromFile(file) else null,file)
    }
    fun choose(fromCamera: Boolean, result: (ByteArray?, Boolean) -> Unit) {
        if (callback != null) return
        callback = result
        try {
            if (fromCamera) {
                val dir = File(activity.cacheDir,"photo-capture").apply { mkdirs() }
                val file = File.createTempFile("capture-",".jpg",dir)
                cameraFile = file
                camera.launch(FileProvider.getUriForFile(activity,"${activity.packageName}.photos",file))
            } else gallery.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
        } catch (_: Exception) {
            cameraFile?.delete(); cameraFile = null; callback = null; result(null,true)
        }
    }
    private fun receive(uri: Uri?, file: File? = null) {
        val result = callback
        callback = null
        if (result == null || uri == null) { file?.delete(); result?.invoke(null,false); return }
        activity.lifecycleScope.launch {
            try {
                val bytes = withContext(Dispatchers.IO) { PhotoCodec.importImage(activity,uri) }
                result(bytes,false)
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { result(null,true) }
            finally { file?.delete() }
        }
    }
}
