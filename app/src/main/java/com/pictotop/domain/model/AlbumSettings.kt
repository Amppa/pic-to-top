package com.pictotop.domain.model

import com.pictotop.util.AlbumPathUtils

data class AlbumSettings(
    val overrideDateAdded: Boolean = false,
    val overrideDateModified: Boolean = true,
    val overrideDateTaken: Boolean = false,
    val overrideExif: Boolean = false,
    val albumPath: String = AlbumPathUtils.DEFAULT_ALBUM_PATH,
    val silentRename: Boolean = true,
    val thumbnailSize: Int = 360,
    val hasSeenOnboarding: Boolean = false
)

