package store.v4rs.innercircle

import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.time.Instant
import java.util.UUID

class InnerPushTest {
    @Test(timeout = 15000) fun receiveWithoutActivityAndClearOnRemoteEnd() {
        val chat = UUID.randomUUID().toString()
        val call = UUID.randomUUID().toString()
        val tag = "\"" + "a".repeat(64) + "\""
        val ring = JSONObject().put("chat",chat).put("id",call).put("video",false)
            .put("kind","call.incoming").put("incoming",true)
            .put("expiresAt",Instant.now().plusSeconds(43).toString())
        val frames = listOf(
            JSONObject().put("tag",tag).put("events",org.json.JSONArray().put(ring)),
            JSONObject().put("tag",tag),
            JSONObject().put("tag",tag.replace("a","b")).put("events",org.json.JSONArray())
        )
        MockWebServer().use { server ->
            server.enqueue(MockResponse().withWebSocketUpgrade(object : WebSocketListener() {
                override fun onOpen(webSocket: WebSocket, response: Response) {
                    frames.forEach { webSocket.send(it.toString()) }
                }
            }))
            server.start()
            val session = Session(server.url("/").toString().trimEnd('/'),"fixture","fixture",Instant.now().plusSeconds(60))
            val received = mutableListOf<AlertSnapshot?>()
            class Done : Exception()
            try {
                InnerPush.listen(session) {
                    received.add(it)
                    if (received.size == 3) throw Done()
                }
            } catch (_: Done) {}
            assertEquals(call,received[0]!!.events.single().id)
            assertNull(received[1])
            assertTrue(received[2]!!.events.isEmpty())
            val request = server.takeRequest()
            assertEquals("/api/v2/push/stream",request.path)
            assertNotNull(request.getHeader("Authorization"))
        }
    }
}
