package store.v4rs.innercircle

import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.TimeUnit

// Each socket begins with a complete v2 snapshot. A heartbeat may only
// confirm the last snapshot on this socket. Reconnect on a gap.
internal class PushFrames {
    private var tag: String? = null
    fun accept(raw: String): AlertSnapshot? {
        val frame = JSONObject(raw)
        val next = frame.getString("tag")
        if (!frame.has("events")) {
            require(tag == next)
            return null
        }
        val snapshot = AlertSnapshot.parse(next, frame.getJSONArray("events").toString(), true)
        tag = snapshot.tag
        return snapshot
    }
}

internal object InnerPush {
    private val client = OkHttpClient.Builder()
        .followRedirects(false).followSslRedirects(false)
        .connectTimeout(5, TimeUnit.SECONDS).readTimeout(6, TimeUnit.SECONDS)
        .build()

    fun listen(session: Session, update: (AlertSnapshot?) -> Unit) {
        val frames = PushFrames()
        val queue = ArrayBlockingQueue<String>(8)
        val request = Request.Builder().url(session.origin + "/api/v2/push/stream")
            .header("Authorization", "Bearer " + session.token)
            .header("Origin", session.origin).build()
        val socket = client.newWebSocket(request, object : WebSocketListener() {
            private fun stop() { queue.clear(); queue.offer("") }
            override fun onMessage(webSocket: WebSocket, text: String) {
                if (text.isEmpty() || text.length > 131072 || !queue.offer(text)) stop()
            }
            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) = stop()
            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) = stop()
        })
        try {
            var timeout = 6L
            while (!Thread.currentThread().isInterrupted) {
                val frame = queue.poll(timeout, TimeUnit.SECONDS)
                if (frame.isNullOrEmpty()) throw IOException("stream")
                update(frames.accept(frame))
                timeout = 23L
            }
        } finally { socket.cancel() }
    }
}
