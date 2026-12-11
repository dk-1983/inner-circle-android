package store.v4rs.innercircle

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL

class InnerServerTest {
    private class Response(url: URL, val status: Int, val json: String) : HttpURLConnection(url) {
        val sent = ByteArrayOutputStream()
        override fun getOutputStream() = sent
        override fun getResponseCode() = status
        override fun getInputStream() = json.byteInputStream()
        override fun connect() {}
        override fun disconnect() {}
        override fun usingProxy() = false
    }

    @Test fun validatesPublicOrigin() {
        assertEquals("https://inner.example:8443", serverOrigin(" Inner.Example:8443/ "))
        assertEquals("https://inner.example", serverOrigin("https://inner.example:443/"))
        listOf("http://inner.example", "https://a@inner.example", "inner.example/chat",
            "inner.example?x=1", "inner.example#key", "inner.example:65536").forEach {
            assertTrue(it, runCatching { serverOrigin(it) }.isFailure)
        }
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
        api.signOut(session)
        val logout = requests.last()
        assertEquals("DELETE", logout.requestMethod)
        assertEquals("https://inner.example/api/v1/session", logout.url.toString())
        assertEquals("Bearer $token", logout.getRequestProperty("Authorization"))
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
