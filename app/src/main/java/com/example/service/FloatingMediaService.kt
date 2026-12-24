package com.example.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.graphics.PixelFormat
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import androidx.core.app.NotificationCompat
import com.example.MainActivity
import com.example.R
import com.example.data.AppState
import com.example.data.OverlayPrefs
import com.example.data.OverlaySettings
import com.example.data.PermissionHelper
import com.example.data.ServiceRuntimeState
import com.example.overlay.FloatingOverlayView
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.lang.ref.WeakReference
import kotlin.math.ceil
import kotlin.math.roundToInt

class FloatingMediaService : Service() {

    companion object {
        const val CHANNEL_ID = "uncute_media_overlay"
        const val NOTIFICATION_ID = 1001

        const val ACTION_START = "com.uncute.floatingmediacontrol.ACTION_START"
        const val ACTION_TOGGLE_HIDE = "com.uncute.floatingmediacontrol.ACTION_TOGGLE_HIDE"
        const val ACTION_TOGGLE_CLICK_THROUGH = "com.uncute.floatingmediacontrol.ACTION_TOGGLE_CLICK_THROUGH"
        const val ACTION_RESET_POSITION = "com.uncute.floatingmediacontrol.ACTION_RESET_POSITION"
        const val ACTION_EXIT = "com.uncute.floatingmediacontrol.ACTION_EXIT"

        private const val TICK_INTERVAL_MS = 250L
        private var serviceRef: WeakReference<FloatingMediaService>? = null

        fun getInstance(): FloatingMediaService? = serviceRef?.get()

        fun start(context: Context) {
            val intent = Intent(context, FloatingMediaService::class.java).setAction(ACTION_START)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun sendAction(context: Context, action: String) {
            if (action == ACTION_EXIT) {
                AppShutdown.performExit(context)
                return
            }
            val intent = Intent(context, FloatingMediaService::class.java).setAction(action)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && AppState.runtime.value.isRunning) {
                context.startService(intent)
            }
        }

        fun stopOnly(context: Context) {
            context.stopService(Intent(context, FloatingMediaService::class.java))
        }
    }

    private lateinit var windowManager: WindowManager
    private lateinit var notificationManager: NotificationManager
    private var overlayView: FloatingOverlayView? = null
    private var layoutParams: WindowManager.LayoutParams? = null
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val handler = Handler(Looper.getMainLooper())

    private var isHidden = false
    private var isClickThrough = false
    private var isUserScrubbing = false
    private var isForegroundStarted = false
    private var lastNotificationKey = ""

    // Anchored start geometry for drift-free move and resize gestures
    private var moveAnchorX = 0
    private var moveAnchorY = 0
    private var resizeAnchorW = 0
    private var resizeAnchorH = 0

