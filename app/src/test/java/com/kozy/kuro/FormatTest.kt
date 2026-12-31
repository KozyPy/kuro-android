package com.kozy.kuro

import com.kozy.kuro.data.AudioMode
import com.kozy.kuro.util.Format
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FormatTest {

    @Test
    fun timeFormatsMinutesAndHours() {
        assertEquals("00:00", Format.time(0L))
        assertEquals("01:05", Format.time(65_000L))
        assertEquals("1:01:01", Format.time(3_661_000L))
    }

    @Test
    fun scoreHandlesMissingAndRounds() {
        assertEquals("", Format.score(null))
        assertEquals("", Format.score(0.0))
        assertEquals("8.4", Format.score(8.42))
        assertEquals("9.0", Format.score(9.0))
    }

    @Test
    fun speedFormatsWholeAndFractionalValues() {
        assertEquals("1x", Format.speed(1.0f))
        assertEquals("2x", Format.speed(2.0f))
        assertEquals("1.5x", Format.speed(1.5f))
    }

    @Test
    fun statusLabelsAreHumanReadable() {
        assertEquals("Finished", Format.statusLabel("FINISHED"))
        assertEquals("Airing", Format.statusLabel("RELEASING"))
        assertEquals("Upcoming", Format.statusLabel("NOT_YET_RELEASED"))
        assertEquals("Hiatus", Format.statusLabel("HIATUS"))
        assertEquals("Cancelled", Format.statusLabel("CANCELLED"))
    }

    @Test
    fun titleCaseNormalisesSeparators() {
        assertEquals("", Format.titleCase(null))
        assertEquals("Hindi", Format.titleCase("hindi"))
        assertEquals("Slice Of Life", Format.titleCase("SLICE_OF_LIFE"))
    }

    @Test
    fun metaSkipsMissingParts() {
        assertEquals("", Format.meta(null, null, null))
        assertEquals("TV · 2024 · 12 eps", Format.meta("TV", 2024, 12))
    }

    @Test
    fun fileNameKeepsSafeCharacters() {
        assertEquals("My Hero_ Academia _ S2", Format.fileName("My Hero: Academia / S2"))
    }

    @Test
    fun audioModeMapsSubAndDubs() {
        assertTrue(AudioMode.isSub(null))
        assertTrue(AudioMode.isSub(AudioMode.SUB))
        assertFalse(AudioMode.isSub("dub:hindi"))
        assertEquals("dub:hindi", AudioMode.dubKey("Hindi"))
        assertEquals("japanese", AudioMode.langOf(null))
        assertEquals("sub", AudioMode.audioParam("sub"))
        assertEquals("SUB", AudioMode.label("sub"))
        assertEquals("English DUB", AudioMode.label("dub:english"))
        assertEquals("japanese", AudioMode.languageOfKey("sub"))
        assertEquals("tamil", AudioMode.languageOfKey("dub:Tamil"))
        assertEquals("hindi", AudioMode.normalizeLanguage("hin"))
        assertEquals("tamil", AudioMode.normalizeLanguage("tam"))
        assertEquals("telugu", AudioMode.normalizeLanguage("tel"))
        assertEquals("hi", AudioMode.isoCode("hindi"))
        assertEquals("ta", AudioMode.isoCode("Tamil"))
        assertTrue(AudioMode.matchesLanguage("hin", "hindi"))
        assertTrue(AudioMode.matchesLanguage("English", "eng"))
        assertFalse(AudioMode.matchesLanguage("hin", "tamil"))
    }
}
