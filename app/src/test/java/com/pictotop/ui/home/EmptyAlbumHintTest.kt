package com.pictotop.ui.home

import com.pictotop.data.EmptyAlbumDiagnostics
import com.pictotop.ui.home.components.MediaPermissionState
import com.pictotop.ui.home.components.SUPPORTED_IMAGE_FORMATS_TEXT
import com.pictotop.ui.home.components.buildEmptyAlbumHelpDetails
import com.pictotop.ui.home.components.buildEmptyAlbumSubtitle
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EmptyAlbumHintTest {

    @Test
    fun buildEmptyAlbumSubtitle_returnsNullForDeniedAndEmptyFullGrant() {
        assertNull(buildEmptyAlbumSubtitle(MediaPermissionState.DENIED, EmptyAlbumDiagnostics()))
        assertNull(buildEmptyAlbumSubtitle(MediaPermissionState.GRANTED_FULL, EmptyAlbumDiagnostics()))
    }

    @Test
    fun buildEmptyAlbumSubtitle_partialPermission_mentionsPartialAccess() {
        val subtitle = buildEmptyAlbumSubtitle(
            MediaPermissionState.GRANTED_PARTIAL,
            EmptyAlbumDiagnostics()
        )
        assertTrue(subtitle != null && subtitle.contains("部分相片"))
    }

    @Test
    fun buildEmptyAlbumSubtitle_videoAndNonImageFiles_returnsConciseSummary() {
        val videoOnly = buildEmptyAlbumSubtitle(
            MediaPermissionState.GRANTED_FULL,
            EmptyAlbumDiagnostics(nonImageFileCount = 9, videoFileCount = 9)
        )
        assertTrue(videoOnly != null && videoOnly.contains("9 個影片檔"))

        val mixed = buildEmptyAlbumSubtitle(
            MediaPermissionState.GRANTED_FULL,
            EmptyAlbumDiagnostics(nonImageFileCount = 5, videoFileCount = 2)
        )
        assertTrue(mixed != null && mixed.contains("5 個非圖片檔案（含 2 個影片）"))

        val other = buildEmptyAlbumSubtitle(
            MediaPermissionState.GRANTED_FULL,
            EmptyAlbumDiagnostics(nonImageFileCount = 3, videoFileCount = 0)
        )
        assertTrue(other != null && other.contains("3 個非圖片檔案"))
        assertFalse(other!!.contains("影片"))
    }

    @Test
    fun buildEmptyAlbumHelpDetails_includesFormatsAndChecklistAndDetectedCount() {
        val detailsWithVideos = buildEmptyAlbumHelpDetails(
            MediaPermissionState.GRANTED_FULL,
            EmptyAlbumDiagnostics(nonImageFileCount = 9, videoFileCount = 9)
        )
        assertTrue(detailsWithVideos.contains("9 個影片檔"))
        assertTrue(detailsWithVideos.contains(SUPPORTED_IMAGE_FORMATS_TEXT))
        assertTrue(detailsWithVideos.contains("外接 SD 卡"))
        assertTrue(detailsWithVideos.contains("完整相片讀取權限"))
        assertTrue(detailsWithVideos.contains("重新整理"))

        val detailsPartial = buildEmptyAlbumHelpDetails(
            MediaPermissionState.GRANTED_PARTIAL,
            EmptyAlbumDiagnostics()
        )
        assertTrue(detailsPartial.contains("部分相片權限"))
        assertTrue(detailsPartial.contains(SUPPORTED_IMAGE_FORMATS_TEXT))
    }
}
