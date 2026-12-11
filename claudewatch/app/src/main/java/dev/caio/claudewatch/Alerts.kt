package dev.caio.claudewatch

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import android.net.Uri
import android.os.IBinder
import android.os.VibrationEffect
import android.os.Vibrator
import androidx.wear.tiles.TileService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** The user's choice about live alerts. On until they turn it off. */
object Prefs {
    private const val FILE = "settings"
    private const val ALERTS = "alerts"

    fun alertsEnabled(context: Context): Boolean =
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).getBoolean(ALERTS, true)

    fun setAlertsEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit().putBoolean(ALERTS, enabled).apply()
        AlertService.sync(context)
    }
}

/** Where [AlertLedger] lives between runs of the alert service: session id -> alert key. */
private fun alertLedger(context: Context): AlertLedger {
    val prefs = context.getSharedPreferences("notified", Context.MODE_PRIVATE)
    val stored = prefs.all.mapNotNull { (session, key) -> (key as? String)?.let { session to it } }.toMap()
    return AlertLedger(stored) { map ->
        prefs.edit().clear().apply { map.forEach { (session, key) -> putString(session, key) } }.apply()
    }
}

private const val CHANNEL_ASK = "ask"
private const val CHANNEL_DONE = "done"
private const val CHANNEL_QUIET = "quiet"
private const val CHANNEL_SERVICE = "service"
private const val ALERT_ID = 1
private const val SERVICE_ID = 2
private const val COLOR_AMBER = 0xFFFFB21E.toInt()

const val EXTRA_SESSION = "dev.caio.claudewatch.SESSION"
private const val EXTRA_PENDING = "dev.caio.claudewatch.PENDING"
private const val EXTRA_ALLOW = "dev.caio.claudewatch.ALLOW"
private const val EXTRA_TITLE = "dev.caio.claudewatch.TITLE"

/** Posts and cancels the alert notifications. One notification per session, tagged with its id. */
class Notifier(private val context: Context) {
    private val manager = context.getSystemService(NotificationManager::class.java)

    fun createChannels() {
        manager.createNotificationChannels(
            listOf(
                NotificationChannel(CHANNEL_ASK, "Claude te espera", NotificationManager.IMPORTANCE_HIGH).apply {
                    description = "Permisos y preguntas de una sesión"
                    enableVibration(true)
                    vibrationPattern = longArrayOf(0, 180, 120, 180)
                },
                NotificationChannel(CHANNEL_DONE, "Claude ha terminado", NotificationManager.IMPORTANCE_DEFAULT).apply {
                    description = "Fin de un turno"
                    enableVibration(true)
                    vibrationPattern = longArrayOf(0, 90)
                    setSound(null, null)
                },
                NotificationChannel(CHANNEL_QUIET, "Avisos ya vistos", NotificationManager.IMPORTANCE_LOW).apply {
                    description = "Resultados y avisos que vuelven sin vibrar"
                },
                NotificationChannel(CHANNEL_SERVICE, "Avisos activos", NotificationManager.IMPORTANCE_MIN).apply {
                    description = "Aviso fijo mientras el reloj escucha al Mac"
                    setShowBadge(false)
                },
            ),
        )
    }

    fun serviceNotification(): Notification =
        Notification.Builder(context, CHANNEL_SERVICE)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(Texts.SERVICE_TITLE)
            .setContentIntent(openApp(null))
            .setOngoing(true)
            .setLocalOnly(true)
            .build()

    /**
     * [replay]: the alert was already seen in the app, so it comes back on the silent channel.
     * So does a waiting alert that only replaces a permission alert.
     */
    fun post(alert: Alert, now: Long, replay: Boolean = false) {
        val silent = replay || (alert is Alert.Waiting && alert.quiet)
        val builder = when (alert) {
            is Alert.Permission -> {
                val leftMs = remainingSeconds(alert.pending, now) * 1000L
                base(if (silent) CHANNEL_QUIET else CHANNEL_ASK, alert, "${alert.pending.tool}: ${alert.pending.summary}".trim(' ', ':'))
                    .setCategory(Notification.CATEGORY_MESSAGE)
                    .setSubText(Texts.ASKS_PERMISSION)
                    .setUsesChronometer(true)
                    .setChronometerCountDown(true)
                    .setWhen(System.currentTimeMillis() + leftMs)
                    // Safety net if the watch loses the Mac before the bridge clears the request.
                    .setTimeoutAfter(leftMs + 5_000L)
                    .apply { if (canAllowFromWatch(alert.pending)) addAction(action(alert, allow = true)) }
                    .addAction(action(alert, allow = false))
            }
            is Alert.Waiting ->
                base(if (silent) CHANNEL_QUIET else CHANNEL_ASK, alert, alert.message.ifEmpty { Texts.ANSWER_ON_MAC })
                    .setSubText(Texts.WAITS_FOR_YOU)
            is Alert.Finished ->
                base(if (silent) CHANNEL_QUIET else CHANNEL_DONE, alert, alert.message.ifEmpty { Texts.FINISHED })
                    .setSubText(Texts.FINISHED)
                    .setAutoCancel(true)
        }
        manager.notify(alert.sessionId, ALERT_ID, builder.build())
    }

