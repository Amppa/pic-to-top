package com.pictotop.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MediaRepositoryTempNameTest {

    @Test
    fun buildTempDisplayName_preservesStandardExtension() {
        val result = MediaRepository.buildTempDisplayName("meme.png", 1700000000000L)
        assertEquals("meme_pictotop_tmp_1700000000000.png", result)
    }

    @Test
    fun buildTempDisplayName_preservesLastExtensionWithMultipleDots() {
        val result = MediaRepository.buildTempDisplayName("funny.cat.v2.webp", 12345L)
        assertEquals("funny.cat.v2_pictotop_tmp_12345.webp", result)
    }

    @Test
    fun buildTempDisplayName_handlesNameWithoutExtension() {
        val result = MediaRepository.buildTempDisplayName("meme_without_ext", 999L)
        assertEquals("meme_without_ext_pictotop_tmp_999", result)
    }

    @Test
    fun buildTempDisplayName_handlesLeadingOrTrailingDot() {
        assertEquals(".hidden_pictotop_tmp_42", MediaRepository.buildTempDisplayName(".hidden", 42L))
        assertEquals("trailing._pictotop_tmp_42", MediaRepository.buildTempDisplayName("trailing.", 42L))
    }

    @Test
    fun isTimestampUpdated_returnsFalseWhenActualIsNullOrStale() {
        val expected = 1_797_300_000L
        assertFalse(MediaRepository.isTimestampUpdated(null, expected))
        assertFalse(MediaRepository.isTimestampUpdated(expected - 10L, expected))
        assertFalse(MediaRepository.isTimestampUpdated(expected - 3L, expected))
    }

    @Test
    fun isTimestampUpdated_returnsTrueWhenWithinToleranceOrNewer() {
        val expected = 1_797_300_000L
        assertTrue(MediaRepository.isTimestampUpdated(expected - 2L, expected))
        assertTrue(MediaRepository.isTimestampUpdated(expected, expected))
        assertTrue(MediaRepository.isTimestampUpdated(expected + 5L, expected))
    }
}
