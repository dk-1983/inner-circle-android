package store.v4rs.innercircle

import org.junit.Assert.*
import org.junit.Test

class MobileProofTest {
    @Test fun challengeIsOriginBound() {
        val nonce = "A".repeat(43) + "="
        val first = MobileProof.challenge("https://one.example", nonce)
        assertEquals(32, first.size)
        assertFalse(first.contentEquals(MobileProof.challenge("https://two.example", nonce)))
        assertTrue(runCatching { MobileProof.challenge("http://one.example", nonce) }.isFailure)
        assertTrue(runCatching { MobileProof.challenge("https://one.example", "short") }.isFailure)
    }
}
