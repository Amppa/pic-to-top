package com.pictotop.util

import java.util.Locale

enum class MediaInsertCollection {
    IMAGES,
    DOWNLOADS
}

/**
 * Pure JVM utilities for normalizing, migrating, and routing supported album relative paths
 * across MediaStore collections (Pictures/, DCIM/, and Download/).
 */
object AlbumPathUtils {

    const val DEFAULT_ALBUM_PATH = "Pictures/PicToTop"
    const val ROOT_PICTURES = "Pictures"
    const val ROOT_DCIM = "DCIM"
    const val ROOT_DOWNLOAD = "Download"

    fun normalizeSupportedPath(rawPath: String?): String? {
        if (rawPath.isNullOrBlank()) return null

        val segments = rawPath
            .replace('\\', '/')
            .split('/')
            .map { it.trim() }
            .filter { it.isNotEmpty() }

        if (segments.isEmpty() || segments.any { it == "." || it == ".." }) {
            return null
        }

        val canonicalRoot = when (segments[0].lowercase(Locale.ROOT)) {
            "pictures" -> ROOT_PICTURES
            "dcim" -> ROOT_DCIM
            "download" -> ROOT_DOWNLOAD
            else -> return null
        }

        return if (segments.size == 1) {
            canonicalRoot
        } else {
            "$canonicalRoot/${segments.drop(1).joinToString("/")}"
        }
    }

    fun migrateLegacyAlbumName(legacyName: String?): String {
        if (legacyName.isNullOrBlank()) return DEFAULT_ALBUM_PATH

        val trimmed = legacyName.trim()
        normalizeSupportedPath(trimmed)?.let { return it }

        val cleanedSegments = trimmed
            .replace('\\', '/')
            .split('/')
            .map { it.trim() }
            .filter { it.isNotEmpty() && it != "." && it != ".." }

        return if (cleanedSegments.isEmpty()) {
            DEFAULT_ALBUM_PATH
        } else {
            "$ROOT_PICTURES/${cleanedSegments.joinToString("/")}"
        }
    }

    fun parseTreeDocumentId(docId: String?): String? {
        if (docId.isNullOrBlank()) return null

        val trimmed = docId.trim()
        if (trimmed.equals("downloads", ignoreCase = true)) {
            return ROOT_DOWNLOAD
        }

        val candidate = if (trimmed.contains(':')) {
            val volume = trimmed.substringBefore(':').trim().lowercase(Locale.ROOT)
            val rest = trimmed.substringAfter(':').trim()
            when (volume) {
                "primary" -> rest
                "raw" -> {
                    val normalizedRaw = rest.replace('\\', '/')
                    if (normalizedRaw.startsWith("/storage/emulated/0/", ignoreCase = true)) {
                        normalizedRaw.substring("/storage/emulated/0/".length)
                    } else {
                        return null
                    }
                }
                else -> return null
            }
        } else {
            trimmed
        }

        return normalizeSupportedPath(candidate)
    }

    fun toMediaStoreRelativePath(albumPath: String): String {
        val normalized = normalizeSupportedPath(albumPath) ?: DEFAULT_ALBUM_PATH
        return "$normalized/"
    }

    fun insertCollectionFor(albumPath: String): MediaInsertCollection {
        val normalized = normalizeSupportedPath(albumPath) ?: DEFAULT_ALBUM_PATH
        return if (normalized == ROOT_DOWNLOAD || normalized.startsWith("$ROOT_DOWNLOAD/")) {
            MediaInsertCollection.DOWNLOADS
        } else {
            MediaInsertCollection.IMAGES
        }
    }

    fun isPathInAlbum(candidatePath: String?, albumPath: String): Boolean {
        if (candidatePath.isNullOrBlank()) return false

        val normalizedAlbum = normalizeSupportedPath(albumPath) ?: DEFAULT_ALBUM_PATH
        val normalizedCandidate = candidatePath
            .replace('\\', '/')
            .trim()
            .trimEnd('/')

        if (normalizedCandidate.isEmpty()) return false

        return normalizedCandidate.equals(normalizedAlbum, ignoreCase = true) ||
            normalizedCandidate.startsWith("$normalizedAlbum/", ignoreCase = true) ||
            normalizedCandidate.contains("/$normalizedAlbum/", ignoreCase = true) ||
            normalizedCandidate.contains(":$normalizedAlbum/", ignoreCase = true) ||
            normalizedCandidate.endsWith("/$normalizedAlbum", ignoreCase = true) ||
            normalizedCandidate.endsWith(":$normalizedAlbum", ignoreCase = true)
    }
}
