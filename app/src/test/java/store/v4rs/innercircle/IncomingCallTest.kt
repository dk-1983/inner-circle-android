package store.v4rs.innercircle

import org.junit.Assert.*
import org.junit.Test
import java.time.Instant

class IncomingCallTest {
    @Test fun wakeIsScopedAndExpires() {
        val data = mapOf("kind" to "call", "binding" to "abc", "expires" to "30")
        assertTrue(validWake(data,"abc",29))
        assertFalse(validWake(data,"abc",30))
        assertFalse(validWake(data,"def",29))
        assertFalse(validWake(data,null,29))
        assertFalse(validWake(data + ("kind" to "answer"),"abc",29))
    }

    @Test fun onlyReceivedEnvelopesAreAcknowledged() {
        val row = """{"chat":"$chat","sequence":"51","envelope":{"ciphertext":"YQ=="}}"""
        assertEquals(mapOf(chat to listOf("51")), deliveryGroups(org.json.JSONArray("[$row]")))
        assertTrue(runCatching { deliveryGroups(org.json.JSONArray("[" + row.replace("YQ==","") + "]")) }.isFailure)
    }

    private val now = Instant.parse("2026-12-19T15:00:00Z")
    private val tag = "\"" + "a".repeat(64) + "\""
    private val id = "00000000-0000-4000-8000-000000000022"
    private val chat = "00000000-0000-4000-8000-000000000010"
    private val ring = """{"kind":"call.incoming","chat":"$chat","id":"$id","incoming":true,"video":true,"expiresAt":"2026-12-19T15:00:12Z"}"""
    private fun snapshot(body: String) = AlertSnapshot.parse(tag, "[$body]", true, now)

    @Test fun streamRequiresSnapshotAndRejectsHeartbeatGaps() {
        val frames = PushFrames()
        val heartbeat = org.json.JSONObject().put("tag",tag)
        assertTrue(runCatching { frames.accept(heartbeat.toString()) }.isFailure)
        val start = org.json.JSONObject().put("tag",tag).put("events",org.json.JSONArray())
        assertTrue(frames.accept(start.toString())!!.events.isEmpty())
        assertNull(frames.accept(heartbeat.toString()))
        assertTrue(runCatching { frames.accept(heartbeat.put("tag",tag.replace("a","b")).toString()) }.isFailure)
    }

    @Test fun callsAreScopedAndBounded() {
        val event = snapshot("$ring,$ring").events.single()
        assertTrue(event.video)
        assertEquals(12000L, event.remaining(now))
        assertEquals(45000L, event.remaining(now.minusSeconds(120)))
        assertEquals(0L, event.remaining(now.plusSeconds(12)))
        assertTrue(snapshot(ring.replace("15:00:12", "14:59:59")).events.isEmpty())
        assertTrue(runCatching { snapshot(ring.replace(id, "invalid")) }.isFailure)
        assertTrue(runCatching { snapshot(ring.replace("true", "false")) }.isFailure)
    }

    @Test fun onlyFreshRingsAndMessagesProduceNotifications() {
        val accepted = """{"kind":"call.accepted","chat":"$chat","id":"$id","answeredHere":true}"""
        val message = """{"kind":"message.new","chat":"$chat","id":"17"}"""
        val result = snapshot("""$accepted,$message,{"kind":"device.approval"},{"kind":"call.ended"}""")
        assertEquals(setOf(Alert(chat,"message","17")),result.events)
        assertEquals(setOf(id), result.answered)
        assertTrue(snapshot(accepted.replace("true","false")).answered.isEmpty())
        for (kind in listOf("declined","cancelled","missed","ended"))
            assertTrue(snapshot(ring.replace("incoming",kind)).events.isEmpty())
    }
}
