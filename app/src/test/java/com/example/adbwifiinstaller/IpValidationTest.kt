package com.example.adbwifiinstaller

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class IpValidationTest {
    @Test
    fun acceptsCompleteIpv4() {
        assertTrue(isValidIpv4OrLocalhost("192.168.1.105"))
        assertTrue(isValidIpv4OrLocalhost("10.0.0.2"))
        assertTrue(isValidIpv4OrLocalhost("localhost"))
    }

    @Test
    fun rejectsPartialOrOutOfRangeIp() {
        assertFalse(isValidIpv4OrLocalhost("192.168.1."))
        assertFalse(isValidIpv4OrLocalhost("192.168.1"))
        assertFalse(isValidIpv4OrLocalhost("192.168.1.256"))
        assertFalse(isValidIpv4OrLocalhost(""))
        assertFalse(isValidIpv4OrLocalhost("192.168.1.24:5555"))
    }
}
