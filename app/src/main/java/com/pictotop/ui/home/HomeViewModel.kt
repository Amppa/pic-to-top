package com.pictotop.ui.home

import android.app.Application
import android.app.PendingIntent
import android.net.Uri
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.pictotop.data.BumpResult
import com.pictotop.data.EmptyAlbumDiagnostics
import com.pictotop.data.MediaRepository
import com.pictotop.data.SettingsRepository
import com.pictotop.domain.model.AlbumSettings
import com.pictotop.domain.model.ImageItem
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

const val RECENT_THRESHOLD_SECONDS = 30 * 60L // 30 minutes

data class DuplicateCollisionInfo(
    val existingItem: ImageItem,
    val newUri: Uri,
    val newDisplayName: String,
    val newSize: Long,
    val newDateModified: Long,
    val remainingUris: List<Uri>,
    val accumulatedItemsToBump: List<ImageItem>
)

data class HomeUiState(
    val albumItems: List<ImageItem> = emptyList(),
    val gridEntries: List<GridEntry> = emptyList(),
    val checkedItemUris: Set<Uri> = emptySet(),
    val isMultiSelectMode: Boolean = false,
    val isLoadingAlbum: Boolean = false,
    val isProcessing: Boolean = false,
    val statusMessage: String? = null,
    val externalUrisToAskDelete: List<Uri>? = null,
    val systemDeletePendingUris: List<Uri>? = null,
    val systemWritePendingUris: List<Uri>? = null,
    val pendingRenameAction: Pair<Uri, String>? = null,
    val pendingBumpItems: List<ImageItem>? = null,
    val pendingCollision: DuplicateCollisionInfo? = null,
    val emptyAlbumDiagnostics: EmptyAlbumDiagnostics = EmptyAlbumDiagnostics(),
    val showOnboarding: Boolean = false,
    val lastRefreshedAt: Long = System.currentTimeMillis()
)

class HomeViewModel(application: Application) : AndroidViewModel(application) {

    private val mediaRepository = MediaRepository(application)
    private val settingsRepository = SettingsRepository(application)

