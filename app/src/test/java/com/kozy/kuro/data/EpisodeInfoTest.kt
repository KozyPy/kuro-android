package com.kozy.kuro.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class EpisodeInfoTest {

    @Test
    fun usesEpisodeSpecificDescriptionWhenAvailable() {
        val ep = Episode(
            number = 3,
            title = "The Storm",
            aired = "2013-04-21T00:00:00.000Z",
            description = "A storm rolls in.",
        )
        val info = EpisodeInfo.build(ep, 3, "Example Anime", "General synopsis")
        assertEquals("EPISODE 3", info.eyebrow)
        assertEquals("The Storm", info.title)
        assertEquals("Aired Apr 21, 2013", info.meta)
        assertEquals("A storm rolls in.", info.description)
    }

    @Test
    fun fallsBackToSynopsisAndFlagsRecapFiller() {
        val ep = Episode(number = 2, aired = "2013-04-14T00:00:00.000Z", filler = true, recap = true)
        val info = EpisodeInfo.build(ep, 2, "Example Anime", "General synopsis")
        assertEquals("Episode 2", info.title)
        assertEquals("Aired Apr 14, 2013 · Recap · Filler", info.meta)
        assertEquals("General synopsis", info.description)
    }

    @Test
    fun fallsBackToGeneratedDescriptionWithoutSynopsis() {
        val info = EpisodeInfo.build(null, 5, "Example Anime", "")
        assertEquals("Episode 5", info.title)
        assertEquals("", info.meta)
        assertTrue(info.description.startsWith("Episode 5 of Example Anime."))
    }

    @Test
    fun invalidAirDateIsBlank() {
        assertEquals("", EpisodeInfo.formatAired("not a date"))
        assertEquals("", EpisodeInfo.formatAired(null))
        assertEquals("Mar 4, 2023", EpisodeInfo.formatAired("2023-03-04T00:00:00.000Z"))
    }
}
