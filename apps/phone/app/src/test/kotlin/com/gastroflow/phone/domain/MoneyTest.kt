package com.gastroflow.phone.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MoneyTest {
    @Test
    fun `cents to pesos`() {
        assertEquals("$0.00", formatPesos(0))
        assertEquals("$0.05", formatPesos(5))
        assertEquals("$0.50", formatPesos(50))
        assertEquals("$95.00", formatPesos(9500))
        assertEquals("$85.50", formatPesos(8550))
        assertEquals("$1,234.56", formatPesos(123456))
        assertEquals("$1,000,000.01", formatPesos(100000001))
        assertEquals("-$3.20", formatPesos(-320))
    }

    @Test
    fun `no floating point error`() {
        // 0.1 + 0.2 in Double is 0.30000000000000004; in cents it is just 30.
        assertEquals("$0.30", formatPesos(10L + 20L))
    }

    @Test
    fun `pesos text to cents`() {
        assertEquals(8550L, parsePesos("$85.50"))
        assertEquals(8550L, parsePesos("85.5"))
        assertEquals(123400L, parsePesos("1,234"))
        assertNull(parsePesos("12.345"))
        assertNull(parsePesos("abc"))
    }

    @Test
    fun `bill estimate matches the protocol example`() {
        // PROTOCOL.md, bill:create: subtotal 28500, 10 %, between 2.
        assertEquals(BillEstimate(28500, 2850, 31350, 15675), estimateBill(28500, 10, 2))
    }

    @Test
    fun `tip rounds half up and per person rounds up`() {
        // 9500 × 15 % = 1425; 10925 / 3 = 3641.67 → 3642 (nobody pays less than their share)
        assertEquals(BillEstimate(9500, 1425, 10925, 3642), estimateBill(9500, 15, 3))
        // 4050 × 10 % = 405; 4045 × 10 % = 404.5 → 405
        assertEquals(405L, estimateBill(4045, 10, 1).tip)
    }

    @Test
    fun `custom tip is a whole percent from 0 to 30`() {
        assertEquals(12, parseTipPercent("12"))
        assertEquals(30, parseTipPercent(" 30 % "))
        assertEquals(0, parseTipPercent("0"))
        assertNull(parseTipPercent("31"))
        assertNull(parseTipPercent("-1"))
        assertNull(parseTipPercent("12.5"))
    }
}
