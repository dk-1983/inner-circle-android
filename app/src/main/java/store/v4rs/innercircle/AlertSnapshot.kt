package store.v4rs.innercircle

import org.json.JSONArray
import java.time.Duration
import java.time.Instant
import java.util.UUID

internal class MessageCard(val title: String, val body: String, private val avatar: String) {
    companion object {
        fun parse(raw: String?): MessageCard? = runCatching {
            require(raw != null && raw.length <= 65536)
            val data = org.json.JSONObject(raw)
            val title = data.getString("title")
            val body = data.getString("body")
            require(title.length in 1..120 && body.length in 1..280)
            require((title + body).none { it.isISOControl() })
            MessageCard(title,body,data.optString("avatar"))
        }.getOrNull()
    }

    fun photo(): android.graphics.Bitmap? = runCatching {
        val bytes = android.util.Base64.decode(avatar,android.util.Base64.NO_WRAP)
        val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
        android.graphics.BitmapFactory.decodeByteArray(bytes,0,bytes.size,bounds)
        require(bounds.outWidth == 96 && bounds.outHeight == 96 && bounds.outMimeType == "image/png")
        android.graphics.BitmapFactory.decodeByteArray(bytes,0,bytes.size)
    }.getOrNull()
}

internal data class Alert(
    val chat: String, val kind: String, val id: String,
    val expires: Instant? = null, val video: Boolean = false
) {
    val key get() = "$kind/$chat/$id"
    fun remaining(now: Instant) = expires?.let { Duration.between(now, it).toMillis().coerceIn(0L, 45000L) } ?: 0L
}

internal data class AlertSnapshot(
    val tag: String, val events: Set<Alert>, val answered: Set<String> = emptySet()
) {
    companion object {
        private fun uuid(value: String) = UUID.fromString(value).toString().also { require(it == value) }

        fun parse(tag: String, body: String, v2: Boolean = false, now: Instant = Instant.now()): AlertSnapshot {
            require(tag.matches(Regex("\"[a-f0-9]{64}\"")))
            val rows = JSONArray(body)
            require(rows.length() <= 100)
            val events = mutableSetOf<Alert>()
            val answered = mutableSetOf<String>()
            for (index in 0 until rows.length()) {
                val row = rows.getJSONObject(index)
                val kind = row.getString("kind")
                if (v2 && kind !in setOf("message.new", "call.incoming", "call.accepted")) continue
                val chat = uuid(row.getString("chat"))
                val id = row.getString("id")
                when (kind) {
                    "message", "message.new" -> {
                        require(v2 == (kind == "message.new") && id.toLong() > 0 && id.toLong().toString() == id)
                        events.add(Alert(chat, "message", id))
                    }
                    "call" -> {
                        require(!v2)
                        events.add(Alert(chat, "call", uuid(id)))
                    }
                    "call.incoming" -> {
                        require(v2 && row.getBoolean("incoming"))
                        val until = Instant.parse(row.getString("expiresAt"))
                        if (until.isAfter(now)) events.add(Alert(chat, "call", uuid(id), until, row.getBoolean("video")))
                    }
                    "call.accepted" -> {
                        require(v2)
                        if (row.optBoolean("answeredHere")) answered.add(uuid(id))
                    }
                    else -> error("Unknown notification type")
                }
            }
            return AlertSnapshot(tag, events, answered)
        }
    }
}
