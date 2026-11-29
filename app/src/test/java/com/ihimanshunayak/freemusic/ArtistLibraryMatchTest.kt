package com.ihimanshunayak.freemusic

import com.ihimanshunayak.freemusic.data.model.Song
import com.ihimanshunayak.freemusic.data.model.isByArtist
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ArtistLibraryMatchTest {
    private fun song(artist: String, artistId: String?) = Song(
        videoId = "track", title = "Track", artist = artist,
        thumbnailUrl = null, artistId = artistId,
    )

    @Test
    fun `browse id wins over a duplicate display name`() {
        assertTrue(song("Renamed Artist", "UC-artist").isByArtist("UC-artist", "Old Name"))
        assertFalse(song("Same Name", "UC-other").isByArtist("UC-artist", "Same Name"))
    }

    @Test
    fun `local tracks without browse ids match the artist name`() {
        assertTrue(song("  Artist Name  ", null).isByArtist("UC-artist", "artist name"))
        assertFalse(song("Another Artist", null).isByArtist("UC-artist", "Artist Name"))
    }

    @Test
    fun `co-artist credit matches when only first artist has a browse id`() {
        assertTrue(song("First Artist, Second Artist", "UC-first")
            .isByArtist("UC-second", "Second Artist"))
        assertFalse(song("First Artist, Second Artist", "UC-first")
            .isByArtist("UC-other", "Second"))
    }
}
