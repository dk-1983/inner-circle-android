package store.v4rs.innercircle

import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.time.Instant
import java.util.Locale

internal class HttpFailure(val status: Int, val feedback: String? = null) : IOException()
internal class Session(val origin: String, val login: String, val token: String, val expires: Instant)

internal fun serverOrigin(input: String): String {
    val address = input.trim()
    val uri = URI(if ("://" in address) address else "https://$address")
    require(uri.scheme.equals("https", true) && uri.host != null &&
        uri.rawUserInfo == null && uri.rawQuery == null && uri.rawFragment == null &&
        uri.rawPath in listOf("", "/") && !uri.rawAuthority.endsWith(":") &&
        (uri.port == -1 || uri.port in 1..65535))
    val port = if (uri.port == 443) -1 else uri.port
    return URI("https", null, uri.host.lowercase(Locale.ROOT), port, null, null, null).toASCIIString()
}

internal fun enrollmentCode(origin: String, input: String): String {
    val value = input.trim()
    val code = if (value.contains('#')) {
        val uri = URI(value)
        require(uri.scheme.equals("https", true) && serverOrigin(value.substringBefore('#')) == origin)
        require(uri.rawFragment.startsWith("enroll="))
        uri.rawFragment.removePrefix("enroll=")
    } else value
    require(code.matches(Regex("[0-9a-f]{64}")))
    return code
}

