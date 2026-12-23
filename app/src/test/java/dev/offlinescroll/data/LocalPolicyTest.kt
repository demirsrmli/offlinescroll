package dev.offlinescroll.data

import org.junit.Assert.*
import org.junit.Test

class LocalPolicyTest {
    @Test fun ignoresHiddenFilesAndDirectoriesButAllowsDotsInsideNames() {
        listOf(".clip.mp4", "Movies/.private/clip.mp4", ".hidden/Camera/").forEach { assertFalse(it, visiblePath(it)) }
        listOf("DCIM/Camera/", "my.video.mp4", "2026.11/Movie.mp4").forEach { assertTrue(it, visiblePath(it)) }
    }
    @Test fun localMediaAndExplicitLocalDocumentsAreCandidates() {
        assertTrue(LocalUriPolicy.allows("content", "media", listOf("external", "video", "media", "42")))
        assertTrue(LocalUriPolicy.allows("content", "com.android.providers.media.documents", listOf("document", "video:123")))
        assertTrue(LocalUriPolicy.allows("content", "com.android.externalstorage.documents", listOf("document", "primary:Movies/sample.mp4")))
        assertTrue(LocalUriPolicy.allows("content", "com.android.externalstorage.documents", listOf("document", "ABCD-1234:Videos/sample.mp4")))
    }
    @Test fun cloudPickerWebFileAndUnknownProvidersAreRejected() {
        for (scheme in listOf("https", "http", "file", "ftp", "rtsp", null)) {
            assertFalse(LocalUriPolicy.allows(scheme, "media", listOf("external", "video", "media", "42")))
        }
        assertFalse(LocalUriPolicy.allows("content", "media", listOf("picker", "0", "cloud", "42")))
        assertFalse(LocalUriPolicy.allows("content", "com.google.android.apps.photos.content", listOf("video", "42")))
        assertFalse(LocalUriPolicy.allows("content", "unknown.local.provider", listOf("video", "42")))
        assertFalse(LocalUriPolicy.allows("content", "media", listOf("external", "images", "media", "42")))
    }
    @Test fun traversalAndNonVideoMediaDocumentsAreRejected() {
        val authority = "com.android.externalstorage.documents"
        listOf("primary:../secrets.mp4", "primary:/Movies/a.mp4", "primary:Movies/../a.mp4", "primary:", "raw:/a.mp4", "primary:Movies\\a.mp4")
            .forEach { assertFalse(it, LocalUriPolicy.allows("content", authority, listOf("document", it))) }
        assertFalse(LocalUriPolicy.allows("content", "com.android.providers.media.documents", listOf("document", "image:12")))
    }
    @Test fun exactDurationEdgesAndLocalFilenameSearch() {
        val flag = VideoFlag()
        val short = Video("a", "Example.MP4", "Camera", 59_999)
        assertTrue(LibraryFilter(query = "example", duration = DurationFilter.SHORT).accepts(short, flag))
        assertFalse(LibraryFilter(duration = DurationFilter.MEDIUM).accepts(short, flag))
        assertTrue(LibraryFilter(duration = DurationFilter.MEDIUM).accepts(short.copy(durationMs = 60_000), flag))
        assertFalse(LibraryFilter(duration = DurationFilter.MEDIUM).accepts(short.copy(durationMs = 300_000), flag))
        assertTrue(LibraryFilter(duration = DurationFilter.LONG).accepts(short.copy(durationMs = 300_000), flag))
    }
    @Test fun hidingFavoritesAndFolderFilteringAreReadOnlyPredicates() {
        val video = Video("a", "Example.mp4", "Camera", 5_000)
        assertFalse(LibraryFilter().accepts(video, VideoFlag(hidden = true)))
        assertFalse(LibraryFilter(favorites = true).accepts(video, VideoFlag()))
        assertTrue(LibraryFilter(favorites = true).accepts(video, VideoFlag(favorite = true)))
        assertFalse(LibraryFilter(folder = "Other").accepts(video, VideoFlag()))
        assertTrue(LibraryFilter(folder = "Camera").accepts(video, VideoFlag()))
        assertEquals("Example.mp4", video.name)
    }
}
