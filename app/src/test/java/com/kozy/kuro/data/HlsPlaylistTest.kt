package com.kozy.kuro.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HlsPlaylistTest {

    private val base = "https://cdn.example/video/master.m3u8"

    private val master = """
        #EXTM3U
        #EXT-X-VERSION:3
        #EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID="audio",LANGUAGE="hin",NAME="Hindi",DEFAULT=YES,AUTOSELECT=YES,URI="https://cdn.example/video/audio/hin.m3u8"
        #EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID="audio",LANGUAGE="eng",NAME="English",DEFAULT=NO,URI="https://other.example/eng.m3u8"
        #EXT-X-MEDIA:TYPE=SUBTITLES,GROUP-ID="subs",NAME="English",URI="subs/en.m3u8"
        #EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID="audio",LANGUAGE="tam",NAME="Tamil",URI=""
        #EXT-X-STREAM-INF:BANDWIDTH=800000,RESOLUTION=426x240,CODECS="avc1.4d401e,mp4a.40.2",AUDIO="audio"
        240p/index.m3u8
        #EXT-X-STREAM-INF:BANDWIDTH=5000000,RESOLUTION=1920x1080,CODECS="avc1.640028,mp4a.40.2",AUDIO="audio"
        1080p/index.m3u8
    """.trimIndent()

    @Test
    fun parsesVariantsWithAudioGroupAndResolution() {
        val variants = DownloadManager.parseVariants(master, base)
        assertEquals(2, variants.size)
        assertEquals("https://cdn.example/video/240p/index.m3u8", variants[0].url)
        assertEquals(240, variants[0].height)
        assertEquals(800000L, variants[0].bandwidth)
        assertEquals("audio", variants[0].audioGroup)
        assertEquals("https://cdn.example/video/1080p/index.m3u8", variants[1].url)
        assertEquals(1080, variants[1].height)
    }

    @Test
    fun selectsHighestResolutionVariant() {
        val best = DownloadManager.selectBestVariant(master, base)
        assertNotNull(best)
        assertEquals("https://cdn.example/video/1080p/index.m3u8", best!!.url)
    }

    @Test
    fun parsesOnlyAudioRenditionsWithUris() {
        val audios = DownloadManager.parseAudioRenditions(master, base)
        assertEquals(2, audios.size)
        assertEquals("audio", audios[0].groupId)
        assertEquals("https://cdn.example/video/audio/hin.m3u8", audios[0].uri)
        assertEquals("hin", audios[0].language)
        assertEquals("Hindi", audios[0].name)
        assertTrue(audios[0].default)
        assertEquals("https://other.example/eng.m3u8", audios[1].uri)
        assertEquals(false, audios[1].default)
    }

    @Test
    fun picksDefaultAudioRenditionForVariantsGroup() {
        val audio = DownloadManager.pickAudioRendition(master, base, "audio")
        assertNotNull(audio)
        assertEquals("Hindi", DownloadManager.parseAttributes(audio!!.rawLine.substringAfter(':'))["NAME"])
        assertTrue(audio.uri.endsWith("https://cdn.example/video/audio/hin.m3u8"))
        // Unknown group falls back to the default rendition instead of failing.
        val fallback = DownloadManager.pickAudioRendition(master, base, "missing-group")
        assertEquals(audio.uri, fallback?.uri)
    }

    @Test
    fun picksRequestedLanguageAudioRendition() {
        val multi = """
            #EXTM3U
            #EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID="audio",LANGUAGE="hin",NAME="Hindi",DEFAULT=YES,URI="https://cdn.example/video/audio/hin.m3u8"
            #EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID="audio",LANGUAGE="tam",NAME="Tamil",DEFAULT=NO,URI="https://cdn.example/video/audio/tam.m3u8"
            #EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID="audio",LANGUAGE="tel",NAME="Telugu",DEFAULT=NO,URI="https://cdn.example/video/audio/tel.m3u8"
            #EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID="audio",LANGUAGE="eng",NAME="English",DEFAULT=NO,URI="https://cdn.example/video/audio/eng.m3u8"
            #EXT-X-STREAM-INF:BANDWIDTH=1000000,RESOLUTION=1280x720,AUDIO="audio"
            720p/index.m3u8
        """.trimIndent()
        val hindi = DownloadManager.pickAudioRendition(multi, base, "audio", "hindi")
        assertEquals("https://cdn.example/video/audio/hin.m3u8", hindi?.uri)
        val tamil = DownloadManager.pickAudioRendition(multi, base, "audio", "tamil")
        assertEquals("https://cdn.example/video/audio/tam.m3u8", tamil?.uri)
        assertEquals("tam", tamil?.language)
        val telugu = DownloadManager.pickAudioRendition(multi, base, "audio", "telugu")
        assertEquals("https://cdn.example/video/audio/tel.m3u8", telugu?.uri)
        val english = DownloadManager.pickAudioRendition(multi, base, "audio", "dub:english")
        assertEquals("https://cdn.example/video/audio/eng.m3u8", english?.uri)
        // Unknown language falls back to the playlist default instead of failing.
        val fallback = DownloadManager.pickAudioRendition(multi, base, "audio", "klingon")
        assertEquals("https://cdn.example/video/audio/hin.m3u8", fallback?.uri)
    }

    @Test
    fun noAudioRenditionWhenMasterIsMuxed() {
        val muxed = """
            #EXTM3U
            #EXT-X-STREAM-INF:BANDWIDTH=900000,RESOLUTION=1280x720
            https://cdn.example/muxed/720p.m3u8
        """.trimIndent()
        assertTrue(DownloadManager.parseAudioRenditions(muxed, base).isEmpty())
        assertNull(DownloadManager.pickAudioRendition(muxed, base, ""))
        assertEquals(
            "https://cdn.example/muxed/720p.m3u8",
            DownloadManager.selectBestVariant(muxed, base)?.url,
        )
    }

    @Test
    fun localMasterRewritesAudioAndVideoPointers() {
        val best = DownloadManager.selectBestVariant(master, base)!!
        val audio = DownloadManager.pickAudioRendition(master, base, best.audioGroup)!!
        val local = DownloadManager.localMasterPlaylist(master, base, best.url, audio)
        val lines = local.trim().lines()
        assertEquals("#EXTM3U", lines[0])
        assertEquals("#EXT-X-VERSION:3", lines[1])
        assertTrue(lines[2].startsWith("#EXT-X-MEDIA:TYPE=AUDIO"))
        assertTrue(lines[2].contains("URI=\"audio/index.m3u8\""))
        assertTrue(lines[2].contains("GROUP-ID=\"audio\""))
        assertTrue(lines[2].contains("DEFAULT=YES"))
        assertTrue(lines[3].startsWith("#EXT-X-STREAM-INF:"))
        assertTrue(lines[3].contains("RESOLUTION=1920x1080"))
        assertTrue(lines[3].contains("AUDIO=\"audio\""))
        assertEquals("video/index.m3u8", lines[4])
    }

    @Test
    fun resolveUrlHandlesRelativeParentAndAbsoluteReferences() {
        val dir = "https://cdn.example/a/b/index.m3u8"
        assertEquals("https://cdn.example/a/seg.ts", DownloadManager.resolveUrl(dir, "../seg.ts"))
        assertEquals("https://cdn.example/a/b/seg.ts", DownloadManager.resolveUrl(dir, "seg.ts"))
        assertEquals("https://abs.example/x.ts", DownloadManager.resolveUrl(dir, "https://abs.example/x.ts"))
    }

    @Test
    fun parseAttributesHandlesQuotedAndUnquotedValues() {
        val attrs = DownloadManager.parseAttributes(
            "TYPE=AUDIO,GROUP-ID=\"audio\",DEFAULT=YES,URI=\"audio/hin.m3u8?x=1,2\"",
        )
        assertEquals("AUDIO", attrs["TYPE"])
        assertEquals("audio", attrs["GROUP-ID"])
        assertEquals("YES", attrs["DEFAULT"])
        assertEquals("audio/hin.m3u8?x=1,2", attrs["URI"])
    }

    @Test
    fun parsesContentRangeHeadersForResumedDownloads() {
        assertEquals(0L to 902545140L, DownloadManager.parseContentRange("bytes 0-1023/902545140"))
        assertEquals(1024L to 902545140L, DownloadManager.parseContentRange("bytes 1024-2047/902545140"))
        assertEquals(-1L to 902545140L, DownloadManager.parseContentRange("bytes */902545140"))
        assertEquals(512L to -1L, DownloadManager.parseContentRange("bytes 512-1023/*"))
        assertNull(DownloadManager.parseContentRange(null))
        assertNull(DownloadManager.parseContentRange("items 0-1/2"))
    }
}
