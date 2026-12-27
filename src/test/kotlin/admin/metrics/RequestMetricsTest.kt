package admin.metrics

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Tests for the in memory traffic numbers of the API */

class RequestMetricsTest {
    @Test
    fun `paths are reduced to their shape`() {
        assertEquals("/api/v1/me/days/{date}", RequestMetrics.normalize("/api/v1/me/days/2026-05-01"))
        assertEquals("/api/v1/me/habits/{habit}", RequestMetrics.normalize("/api/v1/me/habits/WATER"))
        assertEquals("/api/v1/users/{id}", RequestMetrics.normalize("/api/v1/users/42"))
        assertEquals("/health", RequestMetrics.normalize("/health"))
        assertEquals("(hors API)", RequestMetrics.normalize("/wp-login.php"))
    }

    @Test
    fun `requests and errors are counted in the current minute`() {
        val before = RequestMetrics.snapshot()
        RequestMetrics.record("GET", "/api/v1/me", 200, 12_000, "test-1")
        RequestMetrics.record("GET", "/api/v1/me", 500, 30_000, "test-2")
        val after = RequestMetrics.snapshot()
        assertEquals(before.lastHourRequests + 2, after.lastHourRequests)
        assertEquals(before.lastHourServerErrors + 1, after.lastHourServerErrors)
        assertTrue(after.recentErrors.any { it.requestId == "test-2" && it.status == 500 })
        assertEquals(60, after.minutes.size)
    }
}
