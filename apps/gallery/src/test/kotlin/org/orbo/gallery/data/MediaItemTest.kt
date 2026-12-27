package org.orbo.gallery.data

import android.net.Uri
import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Locale

class MediaItemTest {
    private fun item(
        id: String,
        name: String,
        album: String,
        date: Long,
    ) = MediaItem(
        id = id,
        uri = Uri.EMPTY,
        name = name,
        album = album,
        dateTaken = date,
        mimeType = "image/png",
        size = 100,
    )

    private val day = 86_400_000L

    @Test
    fun sortMediaItems_newestFirstThenName() {
        val items = listOf(
            item("1", "a.png", "AlbumA", 1L),
            item("2", "b.png", "AlbumA", 3 * day),
            item("3", "c.png", "AlbumA", 3 * day),
        )
        assertEquals(listOf("2", "3", "1"), sortMediaItems(items).map { it.id })
    }

    @Test
    fun groupByMonth_newestMonthFirst() {
        // 2026-12-15 and 2026-11-20 UTC
        val dec = 1_796_352_000_000L
        val nov = 1_793_740_800_000L
        val sections = groupByMonth(
            listOf(
                item("1", "nov.png", "AlbumA", nov),
                item("2", "dec.png", "AlbumA", dec),
                item("3", "dec2.png", "AlbumA", dec),
            ),
            Locale.US,
        )
        assertEquals(2, sections.size)
        assertEquals("December 2026", sections[0].label)
        assertEquals(2, sections[0].items.size)
        assertEquals("November 2026", sections[1].label)
        assertEquals(1, sections[1].items.size)
    }

    @Test
    fun groupByAlbum_largestFirstThenName() {
        val albums = groupByAlbum(
            listOf(
                item("1", "a.png", "Zeta", 1L),
                item("2", "b.png", "Alpha", 2L),
                item("3", "c.png", "Alpha", 3L),
                item("4", "d.png", "Mid", 4L),
                item("5", "e.png", "Mid", 5L),
            ),
        )
        assertEquals(listOf("Alpha", "Mid", "Zeta"), albums.map { it.name })
        assertEquals(listOf("5", "4"), albums[1].items.map { it.id })
        assertEquals("e.png", albums[1].cover?.name)
    }
}
