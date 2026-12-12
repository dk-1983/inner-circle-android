package store.v4rs.innercircle

import org.json.JSONArray
import java.util.UUID

internal data class Alert(val chat: String, val kind: String, val id: String) {
    val key get() = "$kind/$chat/$id"
}

internal data class AlertSnapshot(val tag: String, val events: Set<Alert>) {
    companion object {
        fun parse(tag: String, body: String): AlertSnapshot {
            require(tag.matches(Regex("\"[a-f0-9]{64}\"")))
            val rows = JSONArray(body)
            require(rows.length() <= 100)
            val events = mutableSetOf<Alert>()
            for (index in 0 until rows.length()) {
                val row = rows.getJSONObject(index)
                val chat = UUID.fromString(row.getString("chat")).toString()
                val kind = row.getString("kind")
                val id = row.getString("id")
                when (kind) {
                    "message" -> require(id.toLong() > 0 && id.toLong().toString() == id)
                    "call" -> require(UUID.fromString(id).toString() == id)
                    else -> error("Unknown notification type")
                }
                events.add(Alert(chat, kind, id))
            }
            return AlertSnapshot(tag, events)
        }
    }
}
