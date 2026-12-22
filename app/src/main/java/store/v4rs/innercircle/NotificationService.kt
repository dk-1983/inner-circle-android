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

internal fun alertPreference(session: Session) = "alerts:" + session.origin + "/" + session.login

internal fun eligibleAlertSession(saved: Session?, allowed: Boolean, now: Instant,
                                 enabled: (String) -> Boolean): Session? =
    saved?.takeIf { allowed && it.expires.isAfter(now) && enabled(alertPreference(it)) }

internal fun rememberedAlerts(context: Context): Session? {
    if (!context.getSystemService(android.os.UserManager::class.java).isUserUnlocked) return null
    val preferences = context.getSharedPreferences(MainActivity::class.java.simpleName, Context.MODE_PRIVATE)
    val allowed = context.getSystemService(NotificationManager::class.java).areNotificationsEnabled()
    if (!allowed) return null
    return eligibleAlertSession(SessionStore(context).load(), allowed, Instant.now()) {
        preferences.getBoolean(it, false)
    }
}

class AlertRestartReceiver : android.content.BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED && intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        if (NotificationService.current != null) return
        rememberedAlerts(context)?.let { NotificationService.start(context, it) }
    }
}

internal fun alertBadge(allowed: Boolean, running: Boolean, blocked: Boolean, status: Int): String = when {
    !allowed -> "blocked"
    !running -> "off"
    blocked -> "partial"
    status == R.string.listening -> "on"
    status == R.string.connecting -> "starting"
    else -> "offline"
}

class NotificationService : Service() {
    companion object {
        internal var transport = R.string.connecting
            private set
        private var connectionState = R.string.connecting
        internal fun badge(context: Context, session: Session): String {
            val manager = context.getSystemService(NOTIFICATION_SERVICE) as NotificationManager
            val blocked = (manager.getNotificationChannel(CALLS)?.importance ?: NotificationManager.IMPORTANCE_HIGH) < NotificationManager.IMPORTANCE_HIGH ||
                (android.os.Build.VERSION.SDK_INT >= 34 && !manager.canUseFullScreenIntent()) ||
                listOf(CONNECTION, MESSAGES).any {
                manager.getNotificationChannel(it)?.importance == NotificationManager.IMPORTANCE_NONE
            }
            return alertBadge(manager.areNotificationsEnabled(), current === session, blocked, connectionState)
        }

        private const val CONNECTION = "connection"
        private const val MESSAGES = "messages"
        private const val CALLS = "calls"
        internal const val OPEN_CHAT = "store.v4rs.innercircle.OPEN_CHAT"
        internal var instance = ""
            private set
        internal var ringing = emptyMap<String, Alert>()
            private set
        internal var answered = emptySet<String>()
            private set
        internal var chatView = java.lang.ref.WeakReference<ConversationView>(null)
        internal var activeCall: String? = null

        private fun invalidateCalls() {
            instance = java.util.UUID.randomUUID().toString()
            ringing = emptyMap()
            answered = emptySet()
            activeCall = null
        }

        @Volatile internal var current: Session? = null
            private set

        internal fun start(context: Context, session: Session) {
            if (current === session) return
            invalidateCalls()
            connectionState = R.string.connecting
            transport = R.string.connecting
            current = session
            try {
                context.startForegroundService(Intent(context, NotificationService::class.java))
            } catch (failure: SecurityException) {
                current = null
            } catch (failure: IllegalStateException) {
                current = null
            }
        }

        private var live: NotificationService? = null
        internal fun restore(context: Context, session: Session) {
            if (current === session) live?.refreshConnection()
            else if (current == null && rememberedAlerts(context)?.token == session.token) start(context, session)
        }

        internal fun stop(context: Context) {
            current?.let { WakeBinding.remove(context.applicationContext, it) }
            current = null
            invalidateCalls()
            context.stopService(Intent(context, NotificationService::class.java))
        }
    }

