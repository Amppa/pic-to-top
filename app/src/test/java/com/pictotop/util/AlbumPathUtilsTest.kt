package com.pictotop.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AlbumPathUtilsTest {

    @Test
    fun normalizeSupportedPath_canonicalizesRootsAndSlashes() {
        assertEquals("Pictures/PicToTop", AlbumPathUtils.normalizeSupportedPath("pictures/PicToTop"))
        assertEquals("Pictures", AlbumPathUtils.normalizeSupportedPath("pictures"))
        assertEquals("DCIM/Camera", AlbumPathUtils.normalizeSupportedPath(" /dcim//Camera/ "))
        assertEquals("Download", AlbumPathUtils.normalizeSupportedPath("download"))
        assertEquals("Download/Memes/Animated", AlbumPathUtils.normalizeSupportedPath("Download\\Memes\\Animated\\"))
    }

    @Test
    fun normalizeSupportedPath_rejectsInvalidOrUnsupportedPaths() {
        assertNull(AlbumPathUtils.normalizeSupportedPath(null))
        assertNull(AlbumPathUtils.normalizeSupportedPath("   "))
        assertNull(AlbumPathUtils.normalizeSupportedPath("Pictures/../DCIM"))
        assertNull(AlbumPathUtils.normalizeSupportedPath("Pictures/./Memes"))
        assertNull(AlbumPathUtils.normalizeSupportedPath("Documents/Work"))
        assertNull(AlbumPathUtils.normalizeSupportedPath("Movies/Clips"))
        assertNull(AlbumPathUtils.normalizeSupportedPath("MyMemes"))
    }

    @Test
    fun migrateLegacyAlbumName_handlesBlankBareNameAndRootedPaths() {
        assertEquals("Pictures/PicToTop", AlbumPathUtils.migrateLegacyAlbumName(null))
        assertEquals("Pictures/PicToTop", AlbumPathUtils.migrateLegacyAlbumName("   "))
        assertEquals("Pictures/MyMemes", AlbumPathUtils.migrateLegacyAlbumName("MyMemes"))
        assertEquals("Pictures/Nested/Folder", AlbumPathUtils.migrateLegacyAlbumName("Nested/Folder"))
        assertEquals("DCIM/Camera", AlbumPathUtils.migrateLegacyAlbumName("dcim/Camera"))
        assertEquals("Download/Memes", AlbumPathUtils.migrateLegacyAlbumName("download/Memes"))
        assertEquals("Pictures/Safe", AlbumPathUtils.migrateLegacyAlbumName("../Safe/."))
        assertEquals("Pictures/PicToTop", AlbumPathUtils.migrateLegacyAlbumName("../.."))
    }

    @Test
    fun parseTreeDocumentId_supportsPrimaryDownloadsRawAndRejectsUnsupported() {
        assertEquals("Pictures/PicToTop", AlbumPathUtils.parseTreeDocumentId("primary:Pictures/PicToTop"))
        assertEquals("DCIM/Camera", AlbumPathUtils.parseTreeDocumentId("primary:DCIM/Camera"))
        assertEquals("Download", AlbumPathUtils.parseTreeDocumentId("primary:Download"))
        assertEquals("Download/Memes", AlbumPathUtils.parseTreeDocumentId("primary:Download/Memes"))
        assertEquals("Download", AlbumPathUtils.parseTreeDocumentId("downloads"))
        assertEquals(
            "Download/Memes",
            AlbumPathUtils.parseTreeDocumentId("raw:/storage/emulated/0/Download/Memes")
        )
        assertNull(AlbumPathUtils.parseTreeDocumentId("1234-5678:DCIM/Camera"))
        assertNull(AlbumPathUtils.parseTreeDocumentId("primary:Documents/Test"))
        assertNull(AlbumPathUtils.parseTreeDocumentId("raw:/sdcard/Download/Memes"))
        assertNull(AlbumPathUtils.parseTreeDocumentId("   "))
    }

    @Test
    fun toMediaStoreRelativePath_appendsTrailingSlash() {
        assertEquals("DCIM/Camera/", AlbumPathUtils.toMediaStoreRelativePath("dcim/Camera"))
        assertEquals("Download/", AlbumPathUtils.toMediaStoreRelativePath("download"))
        assertEquals("Pictures/PicToTop/", AlbumPathUtils.toMediaStoreRelativePath("invalid"))
    }

    @Test
    fun insertCollectionFor_routesDownloadsAndImagesCorrectly() {
        assertEquals(MediaInsertCollection.IMAGES, AlbumPathUtils.insertCollectionFor("Pictures/PicToTop"))
        assertEquals(MediaInsertCollection.IMAGES, AlbumPathUtils.insertCollectionFor("DCIM/Camera"))
        assertEquals(MediaInsertCollection.DOWNLOADS, AlbumPathUtils.insertCollectionFor("Download"))
        assertEquals(MediaInsertCollection.DOWNLOADS, AlbumPathUtils.insertCollectionFor("Download/Memes"))
    }

    @Test
    fun isPathInAlbum_matchesBoundariesWithoutSiblingFalsePositives() {
        assertTrue(AlbumPathUtils.isPathInAlbum("Pictures/PicToTop/", "Pictures/PicToTop"))
        assertTrue(AlbumPathUtils.isPathInAlbum("pictures/pictotop/sub/", "Pictures/PicToTop"))
        assertTrue(AlbumPathUtils.isPathInAlbum("/storage/emulated/0/DCIM/Camera/IMG_001.jpg", "DCIM/Camera"))
        assertTrue(
            AlbumPathUtils.isPathInAlbum(
                "content://com.android.externalstorage.documents/document/primary:Download/Memes/a.png",
                "Download/Memes"
            )
        )
        assertTrue(
            AlbumPathUtils.isPathInAlbum(
                "content://com.android.externalstorage.documents/tree/primary:Download",
                "Download"
            )
        )
        assertFalse(AlbumPathUtils.isPathInAlbum("Pictures/PicToTop/", "Pictures/Pic"))
        assertFalse(AlbumPathUtils.isPathInAlbum("/storage/emulated/0/Pictures/PicToTop/a.jpg", "Pictures/Pic"))
        assertFalse(AlbumPathUtils.isPathInAlbum(null, "Pictures/PicToTop"))
    }
}
