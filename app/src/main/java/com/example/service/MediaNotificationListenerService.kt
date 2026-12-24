package com.example.service

import android.app.Notification
import android.content.ComponentName
import android.content.Context
import android.content.pm.ApplicationInfo
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSession
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import androidx.core.os.BundleCompat
import com.example.data.AppState
import com.example.data.MediaPlaybackState
import com.example.data.MediaSessionOption
import com.example.data.PermissionHelper
import java.lang.ref.WeakReference

object MediaControllerHolder {
    private const val SEEK_STEP_MS = 10_000L

    private class SessionEntry(
        val key: String,
        val controller: MediaController,
        val callback: MediaController.Callback,
    )

    private var appContext: Context? = null
    private var activeController: MediaController? = null
    private var userSelectedToken: MediaSession.Token? = null
    private var sessionManager: MediaSessionManager? = null
    private var listenerComponent: ComponentName? = null
    private val mainHandler = Handler(Looper.getMainLooper())
    private var lastControllers: List<MediaController> = emptyList()
    private val sessionEntries = LinkedHashMap<MediaSession.Token, SessionEntry>()
    private val appLabelCache = HashMap<String, String>()
    private var nextSessionSeq = 0L

    private val sessionsChangedListener =
        MediaSessionManager.OnActiveSessionsChangedListener { controllers ->
            updateControllers(controllers.orEmpty())
        }

    fun attach(context: Context) {
        if (!PermissionHelper.isNotificationListenerEnabled(context)) {
            detach()
            return
        }
        val appCtx = context.applicationContext
        appContext = appCtx
        val component = ComponentName(appCtx, MediaNotificationListenerService::class.java)
        val manager = appCtx.getSystemService(Context.MEDIA_SESSION_SERVICE) as? MediaSessionManager
            ?: return

        if (sessionManager === manager && listenerComponent == component) {
            refreshInternal()
            return
        }

        detach()
        appContext = appCtx
        sessionManager = manager
        listenerComponent = component
        try {
            manager.addOnActiveSessionsChangedListener(sessionsChangedListener, component, mainHandler)
            refreshInternal()
        } catch (_: SecurityException) {
            detach()
        }
    }

    fun refresh(context: Context) {
        if (sessionManager == null) {
            attach(context)
        } else {
            appContext = context.applicationContext
            refreshInternal()
        }
    }

    fun selectSession(tokenKey: String?) {
        if (tokenKey == null) {
            userSelectedToken = null
        } else {
            val match = sessionEntries.entries.firstOrNull { it.value.key == tokenKey } ?: return
            userSelectedToken = match.key
        }
        AppState.setAutoSelectSession(userSelectedToken == null)
        recomputeActiveAndPublish()
    }

    private fun refreshInternal() {
        val manager = sessionManager ?: return
        val component = listenerComponent ?: return
        try {
            updateControllers(manager.getActiveSessions(component))
        } catch (_: SecurityException) {
            clearAllSessions()
        }
    }

    private fun updateControllers(controllers: List<MediaController>) {
        lastControllers = controllers
        val liveTokens = HashSet<MediaSession.Token>(controllers.size)

        // Add or update active session callbacks
        controllers.forEach { controller ->
            val token = controller.sessionToken
            liveTokens.add(token)
            if (!sessionEntries.containsKey(token)) {
                val key = "${controller.packageName.orEmpty()}#${++nextSessionSeq}"
                val callback = object : MediaController.Callback() {
                    override fun onMetadataChanged(metadata: MediaMetadata?) {
                        recomputeActiveAndPublish()
                    }

                    override fun onPlaybackStateChanged(state: PlaybackState?) {
                        recomputeActiveAndPublish()
                    }

                    override fun onSessionDestroyed() {
                        removeEntry(token)
                        if (userSelectedToken == token) {
                            userSelectedToken = null
                        }
                        if (activeController?.sessionToken == token) {
                            activeController = null
                        }
                        lastControllers = lastControllers.filterNot { it.sessionToken == token }
                        refreshInternal()
                    }
                }
                try {
                    controller.registerCallback(callback, mainHandler)
                } catch (_: Exception) {
                }
                sessionEntries[token] = SessionEntry(key, controller, callback)
            }
        }

        // Unregister callbacks for sessions that are no longer present
        val staleTokens = sessionEntries.keys.filterNot { it in liveTokens }
        staleTokens.forEach { removeEntry(it) }

        // If user's pinned session disappeared, return to auto mode
        if (userSelectedToken != null && userSelectedToken !in liveTokens) {
            userSelectedToken = null
        }

        AppState.setAutoSelectSession(userSelectedToken == null)
        recomputeActiveAndPublish()
    }

