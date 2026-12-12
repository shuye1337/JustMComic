package com.justmcomic.jm

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class JmImageDecoderTest {

    @Test
    fun `calculateSplitCount handles thresholds and gif`() {
        // aid < scrambleId -> 0
        assertEquals(0, JmImageDecoder.calculateSplitCount(220980, 100000, "00001"))

        // scrambleId <= aid < 268850 -> 10
        assertEquals(10, JmImageDecoder.calculateSplitCount(220980, 250000, "00001"))

        // 268850 <= aid < 421926 -> mod 10 * 2 + 2
        val numMid = JmImageDecoder.calculateSplitCount(220980, 350000, "00001")
        assertTrue(numMid in 2..20 && numMid % 2 == 0)
        val expectedMidHashLast = JmCrypto.md5Hex("35000000001").last().code
        assertEquals((expectedMidHashLast % 10) * 2 + 2, numMid)

        // aid >= 421926 -> mod 8 * 2 + 2
        val numNew = JmImageDecoder.calculateSplitCount(220980, 450000, "00001")
        assertTrue(numNew in 2..16 && numNew % 2 == 0)
        val expectedNewHashLast = JmCrypto.md5Hex("45000000001").last().code
        assertEquals((expectedNewHashLast % 8) * 2 + 2, numNew)

        // URL with query & gif
        val plainUrl = "https://cdn.example.com/media/photos/450000/00001.webp"
        val queryUrl = "$plainUrl?v=1700000000"
        assertEquals(
            JmImageDecoder.calculateSplitCountByUrl(220980, plainUrl),
            JmImageDecoder.calculateSplitCountByUrl(220980, queryUrl),
        )
        assertEquals(
            0,
            JmImageDecoder.calculateSplitCountByUrl(220980, "https://cdn.example.com/media/photos/450000/00002.GIF?v=1"),
        )
    }

    @Test
    fun `computeStripSlices partitions height completely from bottom to top`() {
        val height = 37
        val num = 6 // 37 % 6 = 1 remainder
        val slices = JmImageDecoder.computeStripSlices(height, num)
        assertEquals(num, slices.size)

        // Verify source and destination intervals cover 0 until 37 without gaps or overlaps
        val srcCovered = BooleanArray(height)
        val dstCovered = BooleanArray(height)
        for (slice in slices) {
            for (y in slice.srcY until (slice.srcY + slice.height)) {
                srcCovered[y] = true
            }
            for (y in slice.dstY until (slice.dstY + slice.height)) {
                dstCovered[y] = true
            }
        }
        assertTrue(srcCovered.all { it })
        assertTrue(dstCovered.all { it })

        // First slice (i=0) takes bottom-most slice (including remainder) and places at dstY=0
        assertEquals(0, slices[0].dstY)
        assertEquals(7, slices[0].height) // floor(37/6) + 1 = 7
        assertEquals(30, slices[0].srcY) // 37 - 6*1 - 1 = 30
    }
}
