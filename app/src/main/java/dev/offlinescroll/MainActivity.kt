package dev.offlinescroll

import android.Manifest
import android.animation.ValueAnimator
import android.content.Context
import android.view.animation.DecelerateInterpolator
import androidx.activity.enableEdgeToEdge
import androidx.activity.SystemBarStyle
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import dev.offlinescroll.ui.AppScreen
import dev.offlinescroll.ui.OfflineTheme

class MainActivity : ComponentActivity() {
    private val model: AppViewModel by viewModels()
    private var thermalListener: PowerManager.OnThermalStatusChangedListener? = null
    private val handler = android.os.Handler(android.os.Looper.getMainLooper())
    private val refreshGallery = Runnable { if (model.state.value.preferences.gallery) model.refresh() }
    private val galleryObserver = object : android.database.ContentObserver(handler) {
        override fun onChange(selfChange: Boolean) {
            handler.removeCallbacks(refreshGallery)
            handler.postDelayed(refreshGallery, 450)
        }
    }
    private var observing = false
    private val permission = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        model.permissionResult()
    }
    private val chooser = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode != RESULT_OK) return@registerForActivityResult
        val data = result.data ?: return@registerForActivityResult
        val uris = buildList {
            data.clipData?.let { clip -> for (index in 0 until clip.itemCount) clip.getItemAt(index).uri?.let { add(it) } }
            data.data?.let { add(it) }
        }.distinct()
        if (uris.isNotEmpty()) model.selectSources(uris)
    }

    override fun attachBaseContext(newBase: Context) = super.attachBaseContext(AppLanguage.attach(newBase))

    override fun onCreate(savedInstanceState: Bundle?) {
        val splash = installSplashScreen()
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(navigationBarStyle = SystemBarStyle.auto(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT))
        if (Build.VERSION.SDK_INT >= 29) window.isNavigationBarContrastEnforced = false
        // Media discovery never gates the system splash.
        splash.setKeepOnScreenCondition { !model.state.value.loaded }
        if (savedInstanceState == null) splash.setOnExitAnimationListener { starting ->
            if (!ValueAnimator.areAnimatorsEnabled()) {
                starting.remove()
            } else {
                starting.iconView.animate().scaleX(0.94f).scaleY(0.94f).translationY(-8f * resources.displayMetrics.density)
                    .setDuration(180).setInterpolator(DecelerateInterpolator())
                starting.view.animate().alpha(0f).setDuration(180).setInterpolator(DecelerateInterpolator())
                    .withEndAction { starting.remove() }
            }
        }
        setContent {
            AppScreen(model, onChoose = ::choose, onBrowse = ::requestVideos,
                onAndroidSettings = {
                    startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
                },
                onClear = {
                    model.clear {
                        AppLanguage.clear(this)
                        if (Build.VERSION.SDK_INT >= 33) {
                            revokeSelfPermissionsOnKill(when {
                                Build.VERSION.SDK_INT >= 34 -> listOf(Manifest.permission.READ_MEDIA_VIDEO,
                                    Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED)
                                else -> listOf(Manifest.permission.READ_MEDIA_VIDEO)
                            })
                        }
                    }
                })
        }
    }

    override fun onResume() {
        super.onResume()
        try {
            contentResolver.registerContentObserver(android.provider.MediaStore.Video.Media.EXTERNAL_CONTENT_URI, true, galleryObserver)
            observing = true
        } catch (_: SecurityException) { }
        (application as OfflineScrollApplication).foreground()
        model.setForeground(true)
        if (Build.VERSION.SDK_INT >= 29) {
            val power = getSystemService(PowerManager::class.java) ?: return
            val listener = PowerManager.OnThermalStatusChangedListener { status ->
                (application as OfflineScrollApplication).thermalChanged(status >= PowerManager.THERMAL_STATUS_MODERATE)
            }
            thermalListener = listener
            try { power.addThermalStatusListener(mainExecutor, listener) }
            catch (_: RuntimeException) { thermalListener = null }
        }
    }

    override fun onPause() {
        if (Build.VERSION.SDK_INT >= 29) thermalListener?.let {
            try { getSystemService(PowerManager::class.java)?.removeThermalStatusListener(it) }
            catch (_: RuntimeException) { /* Thermal monitoring is optional on incomplete system services. */ }
            thermalListener = null
        }
        if (observing) { contentResolver.unregisterContentObserver(galleryObserver); observing = false }
        handler.removeCallbacks(refreshGallery)
        model.setForeground(false)
        super.onPause()
    }

    private fun requestVideos() {
        permission.launch(when {
            Build.VERSION.SDK_INT >= 34 -> arrayOf(Manifest.permission.READ_MEDIA_VIDEO, Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED)
            Build.VERSION.SDK_INT >= 33 -> arrayOf(Manifest.permission.READ_MEDIA_VIDEO)
            else -> arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
        })
    }

    private fun choose() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "video/*"
            putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
            putExtra(Intent.EXTRA_LOCAL_ONLY, true)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
        }
        try { chooser.launch(intent) }
        catch (_: android.content.ActivityNotFoundException) {
            android.widget.Toast.makeText(this, R.string.picker_missing, android.widget.Toast.LENGTH_SHORT).show()
        }
    }
}
