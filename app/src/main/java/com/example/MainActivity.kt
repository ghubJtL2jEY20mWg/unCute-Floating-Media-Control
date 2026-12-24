package com.example

import android.Manifest
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.AppState
import com.example.data.OverlayPrefs
import com.example.data.PermissionHelper
import com.example.service.AppShutdown
import com.example.service.FloatingMediaService
import com.example.service.MediaControllerHolder
import com.example.service.MediaNotificationListenerService
import com.example.ui.MainScreen
import com.example.ui.PermissionStatus
import com.example.ui.theme.UnCuteTheme
import kotlinx.coroutines.delay

class MainActivity : ComponentActivity() {

    companion object {
        const val EXTRA_OPEN_UI = "com.uncute.floatingmediacontrol.EXTRA_OPEN_UI"
    }

    private var permissionsState by mutableStateOf(
        PermissionStatus(
            overlayGranted = false,
            notificationAccessGranted = false,
            postNotificationsGranted = false,
        )
    )
    private var toastMessage by mutableStateOf<String?>(null)
    private var toastCounter by mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val loaded = OverlayPrefs.load(this)
        val openUiExplicitly = intent?.getBooleanExtra(EXTRA_OPEN_UI, false) == true

        MediaNotificationListenerService.requestRebindIfEnabled(this)

        // Headless launch: start overlay directly from cold start without inflating Compose UI
        if (!openUiExplicitly && loaded.autoStart && PermissionHelper.canDrawOverlays(this)) {
            if (!AppState.runtime.value.isRunning) {
                FloatingMediaService.start(this)
            }
            finishAndRemoveTaskSafely()
            @Suppress("DEPRECATION")
            overridePendingTransition(0, 0)
            return
        }

        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.BLACK),
            navigationBarStyle = SystemBarStyle.dark(Color.BLACK),
        )
        AppState.attachActivity(this)
        refreshPermissions()

        if (loaded.autoStart && PermissionHelper.canDrawOverlays(this) && !AppState.runtime.value.isRunning) {
            FloatingMediaService.start(this)
        }

        setContent {
            val settings by AppState.settings.collectAsStateWithLifecycle()
            val presets by AppState.presets.collectAsStateWithLifecycle()
            val media by AppState.media.collectAsStateWithLifecycle()
            val sessions by AppState.sessions.collectAsStateWithLifecycle()
            val autoSelectSession by AppState.autoSelectSession.collectAsStateWithLifecycle()
            val runtime by AppState.runtime.collectAsStateWithLifecycle()

            val postNotifLauncher = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.RequestPermission(),
            ) {
                refreshPermissions()
            }

            // Auto-dismiss brief toast after 1 second
            LaunchedEffect(toastCounter) {
                if (toastMessage != null) {
                    delay(1000L)
                    toastMessage = null
                }
            }

            UnCuteTheme {
                MainScreen(
                    settings = settings,
                    presets = presets,
                    media = media,
                    sessions = sessions,
                    autoSelectSession = autoSelectSession,
                    runtime = runtime,
                    permissions = permissionsState,
                    toastMessage = toastMessage,
                    onToggleOverlay = {
                        if (runtime.isRunning) {
                            FloatingMediaService.stopOnly(this)
                            showToast(getString(R.string.toast_stopped))
                        } else if (!PermissionHelper.canDrawOverlays(this)) {
                            showToast(getString(R.string.toast_grant_overlay))
                            PermissionHelper.openOverlaySettings(this)
                        } else {
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                                !PermissionHelper.hasPostNotifications(this)
                            ) {
                                postNotifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                            }
                            FloatingMediaService.start(this)
                            showToast(getString(R.string.toast_started))
                        }
                    },
                    onToggleHide = {
                        if (!runtime.isRunning) return@MainScreen
                        val nextHidden = !runtime.isHidden
                        FloatingMediaService.sendAction(this, FloatingMediaService.ACTION_TOGGLE_HIDE)
                        showToast(getString(if (nextHidden) R.string.toast_hidden else R.string.toast_shown))
                    },
                    onToggleClickThrough = {
                        if (!runtime.isRunning) return@MainScreen
                        val nextCt = !runtime.isClickThrough
                        FloatingMediaService.sendAction(this, FloatingMediaService.ACTION_TOGGLE_CLICK_THROUGH)
                        showToast(
                            getString(
                                if (nextCt) R.string.toast_click_through_on else R.string.toast_click_through_off
                            )
                        )
                    },
                    onResetPosition = {
                        OverlayPrefs.update(this) { it.copy(posX = Int.MIN_VALUE, posY = Int.MIN_VALUE) }
                        if (runtime.isRunning) {
                            FloatingMediaService.sendAction(this, FloatingMediaService.ACTION_RESET_POSITION)
                        }
                        showToast(getString(R.string.toast_reset_pos))
                    },
                    onExitApp = {
                        exitCompletely()
                    },
                    onSelectSession = { tokenKey ->
                        MediaControllerHolder.selectSession(tokenKey)
                        if (tokenKey == null) {
                            showToast(getString(R.string.toast_media_auto))
                        } else {
                            val chosen = sessions.firstOrNull { it.tokenKey == tokenKey }
                            if (chosen != null) {
                                showToast(chosen.appName)
                            }
                        }
                    },
                    onRequestOverlayPermission = {
                        PermissionHelper.openOverlaySettings(this)
                    },
                    onRequestNotificationAccess = {
                        PermissionHelper.openNotificationListenerSettings(this)
                    },
                    onRequestPostNotifications = {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                            !PermissionHelper.hasPostNotifications(this)
                        ) {
                            postNotifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        }
                    },
                    onUpdateSettings = { transform ->
                        OverlayPrefs.update(this, transform)
                    },
                    onSavePreset = { name ->
                        val saved = OverlayPrefs.savePreset(this, name, AppState.settings.value)
                        showToast("${getString(R.string.toast_preset_saved)}: ${saved.name}")
                    },
                    onApplyPreset = { preset ->
                        OverlayPrefs.update(this) { current -> preset.applyTo(current) }
                        showToast("${getString(R.string.toast_preset_applied)}: ${preset.name}")
                    },
                    onDeletePreset = { preset ->
                        OverlayPrefs.deletePreset(this, preset.id)
                        showToast(getString(R.string.toast_preset_deleted))
                    },
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        AppState.attachActivity(this)
        refreshPermissions()
        MediaNotificationListenerService.requestRebindIfEnabled(this)
        MediaControllerHolder.refresh(this)
    }

    override fun onDestroy() {
        AppState.detachActivity(this)
        super.onDestroy()
    }

    private fun refreshPermissions() {
        permissionsState = PermissionStatus(
            overlayGranted = PermissionHelper.canDrawOverlays(this),
            notificationAccessGranted = PermissionHelper.isNotificationListenerEnabled(this),
            postNotificationsGranted = PermissionHelper.hasPostNotifications(this),
        )
    }

    private fun showToast(message: String) {
        toastMessage = message
        toastCounter++
    }

    private fun finishAndRemoveTaskSafely() {
        if (isFinishing || isDestroyed) return
        try {
            finishAndRemoveTask()
        } catch (_: Exception) {
            finish()
        }
    }

    private fun exitCompletely() {
        AppShutdown.performExit(this)
        finishAndRemoveTaskSafely()
    }
}