    /** Replaces a permission alert with the outcome of answering it from the notification. */
    fun result(sessionId: String, title: String, text: String) {
        val builder = Notification.Builder(context, CHANNEL_QUIET)
            .setSmallIcon(R.drawable.ic_notification)
            .setColor(COLOR_AMBER)
            .setContentTitle(text)
            .setContentText(title)
            .setContentIntent(openApp(sessionId))
            .setAutoCancel(true)
            .setLocalOnly(true)
            .setTimeoutAfter(6_000L)
        manager.notify(sessionId, ALERT_ID, builder.build())
    }

    fun cancel(sessionId: String) = manager.cancel(sessionId, ALERT_ID)

    fun cancelAll() {
        manager.activeNotifications.filter { it.id == ALERT_ID }.forEach { manager.cancel(it.tag, it.id) }
    }

    private fun base(channel: String, alert: Alert, text: String): Notification.Builder =
        Notification.Builder(context, channel)
            .setSmallIcon(R.drawable.ic_notification)
            .setColor(COLOR_AMBER)
            .setContentTitle(alert.title)
            .setContentText(text)
            .setStyle(Notification.BigTextStyle().bigText(text))
            .setContentIntent(openApp(alert.sessionId))
            .setLocalOnly(true)
            .setShowWhen(true)

