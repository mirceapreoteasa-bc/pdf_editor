package org.pdfeditor.core

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows

class PageRangesTest {
    @Test
    fun pageLists() {
        assertEquals(listOf(0, 1, 2, 4), PageRanges.parse("1-3, 5", 6))
        assertEquals(listOf(4, 5), PageRanges.parse("5-", 6))
        assertEquals(listOf(2, 1, 0), PageRanges.parse("3-1", 6))
        assertEquals((0 until 6).toList(), PageRanges.parse("all", 6))
        assertEquals((0 until 6).toList(), PageRanges.parse("", 6))
        assertThrows<IllegalArgumentException> { PageRanges.parse("7", 6) }
        assertThrows<IllegalArgumentException> { PageRanges.parse("two", 6) }
    }
}
