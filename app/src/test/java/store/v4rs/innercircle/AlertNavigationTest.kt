package store.v4rs.innercircle

import org.junit.Assert.*
import org.junit.Test

class AlertNavigationTest {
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
