package dev.parallax.desk

/** A call was not made because it would pass a limit. Nothing failed, so the step can run again later. */
class LimitReached(val bucket: String, val retryAt: Long) : Exception("The limit for $bucket has been reached.")

data class Limit(val bucket: String, val window: Long, val max: Int)

private const val MINUTE = 60_000L
private const val HOUR = 60 * MINUTE
const val DAY = 24 * HOUR

/**
 * Counts every outside call. Monid lists limits per provider. Its social provider allows 50 calls an hour and 200 a day on these
 * routes. Search and page reading belong to another provider, with 30 searches a minute, 500 an hour, and 1,000 pages a day.
 * The key may be used elsewhere, so the desk stops a little earlier.
 */
class Usage(private val calls: Calls, private val settings: () -> Settings, private val clock: () -> Long = System::currentTimeMillis) {
    interface Calls {
        fun count(bucket: String, since: Long): Int
        fun oldest(bucket: String, since: Long): Long?
        fun add(bucket: String, at: Long)
    }

    private fun limits(bucket: String): List<Limit> = when (bucket) {
        SOCIAL -> listOf(Limit(SOCIAL, HOUR, 45), Limit(SOCIAL, DAY, 180))
        SEARCH -> listOf(Limit(SEARCH, MINUTE, 25), Limit(SEARCH, HOUR, 400), Limit(SEARCH, DAY, settings().searches))
        PAGES -> listOf(Limit(PAGES, MINUTE, 120), Limit(PAGES, DAY, 800))
        AI -> listOf(Limit(AI, DAY, settings().aiRequests))
        else -> error("Unknown limit $bucket")
    }

    /** Records the call before it is sent: a lost reply still counts. */
    @Synchronized fun take(bucket: String, amount: Int = 1) {
        val now = clock()
        for (limit in limits(bucket)) {
            if (calls.count(bucket, now - limit.window) + amount > limit.max)
                throw LimitReached(bucket, (calls.oldest(bucket, now - limit.window) ?: now) + limit.window)
        }
        repeat(amount) { calls.add(bucket, now) }
    }
    fun today(bucket: String) = calls.count(bucket, clock() - DAY)

    companion object { const val SOCIAL = "social"; const val SEARCH = "searches"; const val PAGES = "pages"; const val AI = "AI requests" }
}

data class Settings(val searches: Int = 200, val aiRequests: Int = 200)
