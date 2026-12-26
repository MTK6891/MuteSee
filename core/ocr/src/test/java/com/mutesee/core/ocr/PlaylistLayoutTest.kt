package com.mutesee.core.ocr

import org.junit.Assert.*
import org.junit.Test

class PlaylistLayoutTest {
    private class Raster(override val width: Int = 600, override val height: Int = 1200) : PixelSource {
        val pixels = IntArray(width * height) { 0xff111111.toInt() }
        override fun get(x: Int, y: Int, w: Int, h: Int, dest: IntArray) {
            require(x >= 0 && y >= 0 && x + w <= width && y + h <= height)
            repeat(h) { row ->
                val start = (y + row) * width + x
                pixels.copyInto(dest, row * w, start, start + w)
            }
        }
        fun rect(x: Int, y: Int, w: Int, h: Int, color: Int = -1) {
            repeat(h) { row -> pixels.fill(color, (y + row) * width + x, (y + row) * width + x + w) }
        }
    }

    @Test fun flatScreensAndThumbnailsDoNotSelectPlaylistReader() {
        assertTrue(PlaylistLayout.rows(Raster()).isEmpty())
        assertTrue(PlaylistLayout.rows(Raster(320)).isEmpty())
    }

    @Test fun regularTextWithoutArtOrMusicControlsIsNotEnough() {
        val src = Raster()
        repeat(7) { row ->
            src.rect(120, 150 + 100 * row, 150, 22)
            src.rect(120, 181 + 100 * row, 100, 16)
        }
        val rows = PlaylistLayout.rows(src)
        assertEquals(7, rows.size)
        assertFalse(PlaylistRead.supported(src, rows, rows.map { it.credit }))
    }

    @Test fun skipQualityBadgeAndAlbumWithSpacedDash() {
        val src = Raster()
        src.rect(120, 180, 23, 18, 0xffffb900.toInt())
        src.rect(151, 180, 55, 18)
        src.rect(214, 188, 9, 2)
        src.rect(230, 180, 84, 18)
        assertEquals(Ink(151, 180, 206, 198, true),
            PlaylistRead.artistBox(src, Ink(120, 180, 314, 198, true)))
    }

    @Test fun retainInternalHyphens() {
        val src = Raster()
        src.rect(120, 180, 46, 18)
        src.rect(168, 188, 7, 2)
        src.rect(177, 180, 46, 18)
        val box = Ink(120, 180, 223, 198, true)
        assertEquals(box, PlaylistRead.artistBox(src, box))
    }
}
