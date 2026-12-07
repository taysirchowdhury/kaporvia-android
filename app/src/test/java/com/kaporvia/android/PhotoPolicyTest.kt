package com.kaporvia.android

import com.kaporvia.android.data.photo.PhotoPolicy
import org.junit.Assert.*
import org.junit.Test
import java.util.UUID

class PhotoPolicyTest {
    @Test fun immutablePathsAreScopedToOwnerAndItem() {
        val owner = UUID.randomUUID().toString(); val item = UUID.randomUUID().toString()
        val path = PhotoPolicy.path(owner,item)
        assertEquals(path,PhotoPolicy.validate(owner,item,path))
        assertNotEquals(path,PhotoPolicy.path(owner,item))
        for (bad in listOf("../$path", "$owner/$item/../file.jpg", "$owner/$item/not-a-uuid.jpg", "$path.exe")) {
            try { PhotoPolicy.validate(owner,item,bad); fail("Unsafe path accepted") } catch (_: IllegalArgumentException) { }
        }
        try { PhotoPolicy.validate(UUID.randomUUID().toString(),item,path); fail("Wrong owner accepted") }
        catch (_: IllegalArgumentException) { }
        try { PhotoPolicy.validate(owner,UUID.randomUUID().toString(),path); fail("Wrong item accepted") }
        catch (_: IllegalArgumentException) { }
    }
    @Test fun rejectsOversizeOrInvalidJpegEnvelope() {
        assertTrue(PhotoPolicy.jpeg(byteArrayOf(-1,-40,-1,-39)))
        assertFalse(PhotoPolicy.jpeg(byteArrayOf(1,2,3,4)))
        assertFalse(PhotoPolicy.jpeg(byteArrayOf(-1,-40)))
        val tooLarge = ByteArray(PhotoPolicy.MAX_BYTES+1)
        tooLarge[0] = -1; tooLarge[1] = -40; tooLarge[tooLarge.lastIndex-1] = -1; tooLarge[tooLarge.lastIndex] = -39
        assertFalse(PhotoPolicy.jpeg(tooLarge))
    }
}
