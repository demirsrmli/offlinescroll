package dev.offlinescroll.data

import android.Manifest
import android.graphics.Paint
import android.os.Build
import androidx.test.core.app.ApplicationProvider
import dev.offlinescroll.OfflineScrollApplication
import dev.offlinescroll.R
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [26, 33, 34, 35, 36])
class PlatformCompatibilityTest {
    @Test fun scopeTracksPermissionChanges() {
        val app = ApplicationProvider.getApplicationContext<OfflineScrollApplication>()
        val shadow = shadowOf(app)
        val permission = if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_VIDEO else Manifest.permission.READ_EXTERNAL_STORAGE
        val selected = Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED
        shadow.denyPermissions(permission, selected)
        assertEquals(Access.DENIED, app.media.access())
        shadow.grantPermissions(permission)
        assertEquals(Access.FULL, app.media.access())
        shadow.denyPermissions(permission)
        if (Build.VERSION.SDK_INT >= 34) {
            shadow.grantPermissions(selected)
            assertEquals(Access.PARTIAL, app.media.access())
            shadow.denyPermissions(selected)
        }
        assertEquals(Access.DENIED, app.media.access())
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun offlineFontLoadsAndRendersTurkishGlyphs() {
        val app = ApplicationProvider.getApplicationContext<OfflineScrollApplication>()
        val paint = Paint().apply {
            typeface = app.resources.getFont(R.font.dm_sans)
            textSize = 20f
        }
        for (letter in "ğĞşŞıİüÜçÇöÖ") assertTrue("Missing $letter", paint.hasGlyph(letter.toString()))
        assertTrue(paint.measureText("OfflineScroll") > 0f)
        val license = app.assets.open("licenses/DM-Sans-OFL.txt").bufferedReader().use { it.readText() }
        assertTrue(license.startsWith("Copyright 2014 The DM Sans Project Authors"))
        assertTrue(license.contains("SIL OPEN FONT LICENSE Version 1.1"))
    }
}
