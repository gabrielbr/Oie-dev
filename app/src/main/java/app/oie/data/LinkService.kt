package app.oie.data

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.Network
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import app.oie.MainActivity
import app.oie.OieApp
import app.oie.R
import app.oie.logic.LinkRetry
import app.oie.ui.text.En
import app.oie.ui.text.Pt

/**
 * Keeps the WhatsApp link listening when Oiê isn't on screen (v0.7). Android requires a visible,
 * quiet notification for this ("O Oiê está conectado."), on its own low channel the parent can hide.
 * When the network comes back after a drop, it reconnects (rule L5: whatsmeow's own retries are
 * bounded; this is the "app tries again when the network comes back" half). A ban stops it (L9).
 */
class LinkService : Service() {
    private val app get() = application as OieApp
    private var callback: ConnectivityManager.NetworkCallback? = null
    /** v0.61: after whatsmeow gives up, tries again by itself (LinkRetry), and notes when the link was up. */
    private val main = android.os.Handler(android.os.Looper.getMainLooper())
    private var attempt = 0
    private var nextTry = 0L
    private val tick = object : Runnable {
        override fun run() {
            val now = android.os.SystemClock.elapsedRealtime()
            when {
                app.realLink.connected -> { attempt = 0; nextTry = 0L; app.realLink.noteOnline() }
                nextTry == 0L -> nextTry = now + LinkRetry.waitMs(attempt)
                now >= nextTry -> { app.realLink.reconnectIfDropped(); attempt++; nextTry = now + LinkRetry.waitMs(attempt) }
            }
            main.postDelayed(this, TICK_MS)
        }
    }
    /** The screen turning on is the best moment to be connected: someone picked the tablet up. */
    private val screenOn = object : android.content.BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) { attempt = 0; nextTry = 0L; app.realLink.reconnectIfDropped() }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!app.state.linkState.on) { stopSelf(); return START_NOT_STICKY }
        // Android 12+ refuses to start a foreground service from the background, as when it restarts
        // this one after the app was closed. Then stop quietly: the link starts again the next time
        // Oiê is opened (v0.16: this refusal crashed the app in a loop).
        try {
            ServiceCompat.startForeground(
                this, NOTIFICATION_ID, notification(),
                if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_REMOTE_MESSAGING else 0,
            )
        } catch (e: Exception) {
            Diagnostics.log("service: Android didn't allow listening in the background now (${e.javaClass.simpleName}); it starts when Oiê opens")
            stopSelf()
            return START_NOT_STICKY
        }
        app.realLink.start()
        KeepLinkJob.schedule(this)
        if (!running) {
            running = true
            main.postDelayed(tick, TICK_MS)
            ContextCompat.registerReceiver(this, screenOn, android.content.IntentFilter(Intent.ACTION_SCREEN_ON), ContextCompat.RECEIVER_NOT_EXPORTED)
        }
        if (callback == null) {
            val cm = getSystemService(ConnectivityManager::class.java)
            callback = object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) { app.realLink.reconnectIfDropped() }
            }.also { runCatching { cm.registerDefaultNetworkCallback(it) } }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        callback?.let { c -> runCatching { getSystemService(ConnectivityManager::class.java).unregisterNetworkCallback(c) } }
        callback = null
        if (running) { running = false; main.removeCallbacks(tick); runCatching { unregisterReceiver(screenOn) } }
        app.realLink.stop()
        super.onDestroy()
    }

    private fun notification(): android.app.Notification {
        val tx = if (resources.configuration.locales[0].language == "en") En else Pt
        val nm = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 26) nm.createNotificationChannel(NotificationChannel(CHANNEL, tx.notifLinkChannel, NotificationManager.IMPORTANCE_MIN))
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        return NotificationCompat.Builder(this, CHANNEL).setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle(tx.notifLinkOn).setOngoing(true).setSilent(true).setContentIntent(open)
            .setPriority(NotificationCompat.PRIORITY_MIN).build()
    }

    companion object {
        private const val CHANNEL = "link"
        private const val NOTIFICATION_ID = 7
        private const val TICK_MS = 60_000L

        /** Listening now, as a foreground service (main thread). */
        var running = false
            private set

        /** Starts listening in the background. Call from the screen (Android allows it only from the foreground). */
        fun start(context: Context) {
            runCatching { ContextCompat.startForegroundService(context, Intent(context, LinkService::class.java)) }
                .onFailure { Diagnostics.log("service: Android didn't allow starting it now (${it.javaClass.simpleName})") }
        }

        fun stop(context: Context) { context.stopService(Intent(context, LinkService::class.java)) }
    }
}
