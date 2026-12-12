package com.example.security

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.math.ceil

sealed interface RateLimitDecision {
    data object Allowed : RateLimitDecision
    data class Blocked(val retryAfterSeconds: Long, val reason: String) : RateLimitDecision
}

class RateLimiter(
    private val maxRequestsPerWindow: Int = 12,
    private val windowMs: Long = 60_000L,
    private val minIntervalMs: Long = 800L,
    private val clockMs: () -> Long = { System.currentTimeMillis() },
) {
    private val mutex = Mutex()
    private val requestTimestamps = ArrayDeque<Long>()
    private var lastRequestMs: Long = 0L
    private var serverBlockedUntilMs: Long = 0L

    suspend fun tryAcquire(): RateLimitDecision = mutex.withLock {
        val now = clockMs()

        if (now < serverBlockedUntilMs) {
            val waitSeconds = ceil((serverBlockedUntilMs - now) / 1000.0).toLong().coerceAtLeast(1L)
            return RateLimitDecision.Blocked(
                retryAfterSeconds = waitSeconds,
                reason = "Search API rate limit reached. Please wait ${waitSeconds}s before searching again.",
            )
        }

        if (lastRequestMs > 0L && now - lastRequestMs < minIntervalMs) {
            val waitSeconds = ceil((minIntervalMs - (now - lastRequestMs)) / 1000.0).toLong().coerceAtLeast(1L)
            return RateLimitDecision.Blocked(
                retryAfterSeconds = waitSeconds,
                reason = "Searching too quickly. Please wait ${waitSeconds}s.",
            )
        }

        while (requestTimestamps.isNotEmpty() && now - requestTimestamps.first() >= windowMs) {
            requestTimestamps.removeFirst()
        }

        if (requestTimestamps.size >= maxRequestsPerWindow) {
            val oldest = requestTimestamps.first()
            val waitMs = (windowMs - (now - oldest)).coerceAtLeast(1_000L)
            val waitSeconds = ceil(waitMs / 1000.0).toLong().coerceAtLeast(1L)
            return RateLimitDecision.Blocked(
                retryAfterSeconds = waitSeconds,
                reason = "Rate limit reached ($maxRequestsPerWindow searches/min). Please wait ${waitSeconds}s.",
            )
        }

        requestTimestamps.addLast(now)
        lastRequestMs = now
        return RateLimitDecision.Allowed
    }

    suspend fun recordServerRateLimit(retryAfterSeconds: Long?) = mutex.withLock {
        val now = clockMs()
        val delayMs = ((retryAfterSeconds ?: 15L).coerceIn(1L, 120L)) * 1000L
        serverBlockedUntilMs = maxOf(serverBlockedUntilMs, now + delayMs)
    }
}
