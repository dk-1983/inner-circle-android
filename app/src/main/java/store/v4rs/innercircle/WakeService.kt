package store.v4rs.innercircle

import android.content.Context
import android.os.Handler
import android.os.Looper
import com.google.firebase.FirebaseApp
import com.google.firebase.messaging.FirebaseMessaging
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import java.time.Instant
import java.util.UUID
import java.util.concurrent.Executors
import org.json.JSONArray

internal fun deliveryGroups(rows: JSONArray): Map<String,List<String>> {
    require(rows.length() <= 16)
    return (0 until rows.length()).map { rows.getJSONObject(it) }.groupBy({
        it.getString("chat").also { id -> require(UUID.fromString(id).toString() == id) }
    }, {
        require(it.getJSONObject("envelope").getString("ciphertext").isNotEmpty())
        it.getString("sequence").also { id -> require(id.toLong() > 0 && id.toLong().toString() == id) }
    })
}

internal fun validWake(data: Map<String,String>, binding: String?, now: Long): Boolean {
    val expires = data["expires"]?.toLongOrNull() ?: return false
    return !binding.isNullOrBlank() && data["binding"] == binding &&
        data["kind"] in listOf("message","call") && expires > now
}

internal object WakeBinding {
    private val worker = Executors.newSingleThreadExecutor()
    private fun prefs(c: Context) = c.getSharedPreferences("wake", Context.MODE_PRIVATE)
    private fun key(s: Session) = java.security.MessageDigest.getInstance("SHA-256")
        .digest((s.origin + "/" + s.token).toByteArray()).joinToString("") { "%02x".format(it) }

    fun binding(c: Context, s: Session) = prefs(c).getString(key(s), null)
    fun register(c: Context, s: Session) {
        if (FirebaseApp.getApps(c).isEmpty()) return
        runCatching {
            FirebaseMessaging.getInstance().token.addOnSuccessListener { token ->
                worker.execute {
                    if (NotificationService.current !== s) return@execute
                    runCatching {
                        val id = InnerServer().bindWake(s, token)
                        if (NotificationService.current === s) prefs(c).edit().clear().putString(key(s), id).apply()
                    }
                }
            }
        }
    }

    // A Firebase token can rotate while the activity and listener are both gone.
    // Registration does not need (and may not be allowed) to start a foreground service.
    fun rotate(c: Context, s: Session, token: String) {
        fun eligible() = (NotificationService.current ?: rememberedAlerts(c))?.let {
            it.origin == s.origin && it.token == s.token
        } == true
        val task = worker.submit {
            if (eligible()) runCatching {
                val id = InnerServer().bindWake(s,token)
                if (eligible()) prefs(c).edit().clear().putString(key(s),id).apply()
            }
        }
        runCatching { task.get(5, java.util.concurrent.TimeUnit.SECONDS) }
    }

    fun remove(c: Context, s: Session) {
        prefs(c).edit().clear().apply()
        worker.execute { runCatching { InnerServer().unbindWake(s) } }
    }
}

class WakeService : FirebaseMessagingService() {
    override fun onNewToken(token: String) {
        val session = NotificationService.current ?: rememberedAlerts(this) ?: return
        WakeBinding.rotate(applicationContext,session,token)
    }

    override fun onMessageReceived(message: RemoteMessage) {
        val app = applicationContext
        val s = NotificationService.current ?: rememberedAlerts(app) ?: return
        if (!validWake(message.data, WakeBinding.binding(app,s), Instant.now().epochSecond)) return
        if (NotificationService.current == null && message.priority != RemoteMessage.PRIORITY_HIGH) return
        // Keep the callback alive until the main thread has requested the service.
        val started = java.util.concurrent.CountDownLatch(1)
        Handler(Looper.getMainLooper()).post {
            try {
                if (validWake(message.data, WakeBinding.binding(app,s), Instant.now().epochSecond))
                    NotificationService.restore(app,s)
            } finally { started.countDown() }
        }
        started.await(2, java.util.concurrent.TimeUnit.SECONDS)
    }
}