    private val main = Handler(Looper.getMainLooper())
    private val manager by lazy { getSystemService(NOTIFICATION_SERVICE) as NotificationManager }
    private var worker: Thread? = null
    private var startNumber = 0
    private val wakes = java.util.concurrent.Executors.newSingleThreadExecutor()
    private val receipts = java.util.concurrent.Executors.newSingleThreadExecutor()
    private val pending = java.util.concurrent.atomic.AtomicBoolean()
    private var retry = false
    private val network by lazy { getSystemService(android.net.ConnectivityManager::class.java) }
    private val changes = object : android.net.ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: android.net.Network) {
            main.post { if (live === this@NotificationService) refreshConnection() }
        }
    }
    override fun onCreate() {
        super.onCreate()
        live = this
        runCatching { network.registerDefaultNetworkCallback(changes) }
    }

    private fun refreshConnection() {
        val session = current ?: return
        if (startNumber == 0) return
        val id = startNumber
        worker?.interrupt()
        worker = thread(name = "Inner notifications") { listen(session, id) }
    }

    private fun receive(session: Session) {
        if (!pending.compareAndSet(false,true)) { retry = true; return }
        retry = false
        receipts.execute {
            try {
                if (InnerServer().receivePending(session) { current === session && !Thread.currentThread().isInterrupted }) {
                    main.post { if (current === session && live === this) retry = true }
                }
            } catch (e: Exception) {
                if (e !is HttpFailure || e.status !in listOf(401,403,404)) {
                    main.post { scheduleRetry(session) }
                }
            } finally {
                main.post {
                    pending.set(false)
                    if (live === this && retry) current?.let { receive(it) }
                }
            }
        }
    }
    private var scheduled: Runnable? = null
    private fun scheduleRetry(session: Session) {
        if (live !== this || current !== session || scheduled != null) return
        scheduled = Runnable {
            scheduled = null
            if (live === this && current === session) receive(session)
        }.also { main.postDelayed(it,15000L) }
    }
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
            .setContentText(getString(text)).setSmallIcon(R.drawable.ic_notification)
            .setContentIntent(open(null)).setOnlyAlertOnce(true).setOngoing(true).build()

    private fun updateStatus(text: Int) {
        if (status != text) {
            status = text
            connectionState = text
            chatView.get()?.publishAlerts()
            manager.notify(1, connection(text))
        }
    }

    private fun callIntent(event: Alert, command: String): PendingIntent {
        val target = Intent(this, CallActivity::class.java).apply {
            action = command
            data = android.net.Uri.fromParts("inner-call", event.id, null)
            putExtra("instance", instance)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        return PendingIntent.getActivity(this, 0, target, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }

    private fun incoming(event: Alert): Notification {
        val show = callIntent(event, "show")
        val person = androidx.core.app.Person.Builder()
            .setName(getString(if (event.video) R.string.video_incoming else R.string.call_alert)).build()
        val style = androidx.core.app.NotificationCompat.CallStyle.forIncomingCall(
            person, callIntent(event, "decline"), callIntent(event, "answer")
        ).setIsVideo(event.video)
        val notification = androidx.core.app.NotificationCompat.Builder(this, CALLS)
            .setSmallIcon(R.drawable.ic_notification).setContentIntent(show)
            .setCategory(Notification.CATEGORY_CALL).setVisibility(Notification.VISIBILITY_PUBLIC)
            .setOngoing(true).setOnlyAlertOnce(true).setStyle(style)
            .setTimeoutAfter(event.remaining(Instant.now()).coerceAtLeast(1L))
        if (android.os.Build.VERSION.SDK_INT < 34 || manager.canUseFullScreenIntent()) {
            notification.setFullScreenIntent(show, true)
        }
        return notification.build()
    }

    private val pendingCards = mutableMapOf<String, Any>()

    private fun display(events: Set<Alert>, pickedUp: Set<String> = emptySet()) {
        answered = pickedUp
        ringing = events.filter { it.expires != null }.associateBy { it.id }
        for (old in displayed - events) {
            pendingCards.remove(old.key)
            manager.cancel(old.key, 2)
            if (old.expires != null) chatView.get()?.dismissOffer(old)
        }
        for (event in events - displayed) {
            val call = event.kind == "call"
            if (call && event.expires != null) {
                manager.notify(event.key, 2, incoming(event))
                continue
            }
            val notification = Notification.Builder(this, if (call) CALLS else MESSAGES)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(getString(R.string.app_name))
                .setContentText(getString(if (call) R.string.call_alert else R.string.message_alert))
                .setContentIntent(open(event)).setAutoCancel(true)
                .setVisibility(Notification.VISIBILITY_PRIVATE)
                .setCategory(if (call) Notification.CATEGORY_CALL else Notification.CATEGORY_MESSAGE)
            if (call) notification.setTimeoutAfter(45000)
            val session = current
            val view = chatView.get()
            if (call || session == null || view == null || pendingCards.size >= 3) {
                manager.notify(event.key, 2, notification.build())
                continue
            }
            // Delivery must never wait for a suspended or detached WebView.
            notification.setOnlyAlertOnce(true)
            manager.notify(event.key, 2, notification.build())
            val ticket = Any()
            pendingCards[event.key] = ticket
            try {
                view.preview(session,event) { raw ->
                    if (pendingCards[event.key] !== ticket) return@preview
                    pendingCards.remove(event.key)
                    if (current !== session || !session.expires.isAfter(Instant.now())) return@preview
                    val card = if (chatView.get() === view) MessageCard.parse(raw) else null
                    if (card == null || manager.activeNotifications.none { it.id == 2 && it.tag == event.key }) return@preview
                    notification.setContentTitle(card.title).setContentText(card.body)
                    card.photo()?.let { notification.setLargeIcon(it) }
                    manager.notify(event.key, 2, notification.build())
                }
            } catch (_: RuntimeException) {
                pendingCards.remove(event.key)
            }
        }
        // Suppress only our own pending fallback, never other devices or a newer event.
        val session = current
        if (session != null && WakeBinding.binding(this,session) != null) {
            val fresh = (events - displayed).sortedByDescending { it.kind == "call" }
            if (fresh.isNotEmpty()) wakes.execute {
                for (event in fresh) {
                    if (current !== session || Thread.currentThread().isInterrupted) break
                    runCatching { InnerServer().acknowledgeWake(session,event) }
                }
            }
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
        connectionState = status
        startForeground(1, connection(status))
        worker?.interrupt()
        scheduled?.let { main.removeCallbacks(it) }
        scheduled = null
        display(emptySet())
        if (current == null) {
            invalidateCalls()
            current = rememberedAlerts(this)
        }
        val session = current
        if (session == null) {
            stopSelf(startId)
            return START_NOT_STICKY
        }
        startNumber = startId
        refreshConnection()
        WakeBinding.register(applicationContext, session)
        // Redeliver the empty start intent after process loss. Session and opt-in
        // are always reloaded locally, never passed through the intent.
        return START_REDELIVER_INTENT
    }

    private fun listen(session: Session, startId: Int) {
        val listener = Thread.currentThread()
        val api = InnerServer()
        var tryStreamAt = 0L
        var nextRegister = android.os.SystemClock.elapsedRealtime() + 60000L
        fun publish(snapshot: AlertSnapshot?, source: Int) {
            if (!session.expires.isAfter(Instant.now())) throw HttpFailure(401)
            main.post {
                if (worker !== listener || current !== session || !session.expires.isAfter(Instant.now())) return@post
                val now = android.os.SystemClock.elapsedRealtime()
                if (now >= nextRegister) {
                    WakeBinding.register(applicationContext, session)
                    nextRegister = now + if (WakeBinding.binding(this,session) == null) 300000L else 21600000L
                }
                transport = source
                updateStatus(R.string.listening)
                if (snapshot != null) {
                    display(snapshot.events.filterTo(mutableSetOf()) { it.expires == null || it.remaining(Instant.now()) > 0 }, snapshot.answered)
                    receive(session)
                }
            }
        }
        var admitted = false
        var v2 = true
        var tag: String? = null
        var delay = 1000L
        while (current === session && session.expires.isAfter(Instant.now()) && !Thread.currentThread().isInterrupted) {
            try {
                if (!admitted) {
                    if (api.requiresApproval(session)) break
                    if (current !== session || Thread.currentThread().isInterrupted) return
                    admitted = true
                }
                // Fetch immediately on cold start or FCM wake. Never wait for a
                // proxy to accept Upgrade before showing a current call.
                if (tag != null && v2 && android.os.SystemClock.elapsedRealtime() >= tryStreamAt) {
                    try {
                        InnerPush.listen(session) { publish(it,R.string.push_socket) }
                    } catch (_: InterruptedException) {
                        return
                    } catch (_: Exception) {
                        tryStreamAt = android.os.SystemClock.elapsedRealtime() + 120000L
                        tag = null
                    }
                    if (current !== session || Thread.currentThread().isInterrupted) return
                }
                val snapshot = try {
                    api.alerts(session, tag, v2)
                } catch (failure: HttpFailure) {
                    if (!v2 || failure.status != 404) throw failure
                    v2 = false
                    api.alerts(session, null)
                }
                publish(snapshot,R.string.push_poll)
                if (snapshot != null) tag = snapshot.tag
                delay = 1000L
            } catch (failure: Exception) {
                if (failure is HttpFailure && failure.status in listOf(401, 403)) break
                val unavailable = failure is HttpFailure && failure.status in listOf(403, 404)
                main.post {
                    if (worker === listener && current === session) {
                        transport = if (unavailable) R.string.unavailable else R.string.reconnecting
                        updateStatus(transport)
                    }
                }
                try {
                    Thread.sleep(if (unavailable) 60000L else delay)
                } catch (_: InterruptedException) {
                    return
                }
                delay = minOf(delay * 2, 5000L)
            }
        }
        main.post {
            if (worker === listener && current === session && stopSelfResult(startId)) current = null
        }
    }

    override fun onDestroy() {
        live = null
        runCatching { network.unregisterNetworkCallback(changes) }
        wakes.shutdownNow()
        receipts.shutdownNow()
        pendingCards.clear()
        worker?.interrupt()
        main.removeCallbacksAndMessages(null)
        display(emptySet())
        invalidateCalls()
        current = null
        chatView.get()?.publishAlerts()
        super.onDestroy()
    }
}
