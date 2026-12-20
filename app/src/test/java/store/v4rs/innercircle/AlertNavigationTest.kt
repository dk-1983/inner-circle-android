package store.v4rs.innercircle

import org.junit.Assert.*
import org.junit.Test

class AlertNavigationTest {
    @Test fun badgeRequiresPermissionRunningServiceChannelsAndConnection() {
        assertEquals("blocked", alertBadge(false,true,false,R.string.listening))
        assertEquals("off", alertBadge(true,false,false,R.string.listening))
        assertEquals("partial", alertBadge(true,true,true,R.string.listening))
        assertEquals("starting", alertBadge(true,true,false,R.string.connecting))
        assertEquals("offline", alertBadge(true,true,false,R.string.reconnecting))
        assertEquals("on", alertBadge(true,true,false,R.string.listening))
    }

    @Test fun restoreNeedsPermissionAndAnUnexpiredOptedInAccount() {
        val now = java.time.Instant.parse("2026-12-20T00:00:00Z")
        val session = Session("https://inner.example","alex","fixture",now.plusSeconds(60))
        val enabled: (String) -> Boolean = { it == "alerts:https://inner.example/alex" }
        assertSame(session, eligibleAlertSession(session,true,now,enabled))
        assertNull(eligibleAlertSession(null,true,now,enabled))
        assertNull(eligibleAlertSession(session,false,now,enabled))
        assertNull(eligibleAlertSession(session,true,session.expires,enabled))
        assertNull(eligibleAlertSession(session,true,now) { false })
        assertNull(eligibleAlertSession(Session(session.origin,"bob","fixture",session.expires),true,now,enabled))
        assertNull(eligibleAlertSession(Session("https://other.example","alex","fixture",session.expires),true,now,enabled))
    }

    @Test fun previewIsBoundedAndOptional() {
        assertNull(MessageCard.parse(null))
        assertNull(MessageCard.parse("null"))
        assertNull(MessageCard.parse("x".repeat(65537)))
        assertNull(MessageCard.parse("""{"title":"Test","body":"a\nb"}"""))
        assertEquals("Photo",MessageCard.parse("""{"title":"Test","body":"Photo"}""")?.body)
    }
    @Test fun onlyDirectTapsOnTheSelectedServerOpenControls() {
        val origin = "https://inner.example:8443"
        val url = "$origin/?notifications=native"
        assertTrue(canOpenAlerts(origin, url, true, true))
        assertFalse(canOpenAlerts(origin, url, false, true))
        assertFalse(canOpenAlerts(origin, url, true, false))
        assertFalse(canOpenAlerts(origin, "$url&enable=1", true, true))
        assertFalse(canOpenAlerts(origin, url.replace(":8443", ""), true, true))
        assertFalse(canOpenAlerts(origin, url.replace("inner.", "other."), true, true))
        assertEquals(Feedback.WARNING, Feedback.category(R.string.notifications_denied))
        assertEquals(Feedback.SUCCESS, Feedback.category(R.string.alerts_on))
    }
}
