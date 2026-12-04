package app.moneta.feature.widgets

private const val RETRY_BASE_MILLIS = 30_000L
private const val RETRY_MAX_MILLIS = 30 * 60_000L

/** Pause before the next subscription after a failure: 30 s, then doubling (1, 2, 4, 8, 16 min), 30 min at most. */
fun retryDelayMillis(attempt: Long): Long = minOf(RETRY_BASE_MILLIS shl attempt.coerceIn(0, 6).toInt(), RETRY_MAX_MILLIS)
