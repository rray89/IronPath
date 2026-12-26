package com.example.ironpath.ui.components

import org.junit.Assert.assertEquals
import org.junit.Test

class WeightTextTest {
    @Test
    fun `only a zero fraction is dropped`() {
        assertEquals("0", weightNumberText(0.0))
        assertEquals("100", weightNumberText(100.0))
        assertEquals("62.5", weightNumberText(62.5))
        assertEquals("1.25", weightNumberText(1.25))
    }
}
