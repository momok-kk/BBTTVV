package com.bbttvv.app.core.player

import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.io.IOException
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class BoundedRangeReaderTest {
    private val data = ByteArray(10_000) { (it % 251).toByte() }

    /** 模拟只接受闭区间 Range 的 CDN：记录每个窗口请求，按请求区间返回数据。 */
    private inner class FakeCdn(
        private val reportTotal: Boolean = true,
        private val failAtPosition: Long? = null,
    ) {
        val windows = mutableListOf<Pair<Long, Long>>()
        var closeCount = 0
        private var cursor = 0
        private var windowEnd = 0

        fun reader(windowBytes: Long) = BoundedRangeReader(
            windowBytes = windowBytes,
            openWindow = { position, length ->
                windows += position to length
                if (failAtPosition != null && position >= failAtPosition) throw IOException("HTTP 567")
                cursor = position.toInt()
                windowEnd = minOf(position + length, data.size.toLong()).toInt()
                if (reportTotal) data.size.toLong() else null
            },
            readWindow = { buffer, offset, length ->
                if (cursor >= windowEnd) {
                    BoundedRangeReader.END_OF_INPUT
                } else {
                    val count = minOf(length, windowEnd - cursor)
                    System.arraycopy(data, cursor, buffer, offset, count)
                    cursor += count
                    count
                }
            },
            closeWindow = { closeCount++ },
        )
    }

    @Test
    fun unboundedOpenUsesClosedWindowsAndReadsWholeFile() {
        val cdn = FakeCdn()
        val reader = cdn.reader(windowBytes = 3_000)

        assertEquals(data.size.toLong(), reader.open(0L, BoundedRangeReader.LENGTH_UNSET))
        assertArrayEquals(data, readAll(reader))
        assertEquals(listOf(0L to 3_000L, 3_000L to 3_000L, 6_000L to 3_000L, 9_000L to 1_000L), cdn.windows)
    }

    @Test
    fun everyWindowIsBoundedByWindowSize() {
        val cdn = FakeCdn()
        val reader = cdn.reader(windowBytes = 1_024)

        reader.open(0L, BoundedRangeReader.LENGTH_UNSET)
        readAll(reader)

        assertTrue(cdn.windows.all { (_, length) -> length in 1..1_024 })
    }

    @Test
    fun seekOpenStartsAtPositionAndReturnsRemainingLength() {
        val cdn = FakeCdn()
        val reader = cdn.reader(windowBytes = 4_000)

        assertEquals(7_500L, reader.open(2_500L, BoundedRangeReader.LENGTH_UNSET))
        assertArrayEquals(data.copyOfRange(2_500, data.size), readAll(reader))
        assertEquals(2_500L to 4_000L, cdn.windows.first())
    }

    @Test
    fun boundedLengthLongerThanWindowStopsAtRequestedEnd() {
        val cdn = FakeCdn()
        val reader = cdn.reader(windowBytes = 1_000)

        assertEquals(2_500L, reader.open(1_000L, 2_500L))
        assertArrayEquals(data.copyOfRange(1_000, 3_500), readAll(reader))
        assertEquals(listOf(1_000L to 1_000L, 2_000L to 1_000L, 3_000L to 500L), cdn.windows)
    }

    @Test
    fun boundedReadPastFileEndStopsWithoutOpeningAnEmptyWindow() {
        val cdn = FakeCdn()
        val reader = cdn.reader(windowBytes = 1_024)
        assertEquals(2_048L, reader.open(9_500L, 2_048L))
        assertArrayEquals(data.copyOfRange(9_500, 10_000), readAll(reader))
        assertEquals(listOf(9_500L to 1_024L), cdn.windows)
    }

    @Test
    fun laterWindowCanReportFileEndOnAnExactBoundary() {
        var cursor = 0L
        var windowEnd = 0L
        val windows = mutableListOf<Long>()
        val reader = BoundedRangeReader(
            windowBytes = 5_000,
            openWindow = { position, length ->
                windows += position
                cursor = position
                windowEnd = position + length
                data.size.toLong().takeIf { position > 0L }
            },
            readWindow = { buffer, offset, length ->
                val count = minOf(length.toLong(), windowEnd - cursor).toInt()
                if (count == 0) {
                    BoundedRangeReader.END_OF_INPUT
                } else {
                    System.arraycopy(data, cursor.toInt(), buffer, offset, count)
                    cursor += count
                    count
                }
            },
            closeWindow = {},
        )

        assertEquals(BoundedRangeReader.LENGTH_UNSET, reader.open(0L, BoundedRangeReader.LENGTH_UNSET))
        assertArrayEquals(data, readAll(reader))
        assertEquals(listOf(0L, 5_000L), windows)
    }

    @Test
    fun unknownTotalStopsWhenWindowComesBackShort() {
        val cdn = FakeCdn(reportTotal = false)
        val reader = cdn.reader(windowBytes = 4_000)

        assertEquals(BoundedRangeReader.LENGTH_UNSET, reader.open(0L, BoundedRangeReader.LENGTH_UNSET))
        assertArrayEquals(data, readAll(reader))
        assertEquals(listOf(0L to 4_000L, 4_000L to 4_000L, 8_000L to 4_000L), cdn.windows)
    }

    @Test
    fun windowFailurePropagatesAndCloseReleasesUpstream() {
        val cdn = FakeCdn(failAtPosition = 3_000L)
        val reader = cdn.reader(windowBytes = 3_000)
        reader.open(0L, BoundedRangeReader.LENGTH_UNSET)

        try {
            readAll(reader)
            fail("expected window failure")
        } catch (error: IOException) {
            assertEquals("HTTP 567", error.message)
        }
        reader.close()
        // 第一个窗口读完后关闭一次，失败窗口在 close() 时再关闭一次。
        assertEquals(2, cdn.closeCount)
    }

    @Test
    fun knownEndButEmptyWindowFailsInsteadOfLooping() {
        val reader = BoundedRangeReader(
            windowBytes = 1_000,
            openWindow = { _, _ -> 5_000L },
            readWindow = { _, _, _ -> BoundedRangeReader.END_OF_INPUT },
            closeWindow = {},
        )
        reader.open(0L, BoundedRangeReader.LENGTH_UNSET)

        try {
            reader.read(ByteArray(16), 0, 16)
            fail("expected EOFException")
        } catch (_: EOFException) {
        }
    }

    @Test
    fun parsesContentRangeTotalCaseInsensitively() {
        assertEquals(48_610_511L, parseContentRangeTotal(mapOf("content-range" to listOf("bytes 0-1023/48610511"))))
        assertEquals(10L, parseContentRangeTotal(mapOf("Content-Range" to listOf("bytes 0-9/10"))))
        assertNull(parseContentRangeTotal(mapOf("Content-Range" to listOf("bytes 0-9/*"))))
        assertNull(parseContentRangeTotal(emptyMap()))
    }

    private fun readAll(reader: BoundedRangeReader): ByteArray {
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(777)
        while (true) {
            val read = reader.read(buffer, 0, buffer.size)
            if (read == BoundedRangeReader.END_OF_INPUT) break
            output.write(buffer, 0, read)
        }
        return output.toByteArray()
    }
}
