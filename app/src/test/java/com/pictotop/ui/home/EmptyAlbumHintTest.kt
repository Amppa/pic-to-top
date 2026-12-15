package com.pictotop.ui.home

import com.pictotop.data.EmptyAlbumDiagnostics
import com.pictotop.ui.home.components.MediaPermissionState
import com.pictotop.ui.home.components.SUPPORTED_IMAGE_FORMATS_TEXT
import com.pictotop.ui.home.components.buildEmptyAlbumHelpContent
import com.pictotop.ui.home.components.buildEmptyAlbumSubtitle
import org.junit.Assert.assertEquals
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
    fun buildEmptyAlbumHelpContent_includesFormatsAndChecklistAndLeadNotices() {
        val emptyContent = buildEmptyAlbumHelpContent(
            MediaPermissionState.GRANTED_FULL,
            EmptyAlbumDiagnostics()
        )
        assertNull(emptyContent.leadNotice)
        assertEquals(4, emptyContent.checklist.size)
        assertTrue(emptyContent.checklist[0].contains(SUPPORTED_IMAGE_FORMATS_TEXT))
        assertTrue(emptyContent.checklist[1].contains("SD 卡"))
        assertTrue(emptyContent.checklist[2].contains("相片讀取權限"))
        assertTrue(emptyContent.checklist[3].contains("重新整理"))

        val videoContent = buildEmptyAlbumHelpContent(
            MediaPermissionState.GRANTED_FULL,
            EmptyAlbumDiagnostics(nonImageFileCount = 9, videoFileCount = 9)
        )
        assertTrue(videoContent.leadNotice != null && videoContent.leadNotice!!.contains("9 個影片檔"))

        val partialContent = buildEmptyAlbumHelpContent(
            MediaPermissionState.GRANTED_PARTIAL,
            EmptyAlbumDiagnostics()
        )
        assertTrue(partialContent.leadNotice != null && partialContent.leadNotice!!.contains("部分相片權限"))
    }
}
