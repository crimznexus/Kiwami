package ani.dantotsu.media.manga.mangareader

/** Map a one-based saved page to an adapter index. Reversal precedes spread pairing. */
internal fun readerPosition(page: Int, count: Int, dual: Boolean, reversed: Boolean): Int {
    if (count <= 0) return 0
    val bounded = page.coerceIn(1, count)
    val index = if (reversed) count - bounded else bounded - 1
    return if (dual) index / 2 else index
}
