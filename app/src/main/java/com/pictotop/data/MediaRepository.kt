package com.pictotop.data

import android.app.PendingIntent
import android.content.ContentResolver
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.util.Log
import androidx.exifinterface.media.ExifInterface
import com.pictotop.domain.model.AlbumSettings
import com.pictotop.domain.model.ImageItem
import com.pictotop.util.AlbumPathUtils
import com.pictotop.util.MediaInsertCollection
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.coroutines.resume

private const val TAG = "MediaRepository"

class MediaRepository(
    private val context: Context,
    private val uriResolver: MediaUriResolver = MediaUriResolver(context)
) {

    private fun sanitizeUri(uri: Uri): String = "uri#${uri.hashCode().toUInt().toString(16)}"

    private val contentResolver: ContentResolver get() = context.contentResolver

    suspend fun resolveImageItems(uris: List<Uri>, albumPath: String): List<ImageItem> =
        withContext(Dispatchers.IO) {
            uris.map { uri ->
                val displayName = uriResolver.queryDisplayName(uri) ?: "image_${System.currentTimeMillis()}.png"
                val size = uriResolver.queryFileSize(uri)
                val isFromA = uriResolver.isUriInDirectoryA(uri, albumPath)
                val (w, h) = uriResolver.getImageDimensions(uri, 0, 0)
                ImageItem(
                    uri = uri,
                    displayName = displayName,
                    size = size,
                    isFromDirectoryA = isFromA,
                    width = w,
                    height = h
                )
            }
        }

    /**
     * Load all existing images in the configured album directory (Pictures/, DCIM/, or Download/).
     * Sorted by DATE_MODIFIED descending so the most recent memes appear first.
     */
    suspend fun loadAlbumImages(albumPath: String): List<ImageItem> = withContext(Dispatchers.IO) {
        val result = mutableListOf<ImageItem>()
        val relPath = AlbumPathUtils.toMediaStoreRelativePath(albumPath)
        val projection = arrayOf(
            MediaStore.Images.Media._ID,
            MediaStore.Images.Media.DISPLAY_NAME,
            MediaStore.Images.Media.SIZE,
            MediaStore.Images.Media.DATE_MODIFIED,
            MediaStore.Images.Media.DATE_ADDED,
            MediaStore.Images.Media.WIDTH,
            MediaStore.Images.Media.HEIGHT,
            MediaStore.Images.Media.DATE_TAKEN
        )

        val selection: String
        val selectionArgs: Array<String>
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            selection = "${MediaStore.Images.Media.RELATIVE_PATH} LIKE ?"
            selectionArgs = arrayOf("$relPath%")
        } else {
            selection = "${MediaStore.Images.Media.DATA} LIKE ?"
            selectionArgs = arrayOf("%/$relPath%")
        }

        val sortOrder = "${MediaStore.Images.Media.DATE_MODIFIED} DESC, ${MediaStore.Images.Media._ID} DESC"

        try {
            contentResolver.query(
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                projection,
                selection,
                selectionArgs,
                sortOrder
            )?.use { cursor ->
                val idColumn = cursor.getColumnIndexOrThrow(MediaStore.Images.Media._ID)
                val nameColumn = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.DISPLAY_NAME)
                val sizeColumn = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.SIZE)
                val dateModifiedColumn = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.DATE_MODIFIED)
                val dateAddedColumn = cursor.getColumnIndex(MediaStore.Images.Media.DATE_ADDED)
                val widthColumn = cursor.getColumnIndex(MediaStore.Images.Media.WIDTH)
                val heightColumn = cursor.getColumnIndex(MediaStore.Images.Media.HEIGHT)
                val dateTakenColumn = cursor.getColumnIndex(MediaStore.Images.Media.DATE_TAKEN)

                while (cursor.moveToNext()) {
                    val id = cursor.getLong(idColumn)
                    val name = cursor.getString(nameColumn) ?: "image_$id.png"
                    val size = cursor.getLong(sizeColumn)
                    val dateModified = cursor.getLong(dateModifiedColumn)
                    val dateAdded = if (dateAddedColumn >= 0) cursor.getLong(dateAddedColumn) else 0L
                    val msWidth = if (widthColumn >= 0) cursor.getInt(widthColumn) else 0
                    val msHeight = if (heightColumn >= 0) cursor.getInt(heightColumn) else 0
                    val rawDateTaken = if (dateTakenColumn >= 0) cursor.getLong(dateTakenColumn) else 0L
                    val dateTaken = if (rawDateTaken > 0) rawDateTaken / 1000L else 0L

                    val contentUri = ContentUris.withAppendedId(
                        MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                        id
                    )
                    val (w, h) = uriResolver.getImageDimensions(contentUri, msWidth, msHeight)

                    result.add(
                        ImageItem(
                            uri = contentUri,
                            displayName = name,
                            size = size,
                            isFromDirectoryA = true,
                            dateModified = dateModified,
                            dateAdded = dateAdded,
                            width = w,
                            height = h,
                            dateTaken = dateTaken
                        )
                    )
                }
            }
        } catch (_: Exception) {}

        result
    }

    /**
     * Inspect non-image entries (e.g. videos) in an empty album directory so the UI
     * can explain why no supported images appear. Only invoked when loadAlbumImages returns empty.
     */
    suspend fun inspectEmptyAlbum(albumPath: String): EmptyAlbumDiagnostics = withContext(Dispatchers.IO) {
        val relPath = AlbumPathUtils.toMediaStoreRelativePath(albumPath)
        val projection = arrayOf(
            MediaStore.Files.FileColumns.MEDIA_TYPE,
            MediaStore.Files.FileColumns.SIZE
        )

        val selection: String
        val selectionArgs: Array<String>
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            selection = "${MediaStore.Files.FileColumns.RELATIVE_PATH} LIKE ? AND ${MediaStore.Files.FileColumns.MEDIA_TYPE} != ?"
            selectionArgs = arrayOf("$relPath%", MediaStore.Files.FileColumns.MEDIA_TYPE_IMAGE.toString())
        } else {
            selection = "${MediaStore.Files.FileColumns.DATA} LIKE ? AND ${MediaStore.Files.FileColumns.MEDIA_TYPE} != ?"
            selectionArgs = arrayOf("%/$relPath%", MediaStore.Files.FileColumns.MEDIA_TYPE_IMAGE.toString())
        }

        var nonImageCnt = 0
        var videoCnt = 0

        try {
            contentResolver.query(
                MediaStore.Files.getContentUri("external"),
                projection,
                selection,
                selectionArgs,
                null
            )?.use { cursor ->
                val typeCol = cursor.getColumnIndex(MediaStore.Files.FileColumns.MEDIA_TYPE)
                val sizeCol = cursor.getColumnIndex(MediaStore.Files.FileColumns.SIZE)

                while (cursor.moveToNext()) {
                    val size = if (sizeCol >= 0) cursor.getLong(sizeCol) else 0L
                    if (size <= 0L) continue // Exclude directory entries and 0-byte .nomedia markers

                    val mediaType = if (typeCol >= 0) cursor.getInt(typeCol) else MediaStore.Files.FileColumns.MEDIA_TYPE_NONE
                    if (mediaType == MediaStore.Files.FileColumns.MEDIA_TYPE_IMAGE) continue

                    nonImageCnt++
                    if (mediaType == MediaStore.Files.FileColumns.MEDIA_TYPE_VIDEO) {
                        videoCnt++
                    }
                }
            }
        } catch (_: Exception) {}

        EmptyAlbumDiagnostics(
            nonImageFileCount = nonImageCnt,
            videoFileCount = videoCnt
        )
    }

    /**
     * Bump multiple images to the latest timestamp in the dedicated album directory.
     * Each image receives an incremental timestamp offset (+1 second) to guarantee strict order.
     */
    suspend fun bumpImages(
        items: List<ImageItem>,
        settings: AlbumSettings
    ): BumpResult = withContext(Dispatchers.IO) {
        val bumpedUris = mutableListOf<Uri>()
        val selfDeletedUris = mutableListOf<Uri>()
        val externalUrisToAsk = mutableListOf<Uri>()
        val rollbackFailures = mutableListOf<Uri>()
        val writePermissionRequiredUris = mutableListOf<Uri>()
        var failedBumpCount = 0
        val baseNowMillis = System.currentTimeMillis()

        items.forEachIndexed { index, item ->
            val timestampSec = (baseNowMillis / 1000) + index
            val timestampMillis = timestampSec * 1000

            if (item.isFromDirectoryA) {
                // Option A: In-place timestamp & EXIF update for self-owned assets already in Directory A.
                // Avoids creating duplicate files with (1) suffix (e.g. xxx (1).jpg) and avoids redundant stream copying.
                val inPlaceOutcome = if (!settings.overrideDateAdded) {
                    updateImageInPlace(
                        uri = item.uri,
                        displayName = item.displayName,
                        timestampSec = timestampSec,
                        timestampMillis = timestampMillis,
                        settings = settings
                    )
                } else {
                    InPlaceUpdateOutcome.FAILED
                }

                when (inPlaceOutcome) {
                    InPlaceUpdateOutcome.SUCCESS -> {
                        bumpedUris.add(item.uri)
                    }
                    InPlaceUpdateOutcome.PERMISSION_DENIED -> {
                        // Defer to system write confirmation instead of creating an orphan duplicate
                        writePermissionRequiredUris.add(item.uri)
                    }
                    InPlaceUpdateOutcome.FAILED -> {
                        // Fallback to atomic temp-name copy, old-file deletion, and rename back to original name
                        when (val replaceOutcome = copyReplaceWithOriginalName(
                            oldUri = item.uri,
                            sourceUri = item.uri,
                            originalName = item.displayName,
                            timestampSec = timestampSec,
                            timestampMillis = timestampMillis,
                            settings = settings
                        )) {
                            is ReplaceOutcome.Success -> {
                                selfDeletedUris.add(item.uri)
                                bumpedUris.add(replaceOutcome.newUri)
                            }
                            is ReplaceOutcome.DeletePermissionRequired -> {
                                writePermissionRequiredUris.add(item.uri)
                            }
                            is ReplaceOutcome.RollbackFailed -> {
                                rollbackFailures.add(replaceOutcome.orphanUri)
                                failedBumpCount++
                            }
                            is ReplaceOutcome.InsertFailed -> {
                                failedBumpCount++
                            }
                        }
                    }
                }
            } else {
                // External image (e.g. Downloads, DCIM): Copy to Directory A and ask to delete original
                val newUri = insertImageToAlbum(
                    sourceUri = item.uri,
                    displayName = item.displayName,
                    timestampSec = timestampSec,
                    timestampMillis = timestampMillis,
                    settings = settings
                )
                if (newUri != null) {
                    bumpedUris.add(newUri)
                    externalUrisToAsk.add(item.uri)
                } else {
                    failedBumpCount++
                }
            }
        }

        BumpResult(
            bumpedUris = bumpedUris,
            selfDeletedUris = selfDeletedUris,
            externalUrisToAsk = externalUrisToAsk,
            rollbackFailures = rollbackFailures,
            writePermissionRequiredUris = writePermissionRequiredUris,
            failedBumpCount = failedBumpCount
        )
    }

    private fun renameDisplayNameInPlace(uri: Uri, newName: String): Boolean {
        val targetUri = toMediaStoreUri(uri) ?: uri
        return try {
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, newName)
            }
            contentResolver.update(targetUri, values, null, null) > 0
        } catch (e: Exception) {
            Log.w(TAG, "renameDisplayNameInPlace: Failed for ${sanitizeUri(targetUri)}", e)
            false
        }
    }

    private fun copyReplaceWithOriginalName(
        oldUri: Uri,
        sourceUri: Uri,
        originalName: String,
        timestampSec: Long,
        timestampMillis: Long,
        settings: AlbumSettings
    ): ReplaceOutcome {
        // Insert under a temp name first so MediaStore does not auto-suffix the new file as "name (1).ext"
        val tmpName = buildTempDisplayName(originalName, timestampMillis)
        val newUri = insertImageToAlbum(
            sourceUri = sourceUri,
            displayName = tmpName,
            timestampSec = timestampSec,
            timestampMillis = timestampMillis,
            settings = settings
        ) ?: return ReplaceOutcome.InsertFailed

        val deleted = deleteSelfOwnedUri(oldUri)
        if (!deleted) {
            val rolledBack = deleteSelfOwnedUri(newUri)
            return if (rolledBack) {
                Log.w(TAG, "copyReplaceWithOriginalName: Failed to delete old item (${sanitizeUri(oldUri)}). Rollback succeeded.")
                ReplaceOutcome.DeletePermissionRequired
            } else {
                Log.e(TAG, "copyReplaceWithOriginalName: Critical: Failed to delete old item (${sanitizeUri(oldUri)}) and rollback failed for (${sanitizeUri(newUri)}).")
                ReplaceOutcome.RollbackFailed(newUri)
            }
        }

        if (!renameDisplayNameInPlace(newUri, originalName)) {
            Log.w(TAG, "copyReplaceWithOriginalName: Replaced old item but failed to restore original name for (${sanitizeUri(newUri)}).")
        }
        return ReplaceOutcome.Success(newUri)
    }

    private suspend fun updateImageInPlace(
        uri: Uri,
        displayName: String,
        timestampSec: Long,
        timestampMillis: Long,
        settings: AlbumSettings
    ): InPlaceUpdateOutcome {
        val targetUri = toMediaStoreUri(uri) ?: uri
        val mimeType = contentResolver.getType(targetUri) ?: uriResolver.inferMimeType(displayName)

        // Probe write access upfront on Android 10+ because MediaProvider ignores DATE_MODIFIED mutations
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            try {
                contentResolver.openFileDescriptor(targetUri, "rw")?.use { }
            } catch (e: SecurityException) {
                Log.w(TAG, "updateImageInPlace: SecurityException for ${sanitizeUri(targetUri)}", e)
                return InPlaceUpdateOutcome.PERMISSION_DENIED
            } catch (e: Exception) {
                Log.w(TAG, "updateImageInPlace: Write probe failed for ${sanitizeUri(targetUri)}", e)
            }
        }

        var updatedAny = false

        // Update EXIF before touching file mtime so EXIF save does not alter the exact batch offset
        if (settings.overrideExif && isExifEligible(mimeType, displayName)) {
            try {
                if (tryUpdateExif(targetUri, timestampMillis)) {
                    updatedAny = true
                }
            } catch (e: SecurityException) {
                Log.w(TAG, "updateImageInPlace: EXIF SecurityException for ${sanitizeUri(targetUri)}", e)
                return InPlaceUpdateOutcome.PERMISSION_DENIED
            }
        }

        if (settings.overrideDateModified) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
                val modifiedValues = ContentValues().apply {
                    put(MediaStore.Images.Media.DATE_MODIFIED, timestampSec)
                }
                try {
                    contentResolver.update(targetUri, modifiedValues, null, null)
                } catch (e: SecurityException) {
                    Log.w(TAG, "updateImageInPlace: DATE_MODIFIED SecurityException for ${sanitizeUri(targetUri)}", e)
                    return InPlaceUpdateOutcome.PERMISSION_DENIED
                } catch (e: Exception) {
                    Log.w(TAG, "updateImageInPlace: MediaStore DATE_MODIFIED update failed for ${sanitizeUri(targetUri)}", e)
                }

                if (!isTimestampUpdated(uriResolver.queryDateModifiedOrNull(targetUri), timestampSec)) {
                    touchFileAndScan(targetUri, timestampMillis, mimeType)
                }
            } else {
                touchFileAndScan(targetUri, timestampMillis, mimeType)
            }

            val actualModified = uriResolver.queryDateModifiedOrNull(targetUri)
            if (!isTimestampUpdated(actualModified, timestampSec)) {
                Log.w(
                    TAG,
                    "updateImageInPlace: DATE_MODIFIED not updated in MediaStore (actual=$actualModified, expected=$timestampSec) for ${sanitizeUri(targetUri)}"
                )
                return InPlaceUpdateOutcome.FAILED
            }
            updatedAny = true
        }

        // Update DATE_TAKEN after MediaScanner rescan so scanning does not overwrite it on PNG/WebP
        if (settings.overrideDateTaken) {
            val dateTakenValues = ContentValues().apply {
                put(MediaStore.Images.Media.DATE_TAKEN, timestampMillis)
            }
            try {
                val rows = contentResolver.update(targetUri, dateTakenValues, null, null)
                if (rows > 0) {
                    updatedAny = true
                }
            } catch (e: SecurityException) {
                Log.w(TAG, "updateImageInPlace: DATE_TAKEN SecurityException for ${sanitizeUri(targetUri)}", e)
                return InPlaceUpdateOutcome.PERMISSION_DENIED
            } catch (e: Exception) {
                Log.w(TAG, "updateImageInPlace: DATE_TAKEN update failed for ${sanitizeUri(targetUri)}", e)
            }
        }

        val exifSkippedAsIneligible = !settings.overrideDateModified &&
            !settings.overrideDateTaken &&
            settings.overrideExif &&
            !isExifEligible(mimeType, displayName)

        return if (updatedAny || exifSkippedAsIneligible) {
            InPlaceUpdateOutcome.SUCCESS
        } else {
            InPlaceUpdateOutcome.FAILED
        }
    }

    private suspend fun touchFileAndScan(targetUri: Uri, timestampMillis: Long, mimeType: String) {
        try {
            val filePath = queryFilePath(targetUri)
            if (!filePath.isNullOrBlank()) {
                val file = File(filePath)
                if (file.exists() && file.setLastModified(timestampMillis)) {
                    scanFileAndAwait(filePath, mimeType)
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "touchFileAndScan: Failed for ${sanitizeUri(targetUri)}", e)
        }
    }

    private suspend fun scanFileAndAwait(filePath: String, mimeType: String?) {
        withTimeoutOrNull(MEDIA_SCAN_TIMEOUT_MS) {
            suspendCancellableCoroutine<Unit> { cont ->
                MediaScannerConnection.scanFile(
                    context.applicationContext,
                    arrayOf(filePath),
                    mimeType?.let { arrayOf(it) }
                ) { _, _ ->
                    if (cont.isActive) {
                        cont.resume(Unit)
                    }
                }
            }
        }
    }

    private fun insertImageToAlbum(
        sourceUri: Uri,
        displayName: String,
        timestampSec: Long,
        timestampMillis: Long,
        settings: AlbumSettings
    ): Uri? {
        val relativePath = AlbumPathUtils.toMediaStoreRelativePath(settings.albumPath)
        val mimeType = contentResolver.getType(sourceUri) ?: uriResolver.inferMimeType(displayName)
        val insertCollection = AlbumPathUtils.insertCollectionFor(settings.albumPath)
        val collectionUri = if (
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q &&
            insertCollection == MediaInsertCollection.DOWNLOADS
        ) {
            MediaStore.Downloads.EXTERNAL_CONTENT_URI
        } else {
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        }

        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, displayName)
            put(MediaStore.MediaColumns.MIME_TYPE, mimeType)

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(MediaStore.MediaColumns.RELATIVE_PATH, relativePath)
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }

            if (settings.overrideDateAdded) {
                put(MediaStore.MediaColumns.DATE_ADDED, timestampSec)
            }
            if (settings.overrideDateModified) {
                put(MediaStore.MediaColumns.DATE_MODIFIED, timestampSec)
            }
            if (settings.overrideDateTaken) {
                put(MediaStore.Images.Media.DATE_TAKEN, timestampMillis)
            }
        }

        val targetUri = contentResolver.insert(collectionUri, values)
            ?: return null

        try {
            // Direct zero-decode binary stream transfer
            contentResolver.openInputStream(sourceUri)?.use { input ->
                contentResolver.openOutputStream(targetUri)?.use { output ->
                    input.copyTo(output, bufferSize = 8192)
                }
            }

            // Update EXIF if requested and applicable (JPG/JPEG)
            if (settings.overrideExif && isExifEligible(mimeType, displayName)) {
                tryUpdateExif(targetUri, timestampMillis)
            }

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                values.clear()
                values.put(MediaStore.MediaColumns.IS_PENDING, 0)
                contentResolver.update(targetUri, values, null, null)
            }

            return targetUri
        } catch (e: Exception) {
            // Cleanup incomplete entry on failure
            try {
                contentResolver.delete(targetUri, null, null)
            } catch (_: Exception) {}
            return null
        }
    }

    private fun tryUpdateExif(uri: Uri, timestampMillis: Long): Boolean {
        val targetUri = toMediaStoreUri(uri) ?: uri
        return try {
            contentResolver.openFileDescriptor(targetUri, "rw")?.use { pfd ->
                val exif = ExifInterface(pfd.fileDescriptor)
                val dateFormat = SimpleDateFormat("yyyy:MM:dd HH:mm:ss", Locale.US)
                val dateString = dateFormat.format(Date(timestampMillis))
                exif.setAttribute(ExifInterface.TAG_DATETIME, dateString)
                exif.setAttribute(ExifInterface.TAG_DATETIME_ORIGINAL, dateString)
                exif.setAttribute(ExifInterface.TAG_DATETIME_DIGITIZED, dateString)
                exif.saveAttributes()
                true
            } ?: false
        } catch (e: SecurityException) {
            throw e
        } catch (_: Exception) {
            // Ignore if EXIF write is unsupported on this stream
            false
        }
    }

    fun deleteSelfOwnedUri(uri: Uri): Boolean {
        val targetUri = toMediaStoreUri(uri) ?: uri

        // 1. Try MediaStore ContentResolver delete first so file and DB row are removed atomically
        try {
            if (contentResolver.delete(targetUri, null, null) > 0) {
                return true
            }
        } catch (e: Exception) {
            Log.w(TAG, "deleteSelfOwnedUri: MediaStore delete failed for ${sanitizeUri(targetUri)}", e)
        }

        // 2. Fallback to direct File API deletion (legacy storage / stale MediaStore rows)
        try {
            val filePath: String? = queryFilePath(targetUri)
            if (!filePath.isNullOrBlank()) {
                val file = File(filePath)
                if (file.exists() && file.delete()) {
                    try {
                        contentResolver.delete(targetUri, null, null)
                    } catch (e: Exception) {
                        Log.w(TAG, "deleteSelfOwnedUri: MediaStore cleanup after file delete failed for ${sanitizeUri(targetUri)}", e)
                    }
                    return true
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "deleteSelfOwnedUri: File delete fallback failed for ${sanitizeUri(targetUri)}", e)
        }

        return false
    }

    /**
     * Attempts direct deletion of an external original image.
     * Tries SAF DocumentsContract first, then direct ContentResolver delete.
     */
    fun deleteExternalOriginal(uri: Uri): Boolean {
        // 1. Try DocumentsContract for SAF document URIs
        if (DocumentsContract.isDocumentUri(context, uri)) {
            try {
                if (DocumentsContract.deleteDocument(contentResolver, uri)) {
                    return true
                }
            } catch (_: Exception) {}
        }

        // 2. Try direct ContentResolver delete
        try {
            if (contentResolver.delete(uri, null, null) > 0) {
                return true
            }
        } catch (_: Exception) {}

        // 3. Try deleting via resolved MediaStore URI if applicable
        val mediaStoreUri = toMediaStoreUri(uri)
        if (mediaStoreUri != null && mediaStoreUri != uri) {
            try {
                if (contentResolver.delete(mediaStoreUri, null, null) > 0) {
                    return true
                }
            } catch (_: Exception) {}
        }

        return false
    }

    fun toMediaStoreUri(uri: Uri): Uri? = uriResolver.toMediaStoreUri(uri)

    fun isUriInDirectoryA(uri: Uri, albumPath: String): Boolean =
        uriResolver.isUriInDirectoryA(uri, albumPath)

    fun queryDateModified(uri: Uri): Long = uriResolver.queryDateModified(uri)

    fun queryFilePath(uri: Uri): String? = uriResolver.queryFilePath(uri)

    /**
     * Builds a system delete confirmation intent for Android 11+ (API 30+).
     * Filters input to only valid MediaStore URIs to prevent IllegalArgumentException crashes.
     */
    fun buildDeleteIntentSender(uris: List<Uri>): PendingIntent? =
        buildMediaRequestIntentSender(uris) { resolver, mediaStoreUris ->
            MediaStore.createDeleteRequest(resolver, mediaStoreUris)
        }

    /**
     * Builds a system write/edit confirmation intent for Android 11+ (API 30+).
     */
    fun buildWriteIntentSender(uris: List<Uri>): PendingIntent? =
        buildMediaRequestIntentSender(uris) { resolver, mediaStoreUris ->
            MediaStore.createWriteRequest(resolver, mediaStoreUris)
        }

    private fun buildMediaRequestIntentSender(
        uris: List<Uri>,
        requestFactory: (ContentResolver, List<Uri>) -> PendingIntent
    ): PendingIntent? {
        if (uris.isEmpty() || Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return null
        return try {
            val mediaStoreUris = uris.mapNotNull { toMediaStoreUri(it) }.distinct()
            if (mediaStoreUris.isNotEmpty()) {
                requestFactory(contentResolver, mediaStoreUris)
            } else {
                null
            }
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Renames an existing image in MediaStore by updating its DISPLAY_NAME.
     * If direct update fails due to MediaStore write restrictions and silentCopy is enabled,
     * it copies the image as a new self-owned file with newName and cleans up the old entry.
     */
    suspend fun renameImage(
        uri: Uri,
        newName: String,
        silentCopy: Boolean = true,
        settings: AlbumSettings? = null
    ): Boolean = withContext(Dispatchers.IO) {
        val targetUri = toMediaStoreUri(uri) ?: uri

        // 1. Try direct in-place update first
        try {
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, newName)
            }
            if (contentResolver.update(targetUri, values, null, null) > 0) {
                return@withContext true
            }
        } catch (_: Exception) {}

        // 2. If direct update failed and silentCopy is enabled, fallback to silent copy & replace
        if (silentCopy && settings != null) {
            val timestampSec = System.currentTimeMillis() / 1000
            val timestampMillis = timestampSec * 1000
            val newUri = insertImageToAlbum(
                sourceUri = uri,
                displayName = newName,
                timestampSec = timestampSec,
                timestampMillis = timestampMillis,
                settings = settings
            )
            if (newUri != null) {
                val deleted = deleteSelfOwnedUri(uri)
                if (!deleted) {
                    val rolledBack = deleteSelfOwnedUri(newUri)
                    Log.w(TAG, "renameImage: Failed to delete old item (${sanitizeUri(uri)}). Rollback new item (${sanitizeUri(newUri)}) success: $rolledBack")
                    return@withContext false
                }
                return@withContext true
            }
        }

        return@withContext false
    }

    suspend fun replaceExistingImageInAlbum(
        existingUri: Uri,
        newSourceUri: Uri,
        displayName: String,
        settings: AlbumSettings
    ): Uri? = withContext(Dispatchers.IO) {
        val timestampSec = System.currentTimeMillis() / 1000
        val timestampMillis = timestampSec * 1000

        val outcome = copyReplaceWithOriginalName(
            oldUri = existingUri,
            sourceUri = newSourceUri,
            originalName = displayName,
            timestampSec = timestampSec,
            timestampMillis = timestampMillis,
            settings = settings
        )
        (outcome as? ReplaceOutcome.Success)?.newUri
    }

    private fun isExifEligible(mimeType: String, displayName: String): Boolean {
        return mimeType == "image/jpeg" ||
                displayName.endsWith(".jpg", ignoreCase = true) ||
                displayName.endsWith(".jpeg", ignoreCase = true)
    }

    companion object {
        private const val MEDIA_SCAN_TIMEOUT_MS = 3_000L

        internal fun isTimestampUpdated(
            actualSec: Long?,
            expectedSec: Long,
            toleranceSec: Long = 2L
        ): Boolean = actualSec != null && actualSec >= expectedSec - toleranceSec

        internal fun buildTempDisplayName(originalName: String, timestampMillis: Long): String {
            val dotIdx = originalName.lastIndexOf('.')
            val tmpSuffix = "_pictotop_tmp_$timestampMillis"
            return if (dotIdx > 0 && dotIdx < originalName.length - 1) {
                val baseName = originalName.substring(0, dotIdx)
                val ext = originalName.substring(dotIdx)
                "$baseName$tmpSuffix$ext"
            } else {
                "$originalName$tmpSuffix"
            }
        }
    }
}

private enum class InPlaceUpdateOutcome {
    SUCCESS,
    PERMISSION_DENIED,
    FAILED
}

private sealed class ReplaceOutcome {
    data class Success(val newUri: Uri) : ReplaceOutcome()
    object DeletePermissionRequired : ReplaceOutcome()
    data class RollbackFailed(val orphanUri: Uri) : ReplaceOutcome()
    object InsertFailed : ReplaceOutcome()
}

data class BumpResult(
    val bumpedUris: List<Uri>,
    val selfDeletedUris: List<Uri>,
    val externalUrisToAsk: List<Uri>,
    val rollbackFailures: List<Uri> = emptyList(),
    val writePermissionRequiredUris: List<Uri> = emptyList(),
    val failedBumpCount: Int = 0
)

data class EmptyAlbumDiagnostics(
    val nonImageFileCount: Int = 0,
    val videoFileCount: Int = 0
)
