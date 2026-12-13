package com.example.tourguide

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat

class MainActivity : ComponentActivity() {

    private val vm: TourViewModel by viewModels()

    // Only ask for "All files access" once per launch, so declining can never trap the screen.
    private var askedStorageAccess = false

    private val permissionRequest = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        vm.reloadContent()
        if (hasFineLocation()) vm.startLocation() else vm.setLocationDenied()
        askForAllFilesAccessIfNeeded()
    }

    // The microphone is only asked for when the translator is switched on for the first time.
    private val micRequest = registerForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) vm.setTranslator(true) else vm.reportTranslatorMessage("The translator needs permission to use the microphone")
    }

    private fun toggleTranslator() {
        when {
            vm.state.value.translatorOn -> vm.setTranslator(false)
            granted(Manifest.permission.RECORD_AUDIO) -> vm.setTranslator(true)
            else -> micRequest.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // The tablet is used hands-on during a tour: never let the screen sleep.
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setContent {
            TourTheme {
                val state by vm.state.collectAsState()
                TourScreen(
                    state,
                    onOpen = vm::openScreen,
                    onClose = vm::closeScreen,
                    onTogglePause = vm::togglePause,
                    onSkip = vm::skip,
                    onSelectLanguage = vm::setLanguage,
                    onToggleTranslator = ::toggleTranslator,
                    onTranslatorSettings = vm::updateTranslatorSettings,
                    onResetTranslatorUsage = vm::resetTranslatorUsage
                )
            }
        }
    }

    override fun onStart() {
        super.onStart()
        vm.setForeground(true)
        vm.reloadContent()
        vm.syncContent()
        if (hasFineLocation()) vm.startLocation()

        val missing = missingPermissions()
        if (missing.isNotEmpty()) {
            permissionRequest.launch(missing.toTypedArray())
        } else {
            askForAllFilesAccessIfNeeded()
        }
    }

    override fun onStop() {
        vm.setForeground(false)
        vm.stopLocation()
        super.onStop()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) hideSystemBars()
    }

    private fun hasFineLocation() = granted(Manifest.permission.ACCESS_FINE_LOCATION)

    private fun granted(permission: String) =
        ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED

    /** Location, plus (before Android 11) permission to read the Download folder while no content is installed. */
    private fun missingPermissions(): List<String> {
        val missing = mutableListOf<String>()
        if (!hasFineLocation()) {
            missing += Manifest.permission.ACCESS_FINE_LOCATION
            missing += Manifest.permission.ACCESS_COARSE_LOCATION
        }
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R &&
            !ContentRepository.hasInstalled(this) &&
            !granted(Manifest.permission.READ_EXTERNAL_STORAGE)
        ) {
            missing += Manifest.permission.READ_EXTERNAL_STORAGE
        }
        return missing
    }

    /**
     * Android 11+: reading content.zip from the Download folder needs "All files access", which
     * can only be granted in Settings. Open that page once, and only while no content is installed
     * and the permission is missing (i.e. during setup), never for tourists.
     */
    private fun askForAllFilesAccessIfNeeded() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
        if (askedStorageAccess) return
        if (ContentRepository.hasInstalled(this) || ContentRepository.hasSharedStorageAccess(this)) return
        askedStorageAccess = true
        try {
            startActivity(
                Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:$packageName"))
            )
        } catch (e: Exception) {
            try {
                startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
            } catch (_: Exception) {
                // No settings page available; content.zip can still go in the app's own folder.
            }
        }
    }

    private fun hideSystemBars() {
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller.hide(WindowInsetsCompat.Type.systemBars())
    }
}
