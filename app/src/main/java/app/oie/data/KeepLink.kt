package app.oie.data

import android.annotation.SuppressLint
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import app.oie.OieApp

/**
 * Keeps the link alive on a tablet nobody touches (v0.61, docs/flows/staying-connected.md). WhatsApp
 * removes a linked device that hasn't connected for 30 days, and Android stops an idle app. About once
 * an hour Android runs this: it brings LinkService back, or, when Android doesn't allow that from the
 * background, connects for a few minutes, takes what's waiting, and disconnects.
 */
class KeepLinkJob : JobService() {
    private val main = Handler(Looper.getMainLooper())
    private var finish: Runnable? = null

    override fun onStartJob(params: JobParameters): Boolean {
        val app = application as OieApp
        if (!app.state.linkState.on) return false
        if (LinkService.running) { app.realLink.reconnectIfDropped(); return false }
        Diagnostics.log("keep: woke up to connect")
        LinkService.start(this)
        app.realLink.start()
        finish = Runnable {
            finish = null
            rest(app)
            jobFinished(params, false)
        }.also { main.postDelayed(it, AWAKE_MS) }
        return true
    }

    /** Android wants the time back early: disconnect cleanly; the next hour tries again. */
    override fun onStopJob(params: JobParameters): Boolean {
        finish?.let { main.removeCallbacks(it) }
        finish = null
        rest(application as OieApp)
        return false
    }

    private fun rest(app: OieApp) { if (!LinkService.running && !app.onScreen) app.realLink.stop() }

    companion object {
        private const val ID = 61
        private const val EVERY_MS = 60L * 60 * 1000
        private const val AWAKE_MS = 3L * 60 * 1000

        fun schedule(context: Context) {
            val js = context.getSystemService(JobScheduler::class.java) ?: return
            if (js.getPendingJob(ID) != null) return
            runCatching {
                js.schedule(
                    JobInfo.Builder(ID, ComponentName(context, KeepLinkJob::class.java))
                        .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY).setPeriodic(EVERY_MS).setPersisted(true).build(),
                )
            }.onFailure { Diagnostics.log("keep: couldn't schedule (${it.javaClass.simpleName})") }
        }

        fun cancel(context: Context) { context.getSystemService(JobScheduler::class.java)?.cancel(ID) }
    }
}

/** The tablet restarted, or Oiê updated itself: listen again without waiting for someone to open it (v0.61). */
class StartAgain : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED && intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        val app = context.applicationContext as OieApp
        if (!app.state.linkState.on) return
        Diagnostics.log("keep: starting after ${if (intent.action == Intent.ACTION_BOOT_COMPLETED) "a restart" else "an update"}")
        LinkService.start(context)
    }
}

/** Android's battery limit on Oiê (Ajustes › Conexão, "Deixar sempre ligado"). */
object Battery {
    fun limits(context: Context): Boolean =
        runCatching { !context.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(context.packageName) }.getOrDefault(false)

    /** Android's own question; the answer is the parent's. */
    @SuppressLint("BatteryLife") // Oiê isn't on Play; without this a tablet in a drawer loses the link after 30 days
    fun ask(context: Context) {
        val direct = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:${context.packageName}"))
        runCatching { context.startActivity(direct) }
            .recoverCatching { context.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) }
            .onFailure { Diagnostics.log("keep: no battery setting here (${it.javaClass.simpleName})") }
    }
}
