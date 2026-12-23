package dev.offlinescroll.data

import android.Manifest
import android.app.Application
import android.content.pm.ApplicationInfo
import android.content.pm.ProviderInfo
import android.content.pm.PackageInfo
import androidx.test.core.app.ApplicationProvider
import android.content.Intent
import android.net.Uri
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class MediaAccessTest {
    private lateinit var app: Application
    private lateinit var media: LocalMedia
    private val video = Video("content://media/external/video/media/1", "Sample.mp4", "Camera", 12_000)
    @Before fun setup() {
        app = ApplicationProvider.getApplicationContext()
        val provider = ProviderInfo().apply {
            authority = "media"; name = "LocalMediaCacheProvider"; packageName = "com.android.providers.media"; enabled = true
            applicationInfo = ApplicationInfo().also { it.packageName = packageName; it.flags = ApplicationInfo.FLAG_SYSTEM }
        }
        shadowOf(app.packageManager).installPackage(PackageInfo().apply {
            packageName = provider.packageName; applicationInfo = provider.applicationInfo; providers = arrayOf(provider)
        })
        shadowOf(app.packageManager).addOrUpdateProvider(provider)
        shadowOf(app).denyPermissions(Manifest.permission.READ_MEDIA_VIDEO, Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED)
        media = LocalMedia(app)
    }
    @Test fun permissionReflectsCurrentSelection() {
        assertEquals(Access.DENIED, media.access())
        shadowOf(app).grantPermissions(Manifest.permission.READ_MEDIA_VIDEO)
        assertEquals(Access.FULL, media.access())
        shadowOf(app).denyPermissions(Manifest.permission.READ_MEDIA_VIDEO)
        shadowOf(app).grantPermissions(Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED)
        assertEquals(Access.PARTIAL, media.access())
    }
    @Test fun shareGrantsReadAccessToExactlyOneVideo() {
        val uri = Uri.parse(video.key)
        val send = videoSendIntent(uri, video.name, "video/mp4")
        assertEquals(Intent.ACTION_SEND, send.action)
        assertEquals("video/mp4", send.type)
        assertEquals(uri, send.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java))
        assertEquals(1, send.clipData!!.itemCount)
        assertEquals(uri, send.clipData!!.getItemAt(0).uri)
        assertEquals(Intent.FLAG_GRANT_READ_URI_PERMISSION, send.flags)
    }
    @Test fun galleryPermissionNeverMakesRemoteUrisLocal() {
        shadowOf(app).grantPermissions(Manifest.permission.READ_MEDIA_VIDEO)
        assertTrue(media.trusted(Uri.parse(video.key)))
        assertFalse(media.trusted(Uri.parse("https://example.invalid/movie.mp4")))
    }
}
