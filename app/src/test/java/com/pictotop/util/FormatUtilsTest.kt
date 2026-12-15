package com.pictotop.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class FormatUtilsTest {

    @Test
    fun formatFileSize_returnsZeroBytesForNonPositiveValues() {
        assertEquals("0 B", FormatUtils.formatFileSize(0L))
        assertEquals("0 B", FormatUtils.formatFileSize(-512L))
    }

    @Test
    fun formatFileSize_formatsBytesKilobytesAndMegabytes() {
        assertEquals("512 B", FormatUtils.formatFileSize(512L))
        assertEquals("1.0 KB", FormatUtils.formatFileSize(1024L))
        assertEquals("1.5 KB", FormatUtils.formatFileSize(1536L))
        assertEquals("1.00 MB", FormatUtils.formatFileSize(1024L * 1024L))
        assertEquals("2.50 MB", FormatUtils.formatFileSize(2621440L))
    }

    @Test
    fun formatDateTime_returnsFallbackForNonPositiveTimestamp() {
        assertEquals("未設定", FormatUtils.formatDateTime(0L))
        assertEquals("N/A", FormatUtils.formatDateTime(-10L, fallback = "N/A"))
    }

    @Test
    fun formatDateTime_formatsValidEpochSeconds() {
        val epochSec = 1_700_000_000L
        val expected = SimpleDateFormat("yyyy/MM/dd HH:mm:ss", Locale.getDefault())
            .format(Date(epochSec * 1000L))
        val actual = FormatUtils.formatDateTime(epochSec)
        assertEquals(expected, actual)
        assertTrue(actual.matches(Regex("\\d{4}/\\d{2}/\\d{2} \\d{2}:\\d{2}:\\d{2}")))
    }
}