    private fun removeEntry(token: MediaSession.Token) {
        val removed = sessionEntries.remove(token) ?: return
        try {
            removed.controller.unregisterCallback(removed.callback)
        } catch (_: Exception) {
        }
    }

    private fun recomputeActiveAndPublish() {
        if (lastControllers.isEmpty()) {
            activeController = null
            AppState.setSessions(emptyList())
            AppState.setAutoSelectSession(true)
            AppState.setMedia(MediaPlaybackState())
            return
        }

        val pinned = userSelectedToken?.let { token ->
            lastControllers.firstOrNull { it.sessionToken == token }
        }
        val preferred = pinned ?: pickBestController(lastControllers)
        activeController = preferred

        val selectedToken = preferred.sessionToken
        val options = lastControllers.map { controller ->
            val token = controller.sessionToken
            val entryKey = sessionEntries[token]?.key ?: controller.packageName.orEmpty()
            val pkg = controller.packageName.orEmpty()
            val (title, artist) = extractTitleArtist(controller)
            MediaSessionOption(
                tokenKey = entryKey,
                packageName = pkg,
                appName = resolveAppName(controller, pkg),
                title = title,
                artist = artist,
                isPlaying = isPlayingState(controller.playbackState?.state),
                isSelected = token == selectedToken,
            )
        }.sortedWith(
            compareByDescending<MediaSessionOption> { it.isSelected }
                .thenByDescending { it.isPlaying }
                .thenByDescending { it.artistTitleText.isNotEmpty() }
                .thenBy { it.appName.lowercase() }
        )

        AppState.setSessions(options)
        AppState.setAutoSelectSession(userSelectedToken == null)
        pushState(preferred)
    }

    private fun pickBestController(controllers: List<MediaController>): MediaController {
        return controllers.firstOrNull { isPlayingState(it.playbackState?.state) }
            ?: controllers.firstOrNull { it.playbackState?.state == PlaybackState.STATE_BUFFERING }
            ?: controllers.firstOrNull { it.playbackState?.state == PlaybackState.STATE_PAUSED && hasMetadata(it) }
            ?: controllers.firstOrNull { it.sessionToken == activeController?.sessionToken }
            ?: controllers.firstOrNull { hasMetadata(it) }
            ?: controllers.first()
    }

    fun detach() {
        mainHandler.removeCallbacksAndMessages(null)
        sessionManager?.let { manager ->
            try {
                manager.removeOnActiveSessionsChangedListener(sessionsChangedListener)
            } catch (_: Exception) {
            }
        }
        sessionManager = null
        listenerComponent = null
        appContext = null
        appLabelCache.clear()
        clearAllSessions()
    }

    private fun clearAllSessions() {
        sessionEntries.values.forEach { entry ->
            try {
                entry.controller.unregisterCallback(entry.callback)
            } catch (_: Exception) {
            }
        }
        sessionEntries.clear()
        lastControllers = emptyList()
        userSelectedToken = null
        activeController = null
        AppState.setAutoSelectSession(true)
        AppState.setSessions(emptyList())
        AppState.setMedia(MediaPlaybackState())
    }

    private fun isPlayingState(state: Int?): Boolean =
        state == PlaybackState.STATE_PLAYING ||
            state == PlaybackState.STATE_FAST_FORWARDING ||
            state == PlaybackState.STATE_REWINDING

