package com.kozy.kuro.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateVersionTest {

    @Test
    fun normalizeStripsPrefixAndSuffixes() {
        assertEquals("1.2.3", UpdateVersion.normalize("v1.2.3"))
        assertEquals("1.2.3", UpdateVersion.normalize("V1.2.3"))
        assertEquals("1.2.3", UpdateVersion.normalize(" 1.2.3 "))
        assertEquals("1.2.3", UpdateVersion.normalize("v1.2.3-beta.1"))
        assertEquals("1.2.3", UpdateVersion.normalize("v1.2.3+build5"))
        assertEquals("", UpdateVersion.normalize(null))
    }

    @Test
    fun parseHandlesShortAndOddVersions() {
        assertEquals(listOf(1, 2, 3), UpdateVersion.parse("v1.2.3"))
        assertEquals(listOf(2), UpdateVersion.parse("2"))
        assertEquals(listOf(1, 3), UpdateVersion.parse("1.3"))
        assertEquals(emptyList<Int>(), UpdateVersion.parse(""))
        assertEquals(listOf(1, 0, 0), UpdateVersion.parse("1.x.0"))
    }

    @Test
    fun newerVersionsAreDetected() {
        assertTrue(UpdateVersion.isNewer("1.0.1", "1.0.0"))
        assertTrue(UpdateVersion.isNewer("1.1.0", "1.0.9"))
        assertTrue(UpdateVersion.isNewer("2.0.0", "1.99.99"))
        assertTrue(UpdateVersion.isNewer("v1.2.0", "1.1.9"))
        assertTrue(UpdateVersion.isNewer("1.2.1", "1.2"))
        assertTrue(UpdateVersion.isNewer("1.2.0", "1.1.9"))
    }

    @Test
    fun sameOrOlderVersionsAreNotNewer() {
        assertFalse(UpdateVersion.isNewer("1.0.0", "1.0.0"))
        assertFalse(UpdateVersion.isNewer("v1.0.0", "1.0.0"))
        assertFalse(UpdateVersion.isNewer("1.0.0", "1.0.1"))
        assertFalse(UpdateVersion.isNewer("1.2", "1.2.0"))
        assertFalse(UpdateVersion.isNewer("1.2.0", "1.2"))
        assertFalse(UpdateVersion.isNewer("", "1.0.0"))
        assertFalse(UpdateVersion.isNewer(null, "1.0.0"))
    }
}
