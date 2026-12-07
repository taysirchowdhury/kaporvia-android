package com.kaporvia.android

import com.kaporvia.android.data.*
import org.junit.Assert.*
import org.junit.Test
import java.util.UUID

class WardrobeRulesTest {
    private val id = UUID.randomUUID().toString()
    private fun rejected(issue: WardrobeIssue, block: () -> Unit) {
        try { block(); fail("Expected $issue") }
        catch (e: WardrobeFailure) { assertEquals(issue, e.issue) }
    }
    @Test fun normalizesClothingDraft() {
        val result = WardrobeRules.clothing(ClothingDraft(id, "  Shirt ", "  ", "#abcdef", brand = " Brand "))
        assertEquals("Shirt", result.name)
        assertNull(result.primaryColor)
        assertEquals("#ABCDEF", result.colorHex)
        assertEquals("Brand", result.brand)
    }
    @Test fun rejectsInvalidInputs() {
        rejected(WardrobeIssue.INVALID_NAME) { WardrobeRules.name("   ", 60) }
        rejected(WardrobeIssue.INVALID_NAME) { WardrobeRules.name("x".repeat(61), 60) }
        rejected(WardrobeIssue.INVALID_FIELD) { WardrobeRules.clothing(ClothingDraft(id, "Shirt", brand = "x".repeat(81))) }
        rejected(WardrobeIssue.INVALID_COLOR) { WardrobeRules.clothing(ClothingDraft(id, "Shirt", colorHex = "#123")) }
        rejected(WardrobeIssue.INVALID_SLOT) { WardrobeRules.slot("invalid") }
        rejected(WardrobeIssue.INVALID_ID) { WardrobeRules.id("not-a-uuid") }
    }
    @Test fun serverCompatibleNameLengths() {
        assertEquals(120, WardrobeRules.name("x".repeat(120), 120).length)
        assertEquals("🧥", WardrobeRules.name("🧥", 1))
        rejected(WardrobeIssue.INVALID_NAME) { WardrobeRules.name("a\u0000b", 60) }
    }
}
