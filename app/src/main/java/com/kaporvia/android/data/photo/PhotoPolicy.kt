package com.kaporvia.android.data.photo

import com.kaporvia.android.data.WardrobeRules
import java.util.UUID

internal object PhotoPolicy {
    const val MAX_BYTES = 2 * 1024 * 1024
    const val MAX_EDGE = 1600
    const val MAX_SOURCE_BYTES = 32 * 1024 * 1024
    fun path(owner: String, item: String): String =
        "${WardrobeRules.id(owner)}/${WardrobeRules.id(item)}/${UUID.randomUUID()}.jpg"
    fun validate(owner: String, item: String, path: String): String {
        val parts = path.split('/')
        require(parts.size == 3 && parts[0] == WardrobeRules.id(owner) && parts[1] == WardrobeRules.id(item))
        require(parts[2].substringAfterLast('.') in setOf("jpg", "png", "webp"))
        WardrobeRules.id(parts[2].substringBeforeLast('.'))
        return path
    }
    fun validateOwner(owner: String, path: String): String {
        val parts = path.split('/')
        require(parts.size == 3)
        return validate(owner, parts[1], path)
    }
    fun jpeg(bytes: ByteArray): Boolean = bytes.size in 4..MAX_BYTES &&
        (bytes[0].toInt() and 255) == 255 && (bytes[1].toInt() and 255) == 216 &&
        (bytes[bytes.lastIndex-1].toInt() and 255) == 255 && (bytes.last().toInt() and 255) == 217
}

/** Keep is distinct from Remove; cancelling an editor never modifies an existing photo. */
internal sealed interface PhotoChange {
    data object Keep : PhotoChange
    data object Remove : PhotoChange
    class Replace(val bytes: ByteArray) : PhotoChange
}