    private val tickRunnable = object : Runnable {
        override fun run() {
            val media = AppState.media.value
            if (!isHidden && !isUserScrubbing) {
                val pos = media.estimatedPositionMs(SystemClock.elapsedRealtime())
                overlayView?.applyMedia(media, pos)
            }
            if (media.isPlaying && !isHidden && !isUserScrubbing && overlayView != null) {
                handler.postDelayed(this, TICK_INTERVAL_MS)
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        serviceRef = WeakReference(this)
        windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        notificationManager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        OverlayPrefs.load(this)
        createNotificationChannel()
        startForegroundSafe()

        if (!PermissionHelper.canDrawOverlays(this)) {
            shutdownFromExit()
            return
        }

        MediaNotificationListenerService.requestRebindIfEnabled(this)
        MediaControllerHolder.attach(this)
        AppState.setRuntime(
            ServiceRuntimeState(isRunning = true, isHidden = isHidden, isClickThrough = isClickThrough)
        )
        createOverlay()
        observeState()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_TOGGLE_HIDE -> toggleHide()
            ACTION_TOGGLE_CLICK_THROUGH -> toggleClickThrough()
            ACTION_RESET_POSITION -> resetPosition()
            ACTION_EXIT -> {
                AppShutdown.performExit(this)
                return START_NOT_STICKY
            }
            ACTION_START, null -> {
                MediaControllerHolder.refresh(this)
                if (overlayView == null && PermissionHelper.canDrawOverlays(this)) {
                    createOverlay()
                }
            }
        }
        updateNotification(force = true)
        return START_STICKY
    }

    private fun startForegroundSafe() {
        if (isForegroundStarted) return
        val notif = buildNotification()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID,
                notif,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
            )
        } else {
            startForeground(NOTIFICATION_ID, notif)
        }
        isForegroundStarted = true
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.notif_channel_name),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = getString(R.string.notif_channel_desc)
                setShowBadge(false)
                enableLights(false)
                enableVibration(false)
                setSound(null, null)
            }
            notificationManager.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(): Notification {
        val statusParts = mutableListOf<String>()
        if (isHidden) statusParts.add(getString(R.string.notif_status_hidden))
        if (isClickThrough) statusParts.add(getString(R.string.notif_status_click_through))

        val openAppIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java)
                .putExtra(MainActivity.EXTRA_OPEN_UI, true)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val clickThroughIntent = servicePendingIntent(ACTION_TOGGLE_CLICK_THROUGH, 1)
        val hideIntent = servicePendingIntent(ACTION_TOGGLE_HIDE, 2)
        val exitIntent = PendingIntent.getBroadcast(
            this,
            3,
            Intent(this, ExitReceiver::class.java).setAction(ACTION_EXIT),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val clickThroughLabel = if (isClickThrough) {
            getString(R.string.notif_action_touchable)
        } else {
            getString(R.string.notif_action_click_through)
        }
        val hideLabel = if (isHidden) {
            getString(R.string.notif_action_show)
        } else {
            getString(R.string.notif_action_hide)
        }

        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notif_media)
            .setContentTitle(getString(R.string.app_name))
            .setContentIntent(openAppIntent)
            .setOngoing(true)
            .setSilent(true)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .addAction(0, clickThroughLabel, clickThroughIntent)
            .addAction(0, hideLabel, hideIntent)
            .addAction(0, getString(R.string.notif_action_exit), exitIntent)

        if (statusParts.isNotEmpty()) {
            builder.setContentText(statusParts.joinToString(" · "))
        }
        return builder.build()
    }

    private fun servicePendingIntent(action: String, requestCode: Int): PendingIntent {
        val intent = Intent(this, FloatingMediaService::class.java).setAction(action)
        return PendingIntent.getService(
            this,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun updateNotification(force: Boolean = false) {
        if (!isForegroundStarted) return
        val key = "$isHidden|$isClickThrough"
        if (!force && key == lastNotificationKey) return
        lastNotificationKey = key
        notificationManager.notify(NOTIFICATION_ID, buildNotification())
    }

    private fun screenBounds(): Pair<Int, Int> {
        val dm = resources.displayMetrics
        return Pair(dm.widthPixels, dm.heightPixels)
    }

    private fun dpToPx(dp: Int): Int = (dp * resources.displayMetrics.density).toInt()

    private fun createOverlay() {
        val settings = AppState.settings.value
        val (screenW, screenH) = screenBounds()
        val minHeightPx = FloatingOverlayView.computeMinHeightPx(this, settings)
        val widthPx = dpToPx(settings.widthDp).coerceIn(dpToPx(OverlayPrefs.MIN_WIDTH_DP), screenW)
        val heightPx = dpToPx(settings.heightDp).coerceIn(minHeightPx, screenH.coerceAtLeast(minHeightPx))

        val defaultX = ((screenW - widthPx) / 2).coerceAtLeast(0)
        val defaultY = dpToPx(120).coerceIn(0, (screenH - heightPx).coerceAtLeast(0))

        val initialX = if (settings.posX == Int.MIN_VALUE) defaultX else settings.posX.coerceIn(0, (screenW - widthPx).coerceAtLeast(0))
        val initialY = if (settings.posY == Int.MIN_VALUE) defaultY else settings.posY.coerceIn(0, (screenH - heightPx).coerceAtLeast(0))

        val windowType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }

        val lp = WindowManager.LayoutParams(
            widthPx,
            heightPx,
            windowType,
            baseFlags(isClickThrough),
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = initialX
            y = initialY
        }

        val view = FloatingOverlayView(
            context = this,
            isPreview = false,
            onRewind10 = { MediaControllerHolder.rewind10s() },
            onPrevious = { MediaControllerHolder.previous() },
            onPlayPause = { MediaControllerHolder.playPause() },
            onNext = { MediaControllerHolder.next() },
            onForward10 = { MediaControllerHolder.forward10s() },
            onSeekStart = {
                isUserScrubbing = true
                handler.removeCallbacks(tickRunnable)
            },
            onSeekEnd = { posMs ->
                isUserScrubbing = false
                MediaControllerHolder.seekTo(posMs)
                restartTickerIfPlaying()
            },
            onToggleFixed = {
                OverlayPrefs.update(this) { it.copy(isFixed = !it.isFixed) }
            },
            onOpenUi = {
                startActivity(
                    Intent(this, MainActivity::class.java)
                        .putExtra(MainActivity.EXTRA_OPEN_UI, true)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                )
            },
            onMoveStart = {
                layoutParams?.let {
                    moveAnchorX = it.x
                    moveAnchorY = it.y
                }
            },
            onMoveBy = { totalDx, totalDy -> handleMoveBy(totalDx, totalDy) },
            onMoveFinished = { persistCurrentPosition() },
            onResizeStart = {
                layoutParams?.let {
                    resizeAnchorW = it.width
                    resizeAnchorH = it.height
                }
            },
            onResizeBy = { totalDx, totalDy -> handleResizeBy(totalDx, totalDy) },
            onResizeFinished = { persistCurrentSizeAndPosition() },
        )

        view.applySettings(settings, isClickThrough)
        view.visibility = if (isHidden) View.GONE else View.VISIBLE
        val media = AppState.media.value
        view.applyMedia(media, media.estimatedPositionMs(SystemClock.elapsedRealtime()))

        try {
            windowManager.addView(view, lp)
            overlayView = view
            layoutParams = lp
            restartTickerIfPlaying()
        } catch (_: Exception) {
            stopSelf()
        }
    }

    private fun baseFlags(clickThrough: Boolean): Int {
        var flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
            WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED
        if (clickThrough) {
            flags = flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        }
        return flags
    }

    private fun handleMoveBy(totalDx: Int, totalDy: Int) {
        val lp = layoutParams ?: return
        val view = overlayView ?: return
        val (screenW, screenH) = screenBounds()
        val targetX = (moveAnchorX + totalDx).coerceIn(0, (screenW - lp.width).coerceAtLeast(0))
        val targetY = (moveAnchorY + totalDy).coerceIn(0, (screenH - lp.height).coerceAtLeast(0))
        if (lp.x == targetX && lp.y == targetY) return
        lp.x = targetX
        lp.y = targetY
        try {
            windowManager.updateViewLayout(view, lp)
        } catch (_: Exception) {
        }
    }

    private fun persistCurrentPosition() {
        val lp = layoutParams ?: return
        OverlayPrefs.update(this) { it.copy(posX = lp.x, posY = lp.y) }
    }

    private fun handleResizeBy(totalDx: Int, totalDy: Int) {
        val lp = layoutParams ?: return
        val view = overlayView ?: return
        val (screenW, screenH) = screenBounds()
        val minW = dpToPx(OverlayPrefs.MIN_WIDTH_DP)
        val maxW = minOf(dpToPx(OverlayPrefs.MAX_WIDTH_DP), screenW).coerceAtLeast(minW)
        val minH = view.minRequiredHeightPx()
        val maxH = minOf(dpToPx(OverlayPrefs.MAX_HEIGHT_DP), screenH).coerceAtLeast(minH)

        val targetW = (resizeAnchorW + totalDx).coerceIn(minW, maxW)
        val targetH = (resizeAnchorH + totalDy).coerceIn(minH, maxH)
        val targetX = lp.x.coerceIn(0, (screenW - targetW).coerceAtLeast(0))
        val targetY = lp.y.coerceIn(0, (screenH - targetH).coerceAtLeast(0))

        if (lp.width == targetW && lp.height == targetH && lp.x == targetX && lp.y == targetY) return
        lp.width = targetW
        lp.height = targetH
        lp.x = targetX
        lp.y = targetY
        try {
            windowManager.updateViewLayout(view, lp)
        } catch (_: Exception) {
        }
    }

    private fun persistCurrentSizeAndPosition() {
        val lp = layoutParams ?: return
        val density = resources.displayMetrics.density
        val minHDp = overlayView?.let { ceil(it.minRequiredHeightPx() / density).toInt() }
            ?: OverlayPrefs.MIN_HEIGHT_DP
        val wDp = (lp.width / density).roundToInt().coerceIn(OverlayPrefs.MIN_WIDTH_DP, OverlayPrefs.MAX_WIDTH_DP)
        val hDp = (lp.height / density).roundToInt().coerceIn(minHDp, maxOf(OverlayPrefs.MAX_HEIGHT_DP, minHDp))
        OverlayPrefs.update(this) {
            it.copy(widthDp = wDp, heightDp = hDp, posX = lp.x, posY = lp.y)
        }
    }

    private fun observeState() {
        serviceScope.launch {
            AppState.settings.collect { settings ->
                applyOverlaySettings(settings)
            }
        }
        serviceScope.launch {
            AppState.media.collect { media ->
                val pos = media.estimatedPositionMs(SystemClock.elapsedRealtime())
                if (!isUserScrubbing) {
                    overlayView?.applyMedia(media, pos)
                }
                restartTickerIfPlaying()
            }
        }
    }

    private fun applyOverlaySettings(settings: OverlaySettings) {
        val view = overlayView ?: return
        val lp = layoutParams ?: return
        view.applySettings(settings, isClickThrough)

        val (screenW, screenH) = screenBounds()
        val minH = view.minRequiredHeightPx()
        val targetW = dpToPx(settings.widthDp).coerceIn(dpToPx(OverlayPrefs.MIN_WIDTH_DP), screenW)
        val targetH = dpToPx(settings.heightDp).coerceIn(minH, screenH.coerceAtLeast(minH))
        var layoutChanged = false
        if (lp.width != targetW) {
            lp.width = targetW
            layoutChanged = true
        }
        if (lp.height != targetH) {
            lp.height = targetH
            layoutChanged = true
        }
        val desiredX = if (settings.posX == Int.MIN_VALUE) {
            ((screenW - lp.width) / 2).coerceAtLeast(0)
        } else {
            settings.posX.coerceIn(0, (screenW - lp.width).coerceAtLeast(0))
        }
        val desiredY = if (settings.posY == Int.MIN_VALUE) {
            dpToPx(120).coerceIn(0, (screenH - lp.height).coerceAtLeast(0))
        } else {
            settings.posY.coerceIn(0, (screenH - lp.height).coerceAtLeast(0))
        }
        // Only snap position from settings changes when not actively dragging/resizing
        if (settings.posX != Int.MIN_VALUE && lp.x != desiredX) {
            lp.x = desiredX
            layoutChanged = true
        } else if (lp.x > (screenW - lp.width).coerceAtLeast(0)) {
            lp.x = (screenW - lp.width).coerceAtLeast(0)
            layoutChanged = true
        }
        if (settings.posY != Int.MIN_VALUE && lp.y != desiredY) {
            lp.y = desiredY
            layoutChanged = true
        } else if (lp.y > (screenH - lp.height).coerceAtLeast(0)) {
            lp.y = (screenH - lp.height).coerceAtLeast(0)
            layoutChanged = true
        }

        if (layoutChanged) {
            try {
                windowManager.updateViewLayout(view, lp)
            } catch (_: Exception) {
            }
        }
    }

    private fun toggleHide() {
        isHidden = !isHidden
        overlayView?.visibility = if (isHidden) View.GONE else View.VISIBLE
        if (isHidden) {
            handler.removeCallbacks(tickRunnable)
        } else {
            val media = AppState.media.value
            overlayView?.applyMedia(media, media.estimatedPositionMs(SystemClock.elapsedRealtime()))
            restartTickerIfPlaying()
        }
        AppState.setRuntime(AppState.runtime.value.copy(isHidden = isHidden))
        updateNotification(force = true)
    }

    private fun toggleClickThrough() {
        isClickThrough = !isClickThrough
        val view = overlayView
        val lp = layoutParams
        if (view != null && lp != null) {
            lp.flags = baseFlags(isClickThrough)
            view.applySettings(AppState.settings.value, isClickThrough)
            try {
                windowManager.updateViewLayout(view, lp)
            } catch (_: Exception) {
            }
        }
        AppState.setRuntime(AppState.runtime.value.copy(isClickThrough = isClickThrough))
        updateNotification(force = true)
    }

    private fun resetPosition() {
        val view = overlayView ?: return
        val lp = layoutParams ?: return
        val (screenW, screenH) = screenBounds()
        lp.x = ((screenW - lp.width) / 2).coerceAtLeast(0)
        lp.y = dpToPx(120).coerceIn(0, (screenH - lp.height).coerceAtLeast(0))
        try {
            windowManager.updateViewLayout(view, lp)
        } catch (_: Exception) {
        }
        OverlayPrefs.update(this) { it.copy(posX = lp.x, posY = lp.y) }
    }

    private fun restartTickerIfPlaying() {
        handler.removeCallbacks(tickRunnable)
        if (AppState.media.value.isPlaying && !isHidden && !isUserScrubbing && overlayView != null) {
            handler.postDelayed(tickRunnable, TICK_INTERVAL_MS)
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        applyOverlaySettings(AppState.settings.value)
    }

    private fun removeOverlay() {
        handler.removeCallbacks(tickRunnable)
        overlayView?.let { view ->
            try {
                windowManager.removeView(view)
            } catch (_: Exception) {
            }
        }
        overlayView = null
        layoutParams = null
    }

    fun shutdownFromExit() {
        if (serviceRef?.get() === this) {
            serviceRef = null
        }
        removeOverlay()
        handler.removeCallbacksAndMessages(null)
        serviceScope.cancel()
        if (isForegroundStarted) {
            try {
                stopForeground(STOP_FOREGROUND_REMOVE)
            } catch (_: Exception) {
            }
            isForegroundStarted = false
        }
        try {
            notificationManager.cancel(NOTIFICATION_ID)
        } catch (_: Exception) {
        }
        AppState.setRuntime(ServiceRuntimeState(isRunning = false, isHidden = false, isClickThrough = false))
        stopSelf()
    }

    override fun onDestroy() {
        if (serviceRef?.get() === this) {
            serviceRef = null
        }
        removeOverlay()
        handler.removeCallbacksAndMessages(null)
        serviceScope.cancel()
        isForegroundStarted = false
        AppState.setRuntime(ServiceRuntimeState(isRunning = false, isHidden = false, isClickThrough = false))
        super.onDestroy()
    }
}
