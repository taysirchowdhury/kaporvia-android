package com.kaporvia.android

import com.kaporvia.android.data.*
import com.kaporvia.android.data.local.*
import org.junit.Assert.*
import org.junit.Test

class OutfitFeedbackRulesTest {
    @Test fun validatesRatingAndOptionalNotes() {
        assertEquals(OutfitFeedback(5,"Comfortable"),OutfitFeedbackRules.normalize(OutfitFeedback(5,"  Comfortable  ")))
        assertEquals(OutfitFeedback(),OutfitFeedbackRules.normalize(OutfitFeedback(null,"  ")))
        for(r in listOf(0,-1,6)) {
            try { OutfitFeedbackRules.normalize(OutfitFeedback(r)); fail("Invalid rating accepted") }
            catch(e:WardrobeFailure) { assertEquals(WardrobeIssue.INVALID_FIELD,e.issue) }
        }
    }
    @Test fun unicodeLimitAndNullByteValidation() {
        val exact="😀".repeat(1000)
        assertEquals(exact,OutfitFeedbackRules.normalize(OutfitFeedback(notes=exact)).notes)
        for(n in listOf(exact+"a","bad\u0000note")) {
            try { OutfitFeedbackRules.normalize(OutfitFeedback(notes=n)); fail("Invalid notes accepted") }
            catch(e:WardrobeFailure) { assertEquals(WardrobeIssue.INVALID_FIELD,e.issue) }
        }
    }
    @Test fun compositionAndFeedbackStalenessAreIndependent() {
        val old=OutfitEntity("owner","a","Look",rating=3,notes="old")
        val rated=old.copy(rating=5,notes="new",serverRevision=2)
        assertTrue(OutfitFeedbackRules.sameComposition(rated,old))
        assertFalse(OutfitFeedbackRules.same(rated,old))
        assertFalse(OutfitFeedbackRules.sameComposition(rated.copy(title="Changed"),old))
        assertTrue(OutfitFeedbackRules.same(old.copy(title="Changed",serverRevision=3),old))
        assertFalse(OutfitFeedbackRules.same(old.copy(userId="other"),old))
    }
    @Test fun librarySearchSortAndHighRatingFilter() {
        val a=OutfitEntity("owner","a","A",rating=4,notes="University comfortable")
        val b=OutfitEntity("owner","b","B",rating=5,notes="University formal")
        val c=OutfitEntity("owner","c","C",rating=null)
        val d=OutfitEntity("owner","d","D",rating=2,notes="University")
        val e=b.copy(id="e",userId="other")
        val f=b.copy(id="f",deletedAt="deleted")
        fun cards(query:String="",high:Boolean=false)=OutfitLibraryRules.cards("owner",listOf(a,b,c,d,e,f),emptyList(),emptyList(),query,OutfitLibrarySort.HIGHEST_RATING,high).map { it.snapshot.outfit.id }
        assertEquals(listOf("b","a","d","c"),cards())
        assertEquals(listOf("b","a"),cards(high=true))
        assertEquals(listOf("a"),cards("UNIVERSITY comfortable",true))
        assertEquals(listOf("b","a","d"),cards("university"))
    }
}
