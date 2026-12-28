package com.arvqa.novelreader.library

import org.junit.Assert.assertEquals
import org.junit.Test

class SelectionTest {
    @Test
    fun aTapSelectsAndASecondTapTakesItBack() {
        val one = null.toggled(1L)
        assertEquals(setOf(1L), one)
        assertEquals(setOf(1L, 2L), one.toggled(2L))
        // Still selecting, with nothing selected.
        assertEquals(emptySet<Long>(), one.toggled(1L))
    }
}
