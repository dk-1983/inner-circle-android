package store.v4rs.innercircle

import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayInputStream

class SharedContentTest {
    @Test fun limitsAndEmptySelection() {
        assertTrue(validShare(0,"https://example.org"))
        assertTrue(validShare(10,""))
        assertFalse(validShare(11,""))
        assertFalse(validShare(0," "))
        assertFalse(validShare(1,"a".repeat(4001)))
        assertEquals(Feedback.INFO,Feedback.category(R.string.share_upload))
        assertEquals(Feedback.SUCCESS,Feedback.category(R.string.share_sent))
    }

    @Test fun chunksStayBoundedEvenWithShortReads() {
        val bytes = ByteArray(SHARE_BLOCK+27) { it.toByte() }
        val stream = object : ByteArrayInputStream(bytes) {
            override fun read(b: ByteArray, off: Int, len: Int) = super.read(b,off,minOf(len,121))
        }
        val first = readBlock(stream,bytes.size.toLong())
        val last = readBlock(stream,27)
        assertEquals(SHARE_BLOCK,first.size)
        assertArrayEquals(bytes,first + last)
    }

    @Test fun rejectTruncatedExtendedAndOversizedData() {
        for (size in listOf(0L,2L,4L,MAX_SHARED_SIZE+1))
            assertTrue(runCatching { readBlock(ByteArrayInputStream(ByteArray(3)),size) }.isFailure)
        assertTrue(runCatching { readBlock(ByteArrayInputStream(ByteArray(3)),3,SHARE_BLOCK+1) }.isFailure)
    }
}