internal class InnerServer(
    private val open: (URL) -> HttpURLConnection = { it.openConnection() as HttpURLConnection }
) {
    private fun connection(origin: String, path: String, method: String) =
        open(URL(origin + path)).apply {
            requestMethod = method
            instanceFollowRedirects = false
            connectTimeout = 10000
            readTimeout = 15000
            useCaches = false
            setRequestProperty("Accept", "application/json")
            setRequestProperty("Origin", origin)
        }

    fun setup(origin: String, login: String, password: String, invitation: String) {
        val code = enrollmentCode(origin, invitation)
        val http = connection(origin, "/api/v1/users/setup", "POST")
        try {
            sendCredentials(http, login, password, code = code)
            if (http.responseCode != 204) throw HttpFailure(http.responseCode)
        } finally {
            http.disconnect()
        }
    }

    private fun sendCredentials(http: HttpURLConnection, login: String, password: String,
                                remember: Boolean = false, code: String? = null, otp: String? = null) {
        http.doOutput = true
        http.setRequestProperty("Content-Type", "application/json")
        val payload = JSONObject().put("login", login).put("password", password)
        if (otp != null) payload.put("otp", otp)
        if (remember) payload.put("remember", true)
        if (code != null) payload.put("code", code)
        val body = payload.toString().toByteArray()
        http.setFixedLengthStreamingMode(body.size)
        http.outputStream.use { it.write(body) }
    }

    fun signIn(address: String, login: String, password: String, remember: Boolean = false, otp: String? = null): Session {
        val origin = serverOrigin(address)
        val http = connection(origin, "/api/v1/users/sign-in", "POST")
        try {
            sendCredentials(http, login, password, remember, otp = otp)
            if (http.responseCode != 201) throw HttpFailure(http.responseCode, http.getHeaderField("Inner-Feedback"))
            val bytes = ByteArray(4097)
            var size = 0
            http.inputStream.use { stream ->
                while (size < bytes.size) {
                    val read = stream.read(bytes, size, bytes.size - size)
                    if (read == -1) break
                    size += read
                }
            }
            require(size < bytes.size)
            val json = JSONObject(String(bytes, 0, size, Charsets.UTF_8))
            val token = json.getString("token")
            val expires = Instant.parse(json.getString("expiresAt"))
            require(token.matches(Regex("[0-9a-f]{64}")) && expires.isAfter(Instant.now()))
            return Session(origin, login, token, expires)
        } finally {
            http.disconnect()
        }
    }

    private fun read(session: Session, path: String): String {
        val http = connection(session.origin, path, "GET")
        try {
            http.setRequestProperty("Authorization", "Bearer " + session.token)
            if (http.responseCode != 200) throw HttpFailure(http.responseCode)
            return http.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        } finally {
            http.disconnect()
        }
    }

    fun requiresApproval(session: Session): Boolean {
        val info = JSONObject(read(session, "/api/v1/session"))
        return when (info.optString("primaryRole")) {
            "", "linked", "primary" -> false
            "pending" -> true
            else -> throw IOException("Unsupported device role")
        }
    }

    fun list(session: Session, section: Int): List<JSONObject> {
        val rows = linkedMapOf<String, JSONObject>()
        val path = when (section) {
            R.string.chats -> "/api/v1/chats"
            R.string.calls -> "/api/v1/calls"
            R.string.devices -> "/api/v1/linked-devices"
            R.string.profile -> return listOf(JSONObject(read(session, "/api/v1/profile")))
            else -> error("Invalid section")
        }
        var offset = 0
        do {
            val suffix = if (offset == 0) "" else "?offset=$offset"
            val page = org.json.JSONArray(read(session, path + suffix))
            for (index in 0 until page.length()) {
                val row = page.getJSONObject(index)
                rows.putIfAbsent(row.getString("id"), row)
            }
            offset += page.length()
        } while (section == R.string.chats && page.length() == 100)
        return rows.values.toList()
    }

    fun alerts(session: Session, tag: String?, v2: Boolean = false): AlertSnapshot? {
        val http = connection(session.origin, if (v2) "/api/v2/push/events" else "/api/v1/push/events", "GET")
        try {
            http.setRequestProperty("Authorization", "Bearer " + session.token)
            if (tag != null) http.setRequestProperty("If-None-Match", tag)
            if (http.responseCode == 304 && tag != null) return null
            if (http.responseCode != 200) throw HttpFailure(http.responseCode)
            val etag = requireNotNull(http.getHeaderField("ETag"))
            val body = http.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            return AlertSnapshot.parse(etag, body, v2)
        } finally {
            http.disconnect()
        }
    }

    private fun submit(session: Session, path: String, method: String, body: JSONObject?): String {
        val http = connection(session.origin, "/api/v1/" + path, method)
        try {
            http.setRequestProperty("Authorization", "Bearer " + session.token)
            if (body != null) {
                http.setRequestProperty("Content-Type", "application/json")
                http.doOutput = true
                http.outputStream.use { it.write(body.toString().toByteArray()) }
            }
            if (http.responseCode !in listOf(200, 204)) throw HttpFailure(http.responseCode)
            return if (http.responseCode == 204) "" else http.inputStream.bufferedReader().use { it.readText() }
        } finally { http.disconnect() }
    }

    fun acknowledgeWake(session: Session, event: Alert) {
        val body = JSONObject().put("chat", event.chat)
        if (event.kind == "call") body.put("call",event.id) else body.put("sequence",event.id)
        submit(session, "push/received", "POST", body)
    }

    fun bindWake(session: Session, token: String): String =
        JSONObject(submit(session, "push/android", "PUT", JSONObject().put("token", token))).getString("binding")

    fun unbindWake(session: Session) { submit(session, "push/subscription", "DELETE", null) }

    // Only acknowledge envelopes actually received. Never advance viewed or openedThrough.
    fun receivePending(session: Session, active: () -> Boolean): Boolean {
        repeat(4) {
            if (!active()) return false
            val rows = org.json.JSONArray(read(session, "/api/v1/push/inbox"))
            if (rows.length() == 0) return false
            val groups = deliveryGroups(rows)
            for ((chat, ids) in groups) {
                if (!active()) return false
                submit(session, "chats/$chat/receipts", "POST", JSONObject().put("delivered", org.json.JSONArray(ids)))
            }
            if (rows.length() < 16) return false
        }
        return true
    }

    fun signOut(session: Session) {
        val http = connection(session.origin, "/api/v1/session", "DELETE")
        try {
            http.setRequestProperty("Authorization", "Bearer " + session.token)
            if (http.responseCode !in listOf(204, 401)) throw HttpFailure(http.responseCode)
        } finally {
            http.disconnect()
        }
    }
}
