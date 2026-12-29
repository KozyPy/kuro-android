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
        assertEquals("00:00", Format.time(-5000L))
        assertEquals("01:05", Format.time(65_000L))
        assertEquals("59:59", Format.time(3_599_000L))
        assertEquals("1:01:01", Format.time(3_661_000L))
        assertEquals("2:00:00", Format.time(7_200_000L))
    }

    @Test
    fun scoreHandlesMissingAndRounds() {
        assertEquals("", Format.score(null))
        assertEquals("", Format.score(0.0))
        assertEquals("", Format.score(-1.0))
        assertEquals("8.4", Format.score(8.42))
        assertEquals("9.0", Format.score(9.0))
        assertEquals("10.0", Format.score(10.0))
    }

    @Test
    fun speedFormatsWholeAndFractionalValues() {
        assertEquals("1x", Format.speed(1.0f))
        assertEquals("2x", Format.speed(2.0f))
        assertEquals("1.5x", Format.speed(1.5f))
        assertEquals("0.75x", Format.speed(0.75f))
    }

    @Test
    fun statusLabelsAreHumanReadable() {
        assertEquals("Finished", Format.statusLabel("FINISHED"))
        assertEquals("Airing", Format.statusLabel("RELEASING"))
        assertEquals("Airing", Format.statusLabel("currently_airing"))
        assertEquals("Upcoming", Format.statusLabel("NOT_YET_RELEASED"))
        assertEquals("Hiatus", Format.statusLabel("HIATUS"))
        assertEquals("Cancelled", Format.statusLabel("CANCELLED"))
        assertEquals("", Format.statusLabel(null))
        assertEquals("Unknown", Format.statusLabel("unknown"))
    }

    @Test
    fun titleCaseNormalisesSeparators() {
        assertEquals("", Format.titleCase(null))
        assertEquals("", Format.titleCase("   "))
        assertEquals("Hindi", Format.titleCase("hindi"))
        assertEquals("English", Format.titleCase("  ENGLISH "))
        assertEquals("Slice Of Life", Format.titleCase("SLICE_OF_LIFE"))
        assertEquals("Sci Fi", Format.titleCase("sci   fi"))
    }

    @Test
    fun metaSkipsMissingParts() {
        assertEquals("", Format.meta(null, null, null))
        assertEquals("TV · 2024 · 12 eps", Format.meta("TV", 2024, 12))
        assertEquals("Movie", Format.meta("Movie", 0, null))
        assertEquals("2021 · 1 eps", Format.meta(" ", 2021, 1))
    }

    @Test
    fun fileNameKeepsSafeCharacters() {
        assertEquals("My Hero_ Academia _ S2", Format.fileName("My Hero: Academia / S2"))
        assertEquals("Episode_1", Format.fileName("  Episode?1  "))
    }

    @Test
    fun audioModeMapsSubAndDubs() {
        assertTrue(AudioMode.isSub(null))
        assertTrue(AudioMode.isSub(""))
        assertTrue(AudioMode.isSub(AudioMode.SUB))
        assertFalse(AudioMode.isSub("dub:hindi"))

        assertEquals("dub:hindi", AudioMode.dubKey("Hindi"))
        assertEquals("dub:english", AudioMode.dubKey("ENGLISH"))

        assertEquals("japanese", AudioMode.langOf(null))
        assertEquals("japanese", AudioMode.langOf("sub"))
        assertEquals("hindi", AudioMode.langOf("dub:hindi"))
        assertEquals("english", AudioMode.langOf("dub:"))

        assertEquals("sub", AudioMode.audioParam("sub"))
        assertEquals("dub", AudioMode.audioParam("dub:tamil"))

        assertEquals("SUB", AudioMode.label("sub"))
        assertEquals("English DUB", AudioMode.label("dub:english"))
        assertEquals("Hindi DUB", AudioMode.label("dub:hindi"))

        assertEquals("SUB", AudioMode.shortLabel(null))
        assertEquals("ENG DUB", AudioMode.shortLabel("dub:english"))
        assertEquals("HINDI", AudioMode.shortLabel("dub:hindi"))
        assertEquals("TAMIL", AudioMode.shortLabel("dub:tamil"))
        assertEquals("KOREAN", AudioMode.shortLabel("dub:korean"))
    }
}
