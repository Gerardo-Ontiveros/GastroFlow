package com.gastroflow.tv.ui

import com.gastroflow.tv.data.settings.ServerConfig
import com.gastroflow.tv.order
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FormatTest {
    @Test
    fun `elapsed time`() {
        assertEquals("00:00", formatElapsed(0))
        assertEquals("00:59", formatElapsed(59_999))
        assertEquals("01:00", formatElapsed(60_000))
        assertEquals("75:03", formatElapsed(75 * 60_000L + 3_000))
        assertEquals("00:00", formatElapsed(-5_000))
    }

    @Test
    fun `progress against the estimate`() {
        val o = order("a", estimatedMinutes = 10)
        assertEquals(0.5f, timeProgress(5 * 60_000L, o), 0.001f)
        assertEquals(1.2f, timeProgress(12 * 60_000L, o), 0.001f)
        assertEquals(0f, timeProgress(1_000, order("b", estimatedMinutes = 0)), 0f)
    }

    @Test
    fun `server config validation`() {
        assertEquals(ServerConfig("192.168.1.20", 3000), ServerConfig.validate(" 192.168.1.20 ", "3000"))
        assertEquals("ws://10.0.2.2:3000", ServerConfig().url)
        assertNull(ServerConfig.validate("", "3000"))
        assertNull(ServerConfig.validate("a b", "3000"))
        assertNull(ServerConfig.validate("host/path", "3000"))
        assertNull(ServerConfig.validate("host", "0"))
        assertNull(ServerConfig.validate("host", "70000"))
        assertNull(ServerConfig.validate("host", "abc"))
    }
}
