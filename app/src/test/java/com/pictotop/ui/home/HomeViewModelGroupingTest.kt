package com.pictotop.ui.home

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeViewModelGroupingTest {

    private data class FakeMedia(val name: String, val dateModifiedSec: Long)

    @Test
    fun buildGridEntries_returnsEmptyListForEmptyInput() {
        val entries = buildGridEntries(emptyList(), lastRefreshedAt = 10_000_000L)
        assertTrue(entries.isEmpty())
    }

    @Test
    fun partitionByRecency_splitsItemsAroundThirtyMinuteThreshold() {
        val nowSec = 1_700_000_000L
        val nowMs = nowSec * 1000L
        val boundarySec = nowSec - RECENT_THRESHOLD_SECONDS

        val items = listOf(
            FakeMedia("newest.png", nowSec),
            FakeMedia("exact_boundary.png", boundarySec),
            FakeMedia("older.png", boundarySec - 1)
        )

        val (recent, older) = partitionByRecency(items, lastRefreshedAtMs = nowMs) { it.dateModifiedSec }

        assertEquals(listOf("newest.png", "exact_boundary.png"), recent.map { it.name })
        assertEquals(listOf("older.png"), older.map { it.name })
    }

    @Test
    fun partitionByRecency_handlesAllOlderItems() {
        val nowSec = 1_700_000_000L
        val items = listOf(FakeMedia("old.jpg", nowSec - RECENT_THRESHOLD_SECONDS - 600))

        val (recent, older) = partitionByRecency(items, lastRefreshedAtMs = nowSec * 1000L) { it.dateModifiedSec }

        assertTrue(recent.isEmpty())
        assertEquals(1, older.size)
        assertEquals("old.jpg", older.first().name)
    }

    @Test
    fun partitionByRecency_handlesEmptyInput() {
        val (recent, older) = partitionByRecency(emptyList<FakeMedia>(), lastRefreshedAtMs = 1_700_000_000_000L) {
            it.dateModifiedSec
        }
        assertTrue(recent.isEmpty())
        assertTrue(older.isEmpty())
    }

    @Test
    fun formatSectionHeader_appendsItemCount() {
        assertEquals("30 分鐘內 (3)", formatSectionHeader("30 分鐘內", 3))
        assertEquals("較早以前 (41)", formatSectionHeader("較早以前", 41))
    }
}
