package tv.miqat.core

/** Elapsed deadlines in epoch milliseconds. An offline device catches up once. */
object UpdateCadence {
    const val INTERVAL = 6L * 60 * 60 * 1000

    fun deadline(now: Long, saved: Long): Long =
        if (saved <= 0L) now + INTERVAL else minOf(saved, now + INTERVAL)
}
