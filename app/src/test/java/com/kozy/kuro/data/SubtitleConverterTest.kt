package com.kozy.kuro.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SubtitleConverterTest {

    private val ass = """
        [Script Info]
        ScriptType: v4.00+

        [V4+ Styles]
        Format: Name, Fontname, Fontsize
        Style: Default,Arial,20

        [Events]
        Format: Layer, Start, End, Style, Name, MarginL, MarginR, MarginV, Effect, Text
        Dialogue: 0,0:00:01.50,0:00:03.25,Default,,0,0,0,,{\an8}Hello, world!
        Dialogue: 0,0:01:02.00,0:01:04.10,Default,,0,0,0,,Line one\NLine two
        Comment: 0,0:00:05.00,0:00:06.00,Default,,0,0,0,,Not shown
        Dialogue: 0,0:10:00.00,0:10:02.00,Default,,0,0,0,,{\i1}Italic{\i0} and {\pos(10,20)}moved
    """.trimIndent()

    @Test
    fun convertsAssDialogueToSrt() {
        val srt = SubtitleConverter.assToSrt(ass)
        assertNotNull(srt)
        val expected = """
            1
            00:00:01,500 --> 00:00:03,250
            Hello, world!

            2
            00:01:02,000 --> 00:01:04,100
            Line one
            Line two

            3
            00:10:00,000 --> 00:10:02,000
            Italic and moved
        """.trimIndent()
        assertEquals(expected, srt!!.trim())
    }

    @Test
    fun handlesSsaMarkedPrefixAndShortFractions() {
        val ssa = """
            [Events]
            Format: Marked, Start, End, Style, Name, MarginL, MarginR, MarginV, Effect, Text
            Dialogue: Marked=0,0:00:01.5,0:00:02.75,Default,,0,0,0,,Short fractions
            Dialogue: Marked=0,0:00:03.0,0:00:04.00,Default,,0,0,0,,{\b1}Bold{\b0}
        """.trimIndent()
        val srt = SubtitleConverter.assToSrt(ssa)!!
        assertTrue(srt.contains("00:00:01,500 --> 00:00:02,750"))
        assertTrue(srt.contains("Short fractions"))
        assertTrue(srt.contains("Bold"))
        assertFalse(srt.contains("\\b1"))
    }

    @Test
    fun returnsNullWhenNoDialogue() {
        val empty = "[Script Info]\nTitle: Test\n[Events]\nFormat: Layer, Start, End, Text\n"
        assertNull(SubtitleConverter.assToSrt(empty))
        assertNull(SubtitleConverter.assToSrt(""))
    }

    @Test
    fun mapsProviderLanguageNamesToShortCodes() {
        assertEquals("en", SubtitleConverter.languageCode("english"))
        assertEquals("en", SubtitleConverter.languageCode("English (English [USBD] (OCR))"))
        assertEquals("hi", SubtitleConverter.languageCode("hindi"))
        assertEquals("pt", SubtitleConverter.languageCode("Portuguese"))
        assertEquals("es", SubtitleConverter.languageCode("spanish"))
        assertEquals("ja", SubtitleConverter.languageCode("japanese"))
        assertEquals("hin", SubtitleConverter.languageCode("hin"))
        assertEquals("en", SubtitleConverter.languageCode(""))
        assertEquals("en", SubtitleConverter.languageCode(null))
    }

    @Test
    fun detectsAssAndPlainSubtitleFormats() {
        assertTrue(SubtitleConverter.looksLikeAss("[Script Info]\nScriptType: v4.00+"))
        assertTrue(SubtitleConverter.looksLikeAss("[Events]\nDialogue: ..."))
        assertFalse(SubtitleConverter.looksLikeAss("1\n00:00:01,000 --> 00:00:02,000\nHi"))

        assertTrue(SubtitleConverter.isSrtOrVtt("WEBVTT\n\n00:01.000 --> 00:02.000\nHi"))
        assertTrue(SubtitleConverter.isSrtOrVtt("\uFEFF1\n00:00:01,000 --> 00:00:02,000\nHi"))
        assertFalse(SubtitleConverter.isSrtOrVtt("[Script Info]"))
    }
}
