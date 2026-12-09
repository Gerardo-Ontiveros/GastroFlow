package com.gastroflow.phone.data

import com.gastroflow.phone.data.settings.ServerConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ServerConfigTest {
    @Test
    fun `parses what the waiter types`() {
        assertEquals(ServerConfig("10.0.2.2", 3000), ServerConfig.parse("ws://10.0.2.2:3000"))
        assertEquals(ServerConfig("192.168.1.5", 4000), ServerConfig.parse(" 192.168.1.5:4000/ "))
        assertEquals(ServerConfig("192.168.1.5", 3000), ServerConfig.parse("192.168.1.5"))
        assertEquals("ws://10.0.2.2:3000", ServerConfig().url)
    }

    @Test
    fun `rejects bad addresses`() {
        assertNull(ServerConfig.parse(""))
        assertNull(ServerConfig.parse("ws://host:99999"))
        assertNull(ServerConfig.parse("ws://my host:3000"))
        assertNull(ServerConfig.parse("http://x:3000"))
    }
}