    private fun hasMetadata(controller: MediaController): Boolean {
        val md = controller.metadata ?: return false
        return !md.getString(MediaMetadata.METADATA_KEY_TITLE).isNullOrBlank() ||
            !md.getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE).isNullOrBlank()
    }

    private fun extractTitleArtist(controller: MediaController): Pair<String, String> {
        val md = controller.metadata
        val title = md?.getString(MediaMetadata.METADATA_KEY_TITLE)
            ?.takeIf { it.isNotBlank() }
            ?: md?.getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE)
            ?: ""
        val artist = md?.getString(MediaMetadata.METADATA_KEY_ARTIST)
            ?.takeIf { it.isNotBlank() }
            ?: md?.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST)
            ?.takeIf { it.isNotBlank() }
            ?: md?.getString(MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE)
            ?.takeIf { it.isNotBlank() }
            ?: md?.getString(MediaMetadata.METADATA_KEY_ALBUM)
            ?: ""
        return title.trim() to artist.trim()
    }

    private fun resolveAppName(controller: MediaController, pkg: String): String {
        if (pkg.isBlank()) return "Media"
        appLabelCache[pkg]?.let { return it }

        val ctx = appContext
        if (ctx != null) {
            // 1. Standard PackageManager lookup (supported by narrow <queries> MediaBrowserService)
            try {
                val pm = ctx.packageManager
                val ai = pm.getApplicationInfo(pkg, 0)
                val label = pm.getApplicationLabel(ai).toString().trim()
                if (label.isNotEmpty() && label != pkg) {
                    appLabelCache[pkg] = label
                    return label
                }
            } catch (_: Exception) {
            }

            // 2. Notification extras lookup from connected NotificationListenerService (no QUERY_ALL_PACKAGES)
            MediaNotificationListenerService.findAppLabelFromNotification(
                ctx = ctx,
                token = controller.sessionToken,
                packageName = pkg,
            )?.let { label ->
                if (label.isNotEmpty() && label != pkg) {
                    appLabelCache[pkg] = label
                    return label
                }
            }
        }

        // 3. Readable fallback derived from package name (not cached so real label replaces it if available later)
        return formatPackageFallback(pkg)
    }

    private fun formatPackageFallback(pkg: String): String {
        val ignored = setOf("com", "org", "net", "io", "app", "apps", "android", "mobile", "client")
        val parts = pkg.split(".").filter { it.isNotBlank() && it.lowercase() !in ignored }
        val chosen = when {
            parts.isEmpty() -> pkg.substringAfterLast(".")
            parts.size >= 2 && parts.last().equals("music", ignoreCase = true) ->
                parts.takeLast(2).joinToString(" ")
            else -> parts.last()
        }
        return chosen.split(" ", "_", "-")
            .filter { it.isNotBlank() }
            .joinToString(" ") { part ->
                part.replaceFirstChar { ch -> if (ch.isLowerCase()) ch.titlecase() else ch.toString() }
            }
            .ifBlank { pkg }
    }

    private fun pushState(controller: MediaController?) {
        if (controller == null) {
            AppState.setMedia(MediaPlaybackState())
            return
        }
        val md = controller.metadata
        val pb = controller.playbackState
        val (title, artist) = extractTitleArtist(controller)
        val duration = md?.getLong(MediaMetadata.METADATA_KEY_DURATION)?.coerceAtLeast(0L) ?: 0L
        val pos = pb?.position?.coerceAtLeast(0L) ?: 0L
        val speed = pb?.playbackSpeed ?: 1f
        val updatedAt = pb?.lastPositionUpdateTime?.takeIf { it > 0L } ?: SystemClock.elapsedRealtime()

        AppState.setMedia(
            MediaPlaybackState(
                title = title,
                artist = artist,
                packageName = controller.packageName.orEmpty(),
                isPlaying = isPlayingState(pb?.state),
                positionMs = pos,
                durationMs = duration,
                playbackSpeed = speed,
                lastUpdateElapsedMs = updatedAt,
                hasActiveSession = true,
            )
        )
    }

    fun playPause() {
        val c = activeController ?: return
        val state = c.playbackState?.state
        if (isPlayingState(state) || state == PlaybackState.STATE_BUFFERING) {
            c.transportControls.pause()
        } else {
            c.transportControls.play()
        }
    }

    fun previous() {
        activeController?.transportControls?.skipToPrevious()
    }

    fun next() {
        activeController?.transportControls?.skipToNext()
    }

    fun rewind10s() = seekBy(-SEEK_STEP_MS)

    fun forward10s() = seekBy(SEEK_STEP_MS)

    fun seekBy(deltaMs: Long) {
        val c = activeController ?: return
        val current = AppState.media.value
        val nowPos = current.estimatedPositionMs(SystemClock.elapsedRealtime())
        val dur = current.durationMs
        val target = if (dur > 0L) {
            (nowPos + deltaMs).coerceIn(0L, dur)
        } else {
            (nowPos + deltaMs).coerceAtLeast(0L)
        }
        seekTo(target)
    }

    fun seekTo(positionMs: Long) {
        val c = activeController ?: return
        val clamped = positionMs.coerceAtLeast(0L)
        c.transportControls.seekTo(clamped)
        // Optimistic immediate state update so the UI stays crisp without waiting
        AppState.setMedia(
            AppState.media.value.copy(
                positionMs = clamped,
                lastUpdateElapsedMs = SystemClock.elapsedRealtime()
            )
        )
    }
}

