package com.pictotop.data

import android.content.ContentResolver
import android.content.ContentUris
import android.content.Context
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.provider.OpenableColumns
import com.pictotop.util.AlbumPathUtils
import java.util.Locale

/**
 * Handles URI normalization and read-only metadata queries against MediaStore and SAF providers.
 */
class MediaUriResolver(private val context: Context) {

    private val contentResolver: ContentResolver get() = context.contentResolver

    /**
     * Resolves a document URI (e.g. from com.android.providers.media.documents)
     * to a standard MediaStore content URI (content://media/external/images/media/<id>).
     */
    fun toMediaStoreUri(uri: Uri): Uri? {
        val uriStr = uri.toString()
        if (uriStr.startsWith(MediaStore.Images.Media.EXTERNAL_CONTENT_URI.toString())) {
            return uri
        }

        if (DocumentsContract.isDocumentUri(context, uri)) {
            when (uri.authority) {
                "com.android.providers.media.documents" -> {
                    val docId = DocumentsContract.getDocumentId(uri)
                    val parts = docId.split(":")
                    if (parts.size >= 2 && (parts[0] == "image" || parts[0] == "video")) {
                        val id = parts[1].toLongOrNull()
                        if (id != null) {
                            return ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, id)
                        }
                    }
                }
                "com.android.externalstorage.documents" -> {
                    val docId = DocumentsContract.getDocumentId(uri)
                    val path = docId.substringAfter(':', "")
                    if (path.isNotEmpty()) {
                        val mediaUri = queryMediaStoreUriByPath(path)
                        if (mediaUri != null) return mediaUri
                    }
                }
                "com.android.providers.downloads.documents" -> {
                    val docId = DocumentsContract.getDocumentId(uri)
                    if (docId.startsWith("raw:")) {
                        val rawPath = docId.substringAfter("raw:")
                        val mediaUri = queryMediaStoreUriByPath(rawPath)
                        if (mediaUri != null) return mediaUri
                    } else if (docId.startsWith("msf:")) {
                        val id = docId.substringAfter("msf:").toLongOrNull()
                        if (id != null) {
                            return ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, id)
                        }
                    } else {
                        val id = docId.toLongOrNull()
                        if (id != null) {
                            return ContentUris.withAppendedId(
                                Uri.parse("content://downloads/public_downloads"),
                                id
                            )
                        }
                    }
                }
            }
        }

        return null
    }

    private fun queryMediaStoreUriByPath(path: String): Uri? {
        try {
            val projection = arrayOf(MediaStore.Images.Media._ID)
            val selection = "${MediaStore.Images.Media.DATA} LIKE ?"
            val selectionArgs = arrayOf("%/$path")
            contentResolver.query(
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                projection,
                selection,
                selectionArgs,
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val id = cursor.getLong(0)
                    return ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, id)
                }
            }
        } catch (_: Exception) {}
        return null
    }

    fun isUriInDirectoryA(uri: Uri, albumPath: String): Boolean {
        val mediaUri = toMediaStoreUri(uri) ?: uri

        try {
            val projection = arrayOf(
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    MediaStore.Images.Media.RELATIVE_PATH
                } else {
                    MediaStore.Images.Media.DATA
                }
            )
            contentResolver.query(mediaUri, projection, null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val pathIdx = cursor.getColumnIndex(projection[0])
                    if (pathIdx != -1) {
                        val path = cursor.getString(pathIdx)
                        if (AlbumPathUtils.isPathInAlbum(path, albumPath)) {
                            return true
                        }
                    }
                }
            }
        } catch (_: Exception) {}

        // Fallback string matching for decoded SAF tree URIs
        return AlbumPathUtils.isPathInAlbum(Uri.decode(uri.toString()), albumPath)
    }

    fun queryDisplayName(uri: Uri): String? {
        try {
            contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val name = cursor.getString(0)
                    if (!name.isNullOrBlank()) {
                        return name.substringAfterLast(':').substringAfterLast('/')
                    }
                }
            }
        } catch (_: Exception) {}
        val lastSegment = uri.lastPathSegment
        return lastSegment?.substringAfterLast(':')?.substringAfterLast('/')
    }

    fun queryDateModifiedOrNull(uri: Uri): Long? {
        try {
            contentResolver.query(uri, arrayOf(MediaStore.Images.Media.DATE_MODIFIED), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst() && !cursor.isNull(0)) {
                    return cursor.getLong(0)
                }
            }
        } catch (_: Exception) {}
        return null
    }

    fun queryDateModified(uri: Uri): Long {
        return queryDateModifiedOrNull(uri) ?: (System.currentTimeMillis() / 1000L)
    }

    fun queryFileSize(uri: Uri): Long {
        try {
            contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    return cursor.getLong(0)
                }
            }
        } catch (_: Exception) {}
        return 0L
    }

    fun queryFilePath(uri: Uri): String? {
        val targetUri = toMediaStoreUri(uri) ?: uri
        try {
            val projection = arrayOf(MediaStore.Images.Media.DATA)
            contentResolver.query(targetUri, projection, null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(MediaStore.Images.Media.DATA)
                    if (idx != -1) {
                        val path = cursor.getString(idx)
                        if (!path.isNullOrBlank()) return path
                    }
                }
            }
        } catch (_: Exception) {}
        return null
    }

    fun getImageDimensions(uri: Uri, mediaStoreWidth: Int, mediaStoreHeight: Int): Pair<Int, Int> {
        if (mediaStoreWidth > 0 && mediaStoreHeight > 0) {
            return Pair(mediaStoreWidth, mediaStoreHeight)
        }
        return try {
            contentResolver.openInputStream(uri)?.use { inputStream ->
                val options = BitmapFactory.Options().apply {
                    inJustDecodeBounds = true
                }
                BitmapFactory.decodeStream(inputStream, null, options)
                if (options.outWidth > 0 && options.outHeight > 0) {
                    Pair(options.outWidth, options.outHeight)
                } else {
                    Pair(0, 0)
                }
            } ?: Pair(0, 0)
        } catch (_: Exception) {
            Pair(0, 0)
        }
    }

    fun inferMimeType(name: String): String {
        val lower = name.lowercase(Locale.ROOT)
        return when {
            lower.endsWith(".png") -> "image/png"
            lower.endsWith(".gif") -> "image/gif"
            lower.endsWith(".webp") -> "image/webp"
            lower.endsWith(".heic") || lower.endsWith(".heif") -> "image/heic"
            else -> "image/jpeg"
        }
    }
}
