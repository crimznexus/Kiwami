package ani.dantotsu.media.manga.mangareader

import org.junit.Assert.assertEquals
import org.junit.Test

class ReaderPagesTest {
    private fun indices(count: Int, dual: Boolean, reversed: Boolean) =
        (1..count).map { readerPosition(it, count, dual, reversed) }

    @Test fun singlePages() {
        assertEquals(listOf(0, 1, 2), indices(3, false, false))
        assertEquals(listOf(2, 1, 0), indices(3, false, true))
    }

    @Test fun oddSpreadsReverseBeforePairing() {
        assertEquals(listOf(0, 0, 1, 1, 2), indices(5, true, false))
        assertEquals(listOf(2, 1, 1, 0, 0), indices(5, true, true))
    }

    @Test fun evenSpreadsAndSinglePage() {
        assertEquals(listOf(0, 0, 1, 1), indices(4, true, false))
        assertEquals(listOf(1, 1, 0, 0), indices(4, true, true))
        assertEquals(listOf(0), indices(1, true, true))
    }

    @Test fun staleOrMissingProgressIsBounded() {
        assertEquals(0, readerPosition(1, 0, true, true))
        assertEquals(0, readerPosition(0, 5, true, false))
        assertEquals(2, readerPosition(99, 5, true, false))
        assertEquals(0, readerPosition(99, 5, true, true))
    }
}