class MediaNotificationListenerService : NotificationListenerService() {

    companion object {
        private var instanceRef: WeakReference<MediaNotificationListenerService>? = null

        fun unbindIfConnected() {
            val service = instanceRef?.get() ?: run {
                instanceRef = null
                return
            }
            instanceRef = null
            try {
                service.requestUnbind()
            } catch (_: Exception) {
            }
        }

        fun requestRebindIfEnabled(context: Context) {
            if (!PermissionHelper.isNotificationListenerEnabled(context)) return
            if (instanceRef?.get() != null) return
            try {
                val component = ComponentName(
                    context.applicationContext,
                    MediaNotificationListenerService::class.java
                )
                requestRebind(component)
            } catch (_: Exception) {
            }
        }

        fun findAppLabelFromNotification(
            ctx: Context,
            token: MediaSession.Token,
            packageName: String,
        ): String? {
            val service = instanceRef?.get() ?: return null
            val notifications = try {
                service.activeNotifications
            } catch (_: Exception) {
                null
            } ?: return null

            val matching = notifications.firstOrNull { sbn ->
                val extras = sbn.notification?.extras ?: return@firstOrNull false
                val sbnToken = BundleCompat.getParcelable(
                    extras,
                    Notification.EXTRA_MEDIA_SESSION,
                    MediaSession.Token::class.java
                )
                sbnToken == token
            } ?: notifications.firstOrNull { sbn ->
                sbn.packageName == packageName &&
                    sbn.notification?.extras?.containsKey(Notification.EXTRA_MEDIA_SESSION) == true
            } ?: return null

            val extras = matching.notification.extras ?: return null
            val subst = extras.getCharSequence("android.substName")?.toString()?.trim()
            if (!subst.isNullOrEmpty()) return subst

            val appInfo = BundleCompat.getParcelable(
                extras,
                "android.appInfo",
                ApplicationInfo::class.java
            )
            if (appInfo != null) {
                try {
                    val label = ctx.packageManager.getApplicationLabel(appInfo).toString().trim()
                    if (label.isNotEmpty()) return label
                } catch (_: Exception) {
                }
            }
            return null
        }
    }

    override fun onListenerConnected() {
        super.onListenerConnected()
        instanceRef = WeakReference(this)
        MediaControllerHolder.attach(this)
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        val extras = sbn?.notification?.extras ?: return
        if (extras.containsKey(Notification.EXTRA_MEDIA_SESSION)) {
            MediaControllerHolder.refresh(this)
        }
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification?) {
        val extras = sbn?.notification?.extras ?: return
        if (extras.containsKey(Notification.EXTRA_MEDIA_SESSION)) {
            MediaControllerHolder.refresh(this)
        }
    }

    override fun onListenerDisconnected() {
        if (instanceRef?.get() === this) {
            instanceRef = null
        }
        MediaControllerHolder.detach()
        super.onListenerDisconnected()
    }

    override fun onDestroy() {
        if (instanceRef?.get() === this) {
            instanceRef = null
        }
        MediaControllerHolder.detach()
        super.onDestroy()
    }
}