    val settings: StateFlow<AlbumSettings> = settingsRepository.settingsFlow.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = AlbumSettings()
    )

    private val _uiState = MutableStateFlow(HomeUiState())
    val uiState: StateFlow<HomeUiState> = _uiState.asStateFlow()

    private var loadAlbumJob: Job? = null
    private var loadedAlbumPath: String? = null

    init {
        viewModelScope.launch {
            val initialSettings = settingsRepository.settingsFlow.first()
            if (!initialSettings.hasSeenOnboarding) {
                _uiState.update { it.copy(showOnboarding = true) }
            }
        }
        viewModelScope.launch {
            settingsRepository.settingsFlow
                .map { it.albumPath }
                .distinctUntilChanged()
                .collect { newPath ->
                    val isPathSwitch = loadedAlbumPath != null &&
                        !loadedAlbumPath.equals(newPath, ignoreCase = true)
                    loadAlbumImages(albumPath = newPath, clearBeforeLoad = isPathSwitch)
                }
        }
    }

    fun dismissOnboarding() {
        _uiState.update { it.copy(showOnboarding = false) }
        viewModelScope.launch {
            settingsRepository.markOnboardingSeen()
        }
    }

    fun loadAlbumImages(
        albumPath: String = settings.value.albumPath,
        showFeedback: Boolean = false,
        clearBeforeLoad: Boolean = false
    ) {
        loadAlbumJob?.cancel()
        loadAlbumJob = viewModelScope.launch {
            if (clearBeforeLoad) {
                _uiState.update {
                    it.copy(
                        isLoadingAlbum = true,
                        albumItems = emptyList(),
                        gridEntries = emptyList(),
                        checkedItemUris = emptySet(),
                        isMultiSelectMode = false
                    )
                }
            }
            try {
                val items = mediaRepository.loadAlbumImages(albumPath)
                val diagnostics = if (items.isEmpty()) {
                    mediaRepository.inspectEmptyAlbum(albumPath)
                } else {
                    EmptyAlbumDiagnostics()
                }
                val refreshedAt = System.currentTimeMillis()
                val entries = buildGridEntries(items, refreshedAt)
                loadedAlbumPath = albumPath
                _uiState.update {
                    it.copy(
                        isLoadingAlbum = false,
                        albumItems = items,
                        gridEntries = entries,
                        checkedItemUris = emptySet(),
                        isMultiSelectMode = false,
                        emptyAlbumDiagnostics = diagnostics,
                        lastRefreshedAt = refreshedAt,
                        statusMessage = if (showFeedback) "相簿已更新" else it.statusMessage
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w("HomeViewModel", "Failed to load album images", e)
                _uiState.update { it.copy(isLoadingAlbum = false) }
            }
        }
    }

    /**
     * Triggered when the user taps the floating [+] button and selects external images.
     * Checks for filename collisions in target album before copying.
     */
    fun onNewImagesSelected(uris: List<Uri>) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            _uiState.update { it.copy(isProcessing = true, statusMessage = null) }
            val currentSettings = settingsRepository.settingsFlow.first()
            processIncomingUris(
                urisToProcess = uris,
                accumulatedItems = emptyList(),
                currentSettings = currentSettings
            )
        }
    }

    private suspend fun processIncomingUris(
        urisToProcess: List<Uri>,
        accumulatedItems: List<ImageItem>,
        currentSettings: AlbumSettings
    ) {
        val queue = ArrayDeque(urisToProcess)
        val pendingBump = accumulatedItems.toMutableList()
        val existingByName = _uiState.value.albumItems.associateBy { it.displayName.lowercase() }

        while (queue.isNotEmpty()) {
            val nextUri = queue.removeFirst()
            val resolvedItem = mediaRepository
                .resolveImageItems(listOf(nextUri), currentSettings.albumPath)
                .firstOrNull() ?: continue

            val existingDuplicate = existingByName[resolvedItem.displayName.lowercase()]
            if (existingDuplicate != null) {
                val dateModified = mediaRepository.queryDateModified(nextUri)
                val collisionInfo = DuplicateCollisionInfo(
                    existingItem = existingDuplicate,
                    newUri = nextUri,
                    newDisplayName = resolvedItem.displayName,
                    newSize = resolvedItem.size,
                    newDateModified = dateModified,
                    remainingUris = queue.toList(),
                    accumulatedItemsToBump = pendingBump.toList()
                )
                _uiState.update {
                    it.copy(
                        isProcessing = false,
                        pendingCollision = collisionInfo
                    )
                }
                return
            }

            pendingBump.add(resolvedItem)
        }

        _uiState.update { it.copy(isProcessing = false, pendingCollision = null) }
        if (pendingBump.isNotEmpty()) {
            bumpItemsInternal(pendingBump)
        }
    }

    fun resolveCollisionKeepBoth() {
        val collision = _uiState.value.pendingCollision ?: return
        _uiState.update { it.copy(pendingCollision = null, isProcessing = true) }
        viewModelScope.launch {
            val currentSettings = settingsRepository.settingsFlow.first()
            val resolvedItem = ImageItem(
                uri = collision.newUri,
                displayName = collision.newDisplayName,
                size = collision.newSize,
                isFromDirectoryA = false
            )
            processIncomingUris(
                urisToProcess = collision.remainingUris,
                accumulatedItems = collision.accumulatedItemsToBump + resolvedItem,
                currentSettings = currentSettings
            )
        }
    }

    fun resolveCollisionReplace() {
        val collision = _uiState.value.pendingCollision ?: return
        _uiState.update { it.copy(pendingCollision = null, isProcessing = true) }
        viewModelScope.launch {
            val currentSettings = settingsRepository.settingsFlow.first()
            val newUri = mediaRepository.replaceExistingImageInAlbum(
                existingUri = collision.existingItem.uri,
                newSourceUri = collision.newUri,
                displayName = collision.newDisplayName,
                settings = currentSettings
            )
            loadAlbumImages(currentSettings.albumPath)

            val updatedAccumulated = collision.accumulatedItemsToBump
            if (newUri != null) {
                _uiState.update { it.copy(statusMessage = "已將相簿內既有檔案覆蓋取代") }
            } else {
                _uiState.update { it.copy(statusMessage = "取代失敗：無法刪除相簿內既有檔案") }
            }
            processIncomingUris(
                urisToProcess = collision.remainingUris,
                accumulatedItems = updatedAccumulated,
                currentSettings = currentSettings
            )
        }
    }

    fun resolveCollisionSkip() {
        val collision = _uiState.value.pendingCollision ?: return
        _uiState.update { it.copy(pendingCollision = null, isProcessing = true) }
        viewModelScope.launch {
            val currentSettings = settingsRepository.settingsFlow.first()
            processIncomingUris(
                urisToProcess = collision.remainingUris,
                accumulatedItems = collision.accumulatedItemsToBump,
                currentSettings = currentSettings
            )
        }
    }


    fun toggleItemCheck(uri: Uri) {
        _uiState.update { current ->
            val newChecked = current.checkedItemUris.toMutableSet()
            if (newChecked.contains(uri)) {
                newChecked.remove(uri)
            } else {
                newChecked.add(uri)
            }
            current.copy(
                checkedItemUris = newChecked,
                isMultiSelectMode = newChecked.isNotEmpty()
            )
        }
    }

    fun clearMultiSelect() {
        _uiState.update {
            it.copy(
                isMultiSelectMode = false,
                checkedItemUris = emptySet()
            )
        }
    }

    fun clearStatusMessage() {
        _uiState.update { it.copy(statusMessage = null) }
    }

    fun bumpCheckedItems() {
        val checkedUris = _uiState.value.checkedItemUris
        val itemsToBump = _uiState.value.albumItems.filter { checkedUris.contains(it.uri) }
        if (itemsToBump.isNotEmpty()) {
            bumpItemsInternal(itemsToBump)
        }
    }

    fun bumpSingleItem(uri: Uri) {
        val item = _uiState.value.albumItems.find { it.uri == uri }
        if (item != null) {
            bumpItemsInternal(listOf(item))
        }
    }

    private fun bumpItemsInternal(
        items: List<ImageItem>,
        allowWritePermissionPrompt: Boolean = true
    ) {
        viewModelScope.launch {
            _uiState.update { it.copy(isProcessing = true, statusMessage = null) }
            val currentSettings = settingsRepository.settingsFlow.first()
            val result = mediaRepository.bumpImages(items, currentSettings)

            // Refresh album view immediately so the newly bumped image is at the top
            loadAlbumImages(currentSettings.albumPath)

            if (allowWritePermissionPrompt && result.writePermissionRequiredUris.isNotEmpty()) {
                val itemsNeedingWrite = items.filter { it.uri in result.writePermissionRequiredUris }
                val mediaStoreUris = result.writePermissionRequiredUris
                    .mapNotNull { mediaRepository.toMediaStoreUri(it) }
                    .distinct()
                if (mediaStoreUris.isNotEmpty() && itemsNeedingWrite.isNotEmpty()) {
                    _uiState.update {
                        it.copy(
                            isProcessing = false,
                            isMultiSelectMode = false,
                            checkedItemUris = emptySet(),
                            systemWritePendingUris = mediaStoreUris,
                            pendingBumpItems = itemsNeedingWrite,
                            externalUrisToAskDelete = result.externalUrisToAsk.ifEmpty { null }
                        )
                    }
                    return@launch
                }
            }

            val totalFailedCount = result.failedBumpCount + result.writePermissionRequiredUris.size

            // Ask for confirmation only when external images are bumped
            if (result.externalUrisToAsk.isNotEmpty()) {
                val statusMsg = when {
                    result.rollbackFailures.isNotEmpty() -> "已置頂 ${result.bumpedUris.size} 張照片，但有部分檔案復原失敗"
                    totalFailedCount > 0 -> "已置頂 ${result.bumpedUris.size} 張照片（$totalFailedCount 張失敗）"
                    else -> "已將 ${result.bumpedUris.size} 張照片置頂"
                }
                _uiState.update {
                    it.copy(
                        isProcessing = false,
                        isMultiSelectMode = false,
                        checkedItemUris = emptySet(),
                        statusMessage = statusMsg,
                        externalUrisToAskDelete = result.externalUrisToAsk
                    )
                }
            } else {
                finishBumpCycle(
                    bumpedCount = result.bumpedUris.size,
                    failedCount = totalFailedCount,
                    rollbackFailuresCount = result.rollbackFailures.size
                )
            }
        }
    }

    fun onConfirmExternalDelete() {
        val uris = _uiState.value.externalUrisToAskDelete ?: return
        _uiState.update { it.copy(externalUrisToAskDelete = null) }

        viewModelScope.launch {
            val remainingUris = mutableListOf<Uri>()

            for (uri in uris) {
                val deleted = mediaRepository.deleteExternalOriginal(uri)
                if (!deleted) {
                    remainingUris.add(uri)
                }
            }

            if (remainingUris.isEmpty()) {
                _uiState.update { it.copy(statusMessage = "原圖已成功刪除") }
            } else {
                val mediaStoreUris = remainingUris.mapNotNull { mediaRepository.toMediaStoreUri(it) }
                if (mediaStoreUris.isNotEmpty()) {
                    _uiState.update { it.copy(systemDeletePendingUris = mediaStoreUris) }
                } else {
                    _uiState.update { it.copy(statusMessage = "已置頂，但部分原圖受系統保護無法刪除") }
                }
            }
        }
    }

    fun onDismissExternalDelete() {
        _uiState.update { it.copy(externalUrisToAskDelete = null) }
    }

    fun onSystemDeleteFinished(success: Boolean = true) {
        _uiState.update {
            it.copy(
                systemDeletePendingUris = null,
                statusMessage = if (success) "原圖已成功刪除" else "已置頂，但部分原圖受系統保護無法刪除"
            )
        }
        loadAlbumImages()
    }

    /**
     * Delete checked items from album. Self-owned items in Directory A are deleted silently.
     * Items from previous installations or external sources will trigger system delete confirmation.
     */
    fun deleteCheckedItems() {
        val checkedUris = _uiState.value.checkedItemUris
        if (checkedUris.isEmpty()) return

        viewModelScope.launch {
            val failedUris = mutableListOf<Uri>()
            checkedUris.forEach { uri ->
                val deleted = mediaRepository.deleteSelfOwnedUri(uri)
                if (!deleted) {
                    failedUris.add(uri)
                }
            }

            if (failedUris.isNotEmpty()) {
                val mediaStoreUris = failedUris.mapNotNull { mediaRepository.toMediaStoreUri(it) }
                _uiState.update {
                    it.copy(
                        checkedItemUris = emptySet(),
                        isMultiSelectMode = false,
                        systemDeletePendingUris = mediaStoreUris.ifEmpty { failedUris }
                    )
                }
            } else {
                _uiState.update {
                    it.copy(
                        checkedItemUris = emptySet(),
                        isMultiSelectMode = false,
                        statusMessage = "已刪除選取的圖片"
                    )
                }
                loadAlbumImages()
            }
        }
    }

    fun deleteSingleItem(uri: Uri) {
        viewModelScope.launch {
            val deleted = mediaRepository.deleteSelfOwnedUri(uri)
            if (!deleted) {
                val mediaStoreUri = mediaRepository.toMediaStoreUri(uri) ?: uri
                _uiState.update {
                    it.copy(systemDeletePendingUris = listOf(mediaStoreUri))
                }
            } else {
                _uiState.update {
                    it.copy(statusMessage = "已刪除照片")
                }
                loadAlbumImages()
            }
        }
    }

    fun renameItem(targetUri: Uri, inputName: String) {
        val targetItem = _uiState.value.albumItems.find { it.uri == targetUri } ?: return

        val trimmedName = inputName.trim()
        if (trimmedName.isBlank()) return

        // Preserve file extension if user did not include it
        val oldExt = targetItem.displayName.substringAfterLast('.', "")
        val finalName = if (oldExt.isNotEmpty() && !trimmedName.endsWith(".$oldExt", ignoreCase = true)) {
            "$trimmedName.$oldExt"
        } else {
            trimmedName
        }

        viewModelScope.launch {
            val currentSettings = settingsRepository.settingsFlow.first()
            val success = mediaRepository.renameImage(
                uri = targetUri,
                newName = finalName,
                silentCopy = currentSettings.silentRename,
                settings = currentSettings
            )
            if (success) {
                _uiState.update {
                    it.copy(
                        checkedItemUris = emptySet(),
                        isMultiSelectMode = false,
                        statusMessage = "已將檔案重命名為 $finalName"
                    )
                }
                loadAlbumImages()
            } else {
                val mediaStoreUri = mediaRepository.toMediaStoreUri(targetUri) ?: targetUri
                _uiState.update {
                    it.copy(
                        systemWritePendingUris = listOf(mediaStoreUri),
                        pendingRenameAction = Pair(targetUri, finalName)
                    )
                }
            }
        }
    }


    fun onSystemWriteFinished(success: Boolean) {
        val pendingAction = _uiState.value.pendingRenameAction
        val pendingBump = _uiState.value.pendingBumpItems
        _uiState.update {
            it.copy(
                systemWritePendingUris = null,
                pendingRenameAction = null,
                pendingBumpItems = null
            )
        }

        if (pendingBump != null) {
            if (success) {
                bumpItemsInternal(pendingBump, allowWritePermissionPrompt = false)
            } else {
                _uiState.update {
                    it.copy(statusMessage = "置頂已取消：未取得修改原檔權限")
                }
            }
            return
        }

        if (success && pendingAction != null) {
            viewModelScope.launch {
                val currentSettings = settingsRepository.settingsFlow.first()
                val (targetUri, finalName) = pendingAction
                val renamed = mediaRepository.renameImage(
                    uri = targetUri,
                    newName = finalName,
                    silentCopy = currentSettings.silentRename,
                    settings = currentSettings
                )
                if (renamed) {
                    _uiState.update {
                        it.copy(
                            checkedItemUris = emptySet(),
                            isMultiSelectMode = false,
                            statusMessage = "已將檔案重命名為 $finalName"
                        )
                    }
                    loadAlbumImages()
                } else {
                    _uiState.update {
                        it.copy(statusMessage = "重命名失敗，請確認檔案存取權限")
                    }
                }
            }
        } else if (!success) {
            _uiState.update {
                it.copy(statusMessage = "重命名已取消或失敗")
            }
        }
    }

    fun buildDeleteIntentSender(uris: List<Uri>): PendingIntent? =
        mediaRepository.buildDeleteIntentSender(uris)

    fun buildWriteIntentSender(uris: List<Uri>): PendingIntent? =
        mediaRepository.buildWriteIntentSender(uris)

    private fun finishBumpCycle(bumpedCount: Int, failedCount: Int = 0, rollbackFailuresCount: Int = 0) {
        val message = when {
            rollbackFailuresCount > 0 -> "置頂失敗：無法刪除舊檔且暫存復原失敗"
            bumpedCount == 0 && failedCount > 0 -> "置頂失敗：舊照片受系統保護無法替換"
            failedCount > 0 -> "已成功置頂 $bumpedCount 張照片（$failedCount 張受系統保護跳過）"
            else -> "已成功置頂 $bumpedCount 張照片"
        }
        _uiState.update {
            it.copy(
                isProcessing = false,
                isMultiSelectMode = false,
                checkedItemUris = emptySet(),
                statusMessage = message
            )
        }
    }
}
