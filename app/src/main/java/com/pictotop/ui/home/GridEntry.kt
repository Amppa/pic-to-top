package com.pictotop.ui.home

import androidx.compose.runtime.Immutable
import com.pictotop.domain.model.ImageItem

@Immutable
sealed class GridEntry {
    abstract val id: String

    data class Header(
        val title: String,
        val count: Int,
        override val id: String
    ) : GridEntry()

    data class Photo(
        val item: ImageItem,
        override val id: String = item.uriString
    ) : GridEntry()
}

internal fun <T> partitionByRecency(
    items: List<T>,
    lastRefreshedAtMs: Long,
    thresholdSeconds: Long = RECENT_THRESHOLD_SECONDS,
    dateModifiedSec: (T) -> Long
): Pair<List<T>, List<T>> {
    if (items.isEmpty()) return Pair(emptyList(), emptyList())
    val threshold = (lastRefreshedAtMs / 1000L) - thresholdSeconds
    val recent = items.filter { dateModifiedSec(it) >= threshold }
    val older = items.filter { dateModifiedSec(it) < threshold }
    return Pair(recent, older)
}

internal fun buildGridEntries(items: List<ImageItem>, lastRefreshedAt: Long): List<GridEntry> {
    if (items.isEmpty()) return emptyList()
    val (recent, older) = partitionByRecency(items, lastRefreshedAt) { it.dateModified }

    val entries = mutableListOf<GridEntry>()
    if (recent.isNotEmpty()) {
        entries.add(GridEntry.Header(title = "30 分鐘內", count = recent.size, id = "header_recent"))
        recent.forEach { item ->
            entries.add(GridEntry.Photo(item = item))
        }
    }
    if (older.isNotEmpty()) {
        entries.add(GridEntry.Header(title = "較早以前", count = older.size, id = "header_older"))
        older.forEach { item ->
            entries.add(GridEntry.Photo(item = item))
        }
    }
    return entries
}

internal fun formatSectionHeader(title: String, count: Int): String = "$title ($count)"
