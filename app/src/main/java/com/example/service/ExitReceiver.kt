package com.example.service

import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.example.data.AppState
import com.example.data.ServiceRuntimeState

/**
 * Shared clean shutdown coordinator invoked from MainActivity Exit,
 * notification Exit BroadcastReceiver, and FloatingMediaService ACTION_EXIT.
 * Avoids force-killing the process so Android does not treat exit as a crash
 * and restart bound services.
 */
object AppShutdown {
    fun performExit(context: Context) {
        val appCtx = context.applicationContext

        // 1. Unregister MediaController.Callback, OnActiveSessionsChangedListener, and clear handlers.
        MediaControllerHolder.detach()

        // 2. Disconnect NotificationListenerService cleanly so the OS unbinds it immediately.
        MediaNotificationListenerService.unbindIfConnected()

        // 3. Tear down overlay service (remove window, cancel scopes/handlers, stopForeground, stopSelf).
        val runningService = FloatingMediaService.getInstance()
        if (runningService != null) {
            runningService.shutdownFromExit()
        } else {
            try {
                appCtx.stopService(Intent(appCtx, FloatingMediaService::class.java))
            } catch (_: Exception) {
            }
        }

        // 4. Reset runtime state and cancel all notifications posted by this app.
        AppState.setRuntime(ServiceRuntimeState(isRunning = false, isHidden = false, isClickThrough = false))
        val nm = appCtx.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
        try {
            nm?.cancel(FloatingMediaService.NOTIFICATION_ID)
            nm?.cancelAll()
        } catch (_: Exception) {
        }

        // 5. Close any open Activity and remove it from Recents.
        AppState.finishActivityAndTask()
    }
}

class ExitReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action == FloatingMediaService.ACTION_EXIT) {
            AppShutdown.performExit(context)
        }
    }
}
