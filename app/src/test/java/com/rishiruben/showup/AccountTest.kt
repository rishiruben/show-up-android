package com.rishiruben.showup

import org.junit.Assert.assertEquals
import org.junit.Test

class AccountTest {
    @Test
    fun `a name can't push away or turn around the address next to it`() {
        assertEquals("Priya", Account.plain(" Priya\n\n\u202E\u2067 "))
        assertEquals(40, Account.plain("x".repeat(500)).length)
    }

    @Test
    fun `ordinary names stay as they are`() {
        for (name in listOf("Priya", "Arjun K.", "ஸ்ரீ", "José 💪")) assertEquals(name, Account.plain(name))
    }
}
