package store.v4rs.innercircle

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL

class InnerServerTest {
    @Test fun onlyPublicContactLinks() {
        val link = "innercircle://chat.example:8443/contact/anna"
        assertTrue(isContactLink(link))
        for (bad in listOf("$link?contact=bob", "$link#key=x", "$link/extra", "innercircle://user@chat.example/contact/anna"))
            assertFalse(isContactLink(bad))
    }
    private class Response(url: URL, val status: Int, val json: String) : HttpURLConnection(url) {
        val sent = ByteArrayOutputStream()
        override fun getOutputStream() = sent
        override fun getResponseCode() = status
        override fun getInputStream() = json.byteInputStream()
        override fun connect() {}
        override fun disconnect() {}
        override fun usingProxy() = false
    }

    @Test fun voiceAndVideoRequestOnlyTheirRuntimePermissions() {
        val audio = "android.webkit.resource.AUDIO_CAPTURE"
        val camera = "android.webkit.resource.VIDEO_CAPTURE"
        assertEquals(listOf("android.permission.RECORD_AUDIO"), mediaPermissions(arrayOf(audio)))
        assertEquals(listOf("android.permission.CAMERA"), mediaPermissions(arrayOf(camera)))
        assertEquals(listOf("android.permission.RECORD_AUDIO", "android.permission.CAMERA"),
            mediaPermissions(arrayOf(audio, camera, audio)))
        assertThrows(IllegalStateException::class.java) { mediaPermissions(arrayOf("unknown")) }
    }

    @Test fun mediaRequiresSelectedServerAndKnownResources() {
        val origin = "https://inner.example"
        val camera = "android.webkit.resource.VIDEO_CAPTURE"
        assertTrue(isMediaRequest(origin, "$origin:443/", arrayOf(camera)))
        for (source in listOf("http://inner.example", "$origin:8443", "$origin.other.test", "null")) {
            assertFalse(isMediaRequest(origin, source, arrayOf(camera)))
        }
        assertTrue(isMediaRequest(origin, origin, arrayOf(camera, "android.webkit.resource.AUDIO_CAPTURE")))
        assertFalse(isMediaRequest(origin, origin, arrayOf(camera, "unknown")))
        assertFalse(isMediaRequest(origin, origin, emptyArray()))
    }

    @Test fun alertsUseConditionalRequestsAndRejectMalformedEvents() {
        val tag = "\"" + "a".repeat(64) + "\""
        val id = "00000000-0000-4000-8000-000000000010"
        val item = """{"kind":"message","chat":"$id","id":"7"}"""
        val snapshot = AlertSnapshot.parse(tag, "[$item,$item]")
        assertEquals(setOf(Alert(id, "message", "7")), snapshot.events)
        assertTrue(runCatching { AlertSnapshot.parse(tag, "[" + item.replace("message", "call") + "]") }.isFailure)
        val session = Session("https://inner.example", "friend", "a".repeat(64), java.time.Instant.MAX)
        val server = InnerServer { url ->
            assertEquals("/api/v1/push/events", url.path)
            Response(url, 304, "")
        }
        assertNull(server.alerts(session, tag))
        assertThrows(HttpFailure::class.java) { server.alerts(session, null) }
    }

    @Test fun validatesPublicOrigin() {
        assertEquals("https://inner.example:8443", serverOrigin(" Inner.Example:8443/ "))
        assertEquals("https://inner.example", serverOrigin("https://inner.example:443/"))
        listOf("http://inner.example", "https://a@inner.example", "inner.example/chat",
            "inner.example?x=1", "inner.example#key", "inner.example:65536").forEach {
            assertTrue(it, runCatching { serverOrigin(it) }.isFailure)
        }
    }

    @Test fun firstSignInValidatesInvitationAndSeparatesSessionRequest() {
        val code = "c".repeat(64)
        val origin = "https://inner.example"
        val requests = mutableListOf<Response>()
        val api = InnerServer { url ->
            val reply = if (url.path.endsWith("/setup")) Response(url, 204, "")
                else Response(url, 201, """{"token":"$code","expiresAt":"2099-12-11T12:00:00Z"}""")
            requests.add(reply)
            reply
        }
        for (input in listOf(code, "$origin/#enroll=$code")) {
            api.setup(origin, "user", "new test password", input)
            val setup = requests.last()
            assertEquals("/api/v1/users/setup", setup.url.path)
            val data = JSONObject(setup.sent.toString("UTF-8"))
            assertEquals(code, data.getString("code"))
            assertFalse(data.has("remember"))
        }
        for (input in listOf("https://elsewhere.test/#enroll=$code", "$origin/#pair=$code", "$origin:8443/#enroll=$code")) {
            assertTrue(runCatching { api.setup(origin, "user", "new test password", input) }.isFailure)
        }
        assertEquals(2, requests.size)
        api.signIn(origin, "user", "new test password", remember = true)
        val login = JSONObject(requests.last().sent.toString("UTF-8"))
        assertTrue(login.getBoolean("remember"))
        assertFalse(login.has("code"))
    }

