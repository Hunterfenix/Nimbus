package io.github.hunterfenix.nimbus.core.domain.refresh

import io.github.hunterfenix.nimbus.core.domain.refresh.RefreshPolicy.Decision
import io.github.hunterfenix.nimbus.core.domain.refresh.RefreshPolicy.FailureState
import io.github.hunterfenix.nimbus.core.domain.refresh.RefreshPolicy.Reason
import java.time.Duration
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

class RefreshPolicyTest {
    private val policy = RefreshPolicy()
    private val now = Instant.parse("2026-11-29T10:00:00Z")
    private fun ago(minutes: Long) = now - Duration.ofMinutes(minutes)

    @Test fun `no cache fetches`() = assertEquals(Decision.Fetch, policy.decide(now, null, null, force = false))

    @Test fun `fresh cache is reused`() {
        val d = assertIs<Decision.Skip>(policy.decide(now, ago(10), null, force = false))
        assertEquals(Reason.Fresh, d.reason)
        assertEquals(ago(10) + Duration.ofMinutes(30), d.retryAt)
    }

    @Test fun `stale cache fetches`() = assertEquals(Decision.Fetch, policy.decide(now, ago(31), null, force = false))

    @Test fun `forced refresh is throttled to one per minute`() {
        assertEquals(Reason.TooSoon, assertIs<Decision.Skip>(policy.decide(now, now - Duration.ofSeconds(20), null, true)).reason)
        assertEquals(Decision.Fetch, policy.decide(now, ago(2), null, force = true))
    }

    @Test fun `backoff after failures blocks automatic refresh but not forced`() {
        val failure = FailureState(consecutiveFailures = 3, lastFailureAt = ago(1), rateLimited = false) // backoff 2 min
        assertEquals(Reason.BackingOff, assertIs<Decision.Skip>(policy.decide(now, ago(60), failure, false)).reason)
        assertEquals(Decision.Fetch, policy.decide(now, ago(60), failure, force = true))
        assertEquals(Decision.Fetch, policy.decide(now + Duration.ofMinutes(2), ago(60), failure, false))
    }

    @Test fun `rate limit is respected even when forced`() {
        val failure = FailureState(1, ago(5), rateLimited = true)
        val d = assertIs<Decision.Skip>(policy.decide(now, ago(120), failure, force = true))
        assertEquals(Reason.RateLimited, d.reason)
        assertEquals(ago(5) + Duration.ofMinutes(30), d.retryAt)
        assertEquals(Decision.Fetch, policy.decide(now + Duration.ofMinutes(26), ago(120), failure, force = false))
    }

    @Test fun `backoff grows exponentially and is capped`() {
        assertEquals(Duration.ZERO, policy.backoff(0))
        assertEquals(Duration.ofSeconds(30), policy.backoff(1))
        assertEquals(Duration.ofSeconds(60), policy.backoff(2))
        assertEquals(Duration.ofSeconds(240), policy.backoff(4))
        assertEquals(Duration.ofMinutes(15), policy.backoff(10))
        assertEquals(Duration.ofMinutes(15), policy.backoff(1000))
    }
}
