package com.kaporvia.android

import com.kaporvia.android.data.*
import com.kaporvia.android.data.local.*
import org.junit.Assert.*
import org.junit.Test

class WardrobeSearchTest {
    private val categories = listOf(ClothingCategoryEntity("owner", "tops", "Shirts", "top"), ClothingCategoryEntity("owner", "bottom", "Trousers", "bottom"))
    private val items = listOf(
        ClothingItemEntity("owner", "a", "tops", "Linen Shirt", "Blue", occasion = "Casual", brand = "Acme"),
        ClothingItemEntity("owner", "b", "bottom", "Black Jeans", "Black", occasion = "Casual", brand = "Acme"),
        ClothingItemEntity("owner", "c", "tops", "Silk Blouse", "Blue", occasion = "Formal", brand = "Other"),
        ClothingItemEntity("owner", "d", "tops", "Deleted Shirt", "Blue", deletedAt = "2026-01-01T00:00:00Z"))
    private fun selected(filter: WardrobeFilter) = WardrobeSearch.select(items, categories, filter).map { it.id }
    @Test fun searchesMultipleFieldsAndTokensIgnoringCase() {
        assertEquals(listOf("a"), selected(WardrobeFilter(query = " ACME  blue linen ")))
        assertEquals(listOf("a", "c"), selected(WardrobeFilter(query = "shirts")))
        assertTrue(selected(WardrobeFilter(query = "does not exist")).isEmpty())
    }
    @Test fun combinesFiltersAndExcludesDeletedItems() {
        assertEquals(listOf("a"), selected(WardrobeFilter(categoryId = "tops", color = " blue ", occasion = "CASUAL")))
        assertTrue(selected(WardrobeFilter(categoryId = "missing")).isEmpty())
        assertEquals(listOf("b", "a", "c"), selected(WardrobeFilter()))
    }
    @Test fun deterministicSortingAndDynamicOptions() {
        assertEquals(listOf("c", "a", "b"), selected(WardrobeFilter(sort = WardrobeSort.NAME_DESC)))
        assertEquals(listOf("a", "c", "b"), selected(WardrobeFilter(sort = WardrobeSort.CATEGORY)))
        assertEquals(listOf("Black", "Blue"), WardrobeSearch.options(listOf("Blue", " blue ", null, "", "Black")))
    }
    @Test fun literalSearchDoesNotTreatSymbolsAsPatterns() {
        assertTrue(selected(WardrobeFilter(query = "%_.*")).isEmpty())
        assertFalse(WardrobeFilter(sort = WardrobeSort.NAME_DESC).active)
        assertTrue(WardrobeFilter(color = "Blue").active)
    }
}
