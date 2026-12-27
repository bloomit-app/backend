package admin

import kotlin.test.Test
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Tests for the IP allow list of the admin panel */

class IpRangeTest {
    @Test
    fun `single IPv4 address`() {
        val range = IpRange.parse("203.0.113.7")
        assertTrue(range.contains("203.0.113.7"))
        assertFalse(range.contains("203.0.113.8"))
    }

    @Test
    fun `IPv4 CIDR range, also written as mapped IPv6`() {
        val range = IpRange.parse("192.168.1.0/24")
        assertTrue(range.contains("192.168.1.200"))
        assertTrue(range.contains("::ffff:192.168.1.5"))
        assertFalse(range.contains("192.168.2.1"))
    }

    @Test
    fun `IPv6 CIDR range`() {
        val range = IpRange.parse("2001:db8::/32")
        assertTrue(range.contains("2001:db8:1234::1"))
        assertFalse(range.contains("2001:db9::1"))
        assertFalse(range.contains("10.0.0.1"))
    }

    @Test
    fun `host names are never resolved`() {
        assertFalse(IpRange.parse("10.0.0.0/8").contains("localhost"))
        assertFailsWith<IllegalArgumentException> { IpRange.parse("example.com") }
    }

    @Test
    fun `empty allow list lets everyone in`() {
        val config = AdminConfig.fromEnv().copy(allowedIps = emptyList())
        assertTrue(config.isAllowed("198.51.100.1"))
    }
}
