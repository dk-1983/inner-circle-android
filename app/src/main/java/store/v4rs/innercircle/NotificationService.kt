package store.v4rs.innercircle

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import java.time.Instant
import kotlin.concurrent.thread

class NotificationService : Service() {
    companion object {
        private const val CONNECTION = "connection"
        private const val MESSAGES = "messages"
        private const val CALLS = "calls"
        internal const val OPEN_CHAT = "store.v4rs.innercircle.OPEN_CHAT"
        @Volatile internal var current: Session? = null
            private set

        internal fun start(context: Context, session: Session) {
            if (current === session) return
            current = session
            try {
                context.startForegroundService(Intent(context, NotificationService::class.java))
            } catch (failure: IllegalStateException) {
                current = null
            }
        }

        internal fun stop(context: Context) {
            current = null
            context.stopService(Intent(context, NotificationService::class.java))
        }
    }

    private val main = Handler(Looper.getMainLooper())
    private val manager by lazy { getSystemService(NOTIFICATION_SERVICE) as NotificationManager }
    private var worker: Thread? = null
    private var displayed = emptySet<Alert>()
    private var status = 0

    override fun onBind(intent: Intent?) = null

    private fun open(alert: Alert?): PendingIntent {
        val target = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            if (alert != null) {
                action = OPEN_CHAT
                data = android.net.Uri.fromParts("inner", alert.key, null)
                putExtra("chat", alert.chat)
            }
        }
        return PendingIntent.getActivity(this, 0, target, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }

    private fun connection(text: Int): Notification =
        Notification.Builder(this, CONNECTION).setContentTitle(getString(R.string.app_name))
            .setContentText(getString(text)).setSmallIcon(R.drawable.ic_devices)
            .setContentIntent(open(null)).setOnlyAlertOnce(true).setOngoing(true).build()

    private fun updateStatus(text: Int) {
        if (status != text) {
            status = text
            manager.notify(1, connection(text))
        }
    }

    private fun display(events: Set<Alert>) {
        for (old in displayed - events) manager.cancel(old.key, 2)
        for (event in events - displayed) {
            val call = event.kind == "call"
            val notification = Notification.Builder(this, if (call) CALLS else MESSAGES)
                .setSmallIcon(if (call) R.drawable.ic_calls else R.drawable.ic_profile)
                .setContentTitle(getString(R.string.app_name))
                .setContentText(getString(if (call) R.string.call_alert else R.string.message_alert))
                .setContentIntent(open(event)).setAutoCancel(true)
                .setVisibility(Notification.VISIBILITY_PRIVATE)
                .setCategory(if (call) Notification.CATEGORY_CALL else Notification.CATEGORY_MESSAGE)
            if (call) notification.setTimeoutAfter(45000)
            manager.notify(event.key, 2, notification.build())
        }
        displayed = events
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        manager.createNotificationChannels(listOf(
            NotificationChannel(CONNECTION, getString(R.string.connection), NotificationManager.IMPORTANCE_LOW),
            NotificationChannel(MESSAGES, getString(R.string.chats), NotificationManager.IMPORTANCE_DEFAULT),
            NotificationChannel(CALLS, getString(R.string.calls), NotificationManager.IMPORTANCE_HIGH)
        ))
        status = R.string.connecting
        startForeground(1, connection(status))
        worker?.interrupt()
        display(emptySet())
        val session = current
        if (session == null) stopSelf(startId)
        else worker = thread(name = "Inner notifications") { listen(session, startId) }
        return START_NOT_STICKY
    }

    private fun listen(session: Session, startId: Int) {
        val api = InnerServer()
        var tag: String? = null
        var delay = 1000L
        while (current === session && session.expires.isAfter(Instant.now()) && !Thread.currentThread().isInterrupted) {
            try {
                val snapshot = api.alerts(session, tag)
                main.post {
                    if (current === session && session.expires.isAfter(Instant.now())) {
                        updateStatus(R.string.listening)
                        if (snapshot != null) display(snapshot.events)
                    }
                }
                if (snapshot != null) tag = snapshot.tag
                delay = 1000L
            } catch (failure: Exception) {
                if (failure is HttpFailure && failure.status == 401) break
                val unavailable = failure is HttpFailure && failure.status in listOf(403, 404)
                main.post {
                    if (current === session) updateStatus(if (unavailable) R.string.unavailable else R.string.reconnecting)
                }
                try {
                    Thread.sleep(if (unavailable) 60000L else delay)
                } catch (_: InterruptedException) {
                    return
                }
                delay = minOf(delay * 2, 30000L)
            }
        }
        main.post {
            if (current === session && stopSelfResult(startId)) current = null
        }
    }

    override fun onDestroy() {
        worker?.interrupt()
        display(emptySet())
        super.onDestroy()
    }
}
