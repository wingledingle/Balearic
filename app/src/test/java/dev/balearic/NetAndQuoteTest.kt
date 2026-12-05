package dev.balearic

import dev.balearic.shell.shQuote
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetAddress

class NetAndQuoteTest {
    private fun ts(a: String) = Net.isTailscale(InetAddress.getByName(a))

    @Test fun tailscaleRanges() {
        assertTrue(ts("100.64.0.1"))
        assertTrue(ts("100.101.102.103"))
        assertTrue(ts("100.127.255.254"))
        assertFalse(ts("100.128.0.1"))
        assertFalse(ts("100.63.255.255"))
        assertFalse(ts("192.168.1.10"))
        assertFalse(ts("10.0.0.1"))
        assertTrue(ts("fd7a:115c:a1e0::1"))
        assertFalse(ts("fd7a:115c:a1e1::1"))
    }

    @Test fun shellQuoting() {
        assertEquals("'abc'", shQuote("abc"))
        assertEquals("'it'\\''s'", shQuote("it's"))
        assertEquals("'; rm -rf / #'", shQuote("; rm -rf / #"))
        assertEquals("'\$(reboot)'", shQuote("\$(reboot)"))
    }
}
