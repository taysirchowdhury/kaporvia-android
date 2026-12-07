package com.kaporvia.android.data.photo

import com.kaporvia.android.auth.ApiFailure
import com.kaporvia.android.auth.AuthRepository
import com.kaporvia.android.data.local.ClothingItemEntity
import java.io.IOException

internal interface PhotoRemote {
    suspend fun upload(owner: String,path: String,bytes: ByteArray)
    suspend fun download(owner: String,path: String): ByteArray
}
internal class AuthenticatedPhotoRemote(private val auth: AuthRepository) : PhotoRemote {
    override suspend fun upload(owner: String,path: String,bytes: ByteArray) { auth.photoRequest(owner,path,bytes) }
    override suspend fun download(owner: String,path: String) = auth.photoRequest(owner,path)
}
internal class PhotoSync(private val files: PhotoFiles, private val remote: PhotoRemote) {
    suspend fun ensureUploaded(item: ClothingItemEntity) {
        val path = item.photoStoragePath ?: return
        val owner = item.userId
        PhotoPolicy.validate(owner,item.id,path)
        // If this was uploaded on another device, download it rather than creating a broken reference.
        val bytes = files.read(owner,item.id,path)
        if (bytes == null) { cache(item); return }
        try { remote.upload(owner,path,bytes) }
        catch (e: ApiFailure) {
            // Storage reports duplicate objects as 400 or 409 depending on API version.
            // Accept only an identical existing object (lost response recovery).
            if (e.status !in setOf(400,409)) throw e
            val existing = remote.download(owner,path)
            if (!bytes.contentEquals(existing)) throw IOException("Photo identity conflict")
        }
    }
    suspend fun cache(item: ClothingItemEntity) {
        val path = item.photoStoragePath ?: return
        PhotoPolicy.validate(item.userId,item.id,path)
        if (!files.ready(item.userId,item.id,path)) {
            files.write(item.userId,item.id,path,remote.download(item.userId,path))
        }
    }
}
