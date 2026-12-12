package app.helsing85.finance.core.domain.security

/**
 * When the app locks again after being left, as the old app's Autolock: after some minutes away, at once, or only when
 * the app starts. [minutes] is the stored form: 0 at once, -1 only at the start, otherwise the minutes.
 */
@JvmInline
value class Autolock(val minutes: Int) {
    init {
        require(minutes >= -1) { "Not an autolock: $minutes" }
    }

    /**
     * Whether coming back at [now] after leaving at [leftAt], both in milliseconds, must lock. Leaving and coming back
     * always counts from the moment of leaving, so a clock turned back never unlocks.
     */
    fun locksOnReturn(leftAt: Long, now: Long): Boolean = when {
        minutes == ONLY_AT_START -> false
        minutes == AT_ONCE -> true
        now < leftAt -> true
        else -> now - leftAt >= minutes * 60_000L
    }

    companion object {
        const val AT_ONCE = 0
        const val ONLY_AT_START = -1

        /** The old app's default. */
        val DEFAULT = Autolock(5)

        val CHOICES = listOf(Autolock(AT_ONCE), Autolock(1), Autolock(5), Autolock(15), Autolock(30), Autolock(ONLY_AT_START))
    }
}