    private fun action(alert: Alert.Permission, allow: Boolean): Notification.Action {
        val verb = if (allow) "allow" else "deny"
        val intent = Intent(context, PermissionReceiver::class.java)
            // A distinct data URI per session, request and verb keeps the PendingIntents apart.
            .setData(Uri.Builder().scheme("claudewatch").authority("permission")
                .appendPath(alert.sessionId).appendPath(alert.pending.id).appendPath(verb).build())
            .putExtra(EXTRA_SESSION, alert.sessionId)
            .putExtra(EXTRA_PENDING, alert.pending.id)
            .putExtra(EXTRA_TITLE, alert.title)
            .putExtra(EXTRA_ALLOW, allow)
        val pending = PendingIntent.getBroadcast(
            context, 0, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val icon = Icon.createWithResource(context, if (allow) R.drawable.ic_allow else R.drawable.ic_deny)
        return Notification.Action.Builder(icon, if (allow) Texts.ALLOW else Texts.DENY, pending).build()
    }

    private fun openApp(sessionId: String?): PendingIntent {
        val intent = Intent(context, MainActivity::class.java)
            .setData(Uri.Builder().scheme("claudewatch").authority("session").appendPath(sessionId ?: "").build())
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)
        if (sessionId != null) intent.putExtra(EXTRA_SESSION, sessionId)
        return PendingIntent.getActivity(
            context, 0, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
    }
}

/**
 * Keeps the long poll alive while the app is closed and turns state changes into notifications.
 * Runs only while the user's "Avisos" toggle is on.
 */
class AlertService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var notifier: Notifier
    private var acquired = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        notifier = Notifier(this)
        notifier.createChannels()
        startForeground(SERVICE_ID, notifier.serviceNotification())
        Bridge.acquire(this)
        acquired = true
        scope.launch { watch() }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!Prefs.alertsEnabled(this)) {
            stopSelf()
            return START_NOT_STICKY
        }
        return START_STICKY
    }

    override fun onDestroy() {
        scope.cancel()
        if (acquired) Bridge.release()
        notifier.cancelAll()
        super.onDestroy()
    }

    private suspend fun watch() {
        val ledger = alertLedger(this)
        var previous: BridgeState? = null
        var shownInApp = false
        var lastGlance: Glance? = null
        Bridge.ui.combine(Bridge.foreground) { ui, inApp -> ui to inApp }.collect { (ui, inApp) ->
            val glance = glance(ui.link, ui.state, ui.now())
            if (glance != lastGlance) {
                lastGlance = glance
                TileService.getUpdater(this).requestUpdate(ClaudeTileService::class.java)
                // StateProvider readers are told by Bridge itself, also while only the app is open.
            }
            // A stale state says nothing new; what is posted stays until the Mac is back.
            val current = ui.state?.takeIf { ui.link == Link.ONLINE } ?: return@collect
            val now = ui.now()
            if (inApp) {
                // The app shows it; a buzz is enough to make the user look, and only for news.
                var news = false
                for (change in alertChanges(previous, current, now)) {
                    when (change) {
                        is AlertChange.Post -> {
                            val alert = change.alert
                            if (!ledger.seen(alert) && !(alert is Alert.Waiting && alert.quiet)) news = true
                            ledger.record(alert)
                        }
                        is AlertChange.Cancel -> ledger.forget(change.sessionId)
                    }
                }
                if (previous != null && news) buzz()
                if (!shownInApp) notifier.cancelAll()
                shownInApp = true
            } else {
                // Back from the app: what still waits returns to the notifications, silently.
                val replay = shownInApp
                shownInApp = false
                for (change in alertChanges(if (replay) null else previous, current, now)) {
                    when (change) {
                        is AlertChange.Post -> {
                            // Already announced by an earlier run of this service: it comes back
                            // to the list without sound or vibration.
                            notifier.post(change.alert, now, replay || ledger.seen(change.alert))
                            ledger.record(change.alert)
                        }
                        is AlertChange.Cancel -> {
                            notifier.cancel(change.sessionId)
                            ledger.forget(change.sessionId)
                        }
                    }
                }
            }
            ledger.retain(current.sessions.mapTo(HashSet()) { it.id })
            previous = current
        }
    }

    private fun buzz() {
        getSystemService(Vibrator::class.java)?.vibrate(VibrationEffect.createOneShot(90, VibrationEffect.DEFAULT_AMPLITUDE))
    }

    companion object {
        /** Starts or stops the service to match the toggle. Safe to call at any time. */
        fun sync(context: Context) {
            val intent = Intent(context, AlertService::class.java)
            if (Prefs.alertsEnabled(context)) {
                try {
                    context.startForegroundService(intent)
                } catch (e: IllegalStateException) {
                    // Not allowed to start from the background right now; the next app open does it.
                }
            } else {
                context.stopService(intent)
            }
        }
    }
}

/** The watch restarted: listen again, but only if the user left alerts on. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED) AlertService.sync(context)
    }
}

/**
 * "Permitir" / "Denegar" tapped on a notification. The notification may be older than what the
 * session is asking now, so the request is checked against fresh state first ([checkAction]):
 * an action for a request the session no longer holds answers nothing.
 */
class PermissionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val sessionId = intent.getStringExtra(EXTRA_SESSION) ?: return
        val pendingId = intent.getStringExtra(EXTRA_PENDING) ?: return
        val title = intent.getStringExtra(EXTRA_TITLE).orEmpty()
        val allow = intent.getBooleanExtra(EXTRA_ALLOW, false)
        val app = context.applicationContext
        val async = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                // A receiver gets about ten seconds; past that the answer is unknown.
                val work = async { outcome(app, sessionId, pendingId, allow) }
                val text = withTimeoutOrNull(8_000L) { work.await() } ?: Outcome(Texts.UNREACHABLE)
                text.message?.let { Notifier(app).apply { createChannels() }.result(sessionId, title, it) }
            } finally {
                async.finish()
            }
        }
    }

    /** [message] replaces the session's notification; null leaves the notifications alone. */
    private class Outcome(val message: String?)

    private suspend fun outcome(app: Context, sessionId: String, pendingId: String, allow: Boolean): Outcome {
        val ui = Bridge.snapshot(app)
        val state = ui.state
        if (ui.link != Link.ONLINE || state == null) {
            return Outcome(if (ui.link == Link.UNAUTHORIZED) Texts.UNAUTHORIZED else Texts.UNREACHABLE)
        }
        return when (checkAction(state, sessionId, pendingId, allow, ui.now())) {
            ActionCheck.SEND -> Outcome(permissionResultText(Bridge.answer(app, pendingId, allow), allow))
            // The session's notification now belongs to another request; the service keeps it.
            ActionCheck.IGNORE -> Outcome(null)
            ActionCheck.EXPIRED -> Outcome(Texts.EXPIRED)
        }
    }
}