    @Test fun sendsSecondStepOnlyOnRequest() {
        val response = Response(java.net.URL("https://inner.example"), 201,
            """{"token":"aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa","expiresAt":"2099-12-11T12:00:00Z"}""")
        InnerServer { response }.signIn("inner.example", "user", "example", otp = "012345")
        assertEquals("012345", JSONObject(response.sent.toString("UTF-8")).getString("otp"))
        assertEquals(R.string.otp_required, Feedback.failure(403, false, "auth.otp_required"))
        assertEquals(R.string.otp_invalid, Feedback.failure(403, false, "auth.otp_invalid"))
        assertEquals(R.string.origin_error, Feedback.failure(403, false))
    }

    @Test fun exchangesPasswordThenRevokesOnlyThatSession() {
        val token = "a".repeat(64)
        val requests = mutableListOf<Response>()
        val api = InnerServer { url ->
            val response = if (requests.isEmpty()) Response(url, 201,
                """{"token":"$token","expiresAt":"2099-12-11T12:00:00Z"}""")
            else Response(url, 204, "")
            requests.add(response)
            response
        }
        val password = " пример \"pass\" "
        val session = api.signIn("inner.example", "test", password)
        val signIn = requests.single()
        assertEquals("POST", signIn.requestMethod)
        assertEquals("https://inner.example/api/v1/users/sign-in", signIn.url.toString())
        assertEquals("https://inner.example", signIn.getRequestProperty("Origin"))
        assertFalse(signIn.instanceFollowRedirects)
        val body = JSONObject(signIn.sent.toString("UTF-8"))
        assertEquals("test", body.getString("login"))
        assertEquals(password, body.getString("password"))
        assertFalse(body.has("otp"))
        api.signOut(session)
        val logout = requests.last()
        assertEquals("DELETE", logout.requestMethod)
        assertEquals("https://inner.example/api/v1/session", logout.url.toString())
        assertEquals("Bearer $token", logout.getRequestProperty("Authorization"))
    }

    @Test fun checksDeviceApprovalBeforeOpeningNativeSections() {
        val current = Session("https://inner.example", "test", "b".repeat(64), java.time.Instant.MAX)
        for (role in listOf("", "primary", "linked", "pending")) {
            val api = InnerServer { url ->
                assertEquals("/api/v1/session", url.path)
                Response(url, 200, if (role.isEmpty()) "{}" else """{"primaryRole":"$role"}""")
            }
            assertEquals(role == "pending", api.requiresApproval(current))
        }
        val expired = InnerServer { Response(it, 401, "") }
        assertEquals(401, assertThrows(HttpFailure::class.java) {
            expired.requiresApproval(current)
        }.status)
    }

    @Test fun listsOnlyTheCurrentSessionAcrossPages() {
        val token = "b".repeat(64)
        val current = Session("https://inner.example", "friend", token, java.time.Instant.MAX)
        val calls = mutableListOf<Response>()
        val api = InnerServer { url ->
            val ids = if (url.query == null) 1..100 else 100..101
            Response(url, 200, ids.joinToString(",", "[", "]") { """{"id":"$it","peer":"user$it"}""" })
                .also { calls.add(it) }
        }
        val chats = api.list(current, R.string.chats)
        assertEquals(101, chats.size)
        assertEquals("user101", chats.last().getString("peer"))
        assertEquals(listOf(null, "offset=100"), calls.map { it.url.query })
        calls.forEach {
            assertEquals("/api/v1/chats", it.url.path)
            assertEquals("Bearer $token", it.getRequestProperty("Authorization"))
        }
        val refused = InnerServer { Response(it, 401, "") }
        assertEquals(401, assertThrows(HttpFailure::class.java) {
            refused.list(current, R.string.chats)
        }.status)
    }

    @Test fun rejectsErrorsRedirectsAndInvalidSuccess() {
        for (code in listOf(401, 403, 429, 302)) {
            val api = InnerServer { Response(it, code, "") }
            assertEquals(code, assertThrows(HttpFailure::class.java) {
                api.signIn("inner.example", "test", "secret")
            }.status)
        }
        val bad = InnerServer { Response(it, 201, """{"token":"invalid","expiresAt":"2099-01-01T00:00:00Z"}""") }
        assertTrue(runCatching { bad.signIn("inner.example", "test", "secret") }.isFailure)
    }
}
