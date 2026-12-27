package org.orbo.dialer.data

import org.junit.Assert.assertEquals
import org.junit.Test

class DialerDataTest {
    @Test
    fun digitsOnly_stripsFormatting() {
        assertEquals("1234567890", digitsOnly("(123) 456-7890"))
        assertEquals("112", digitsOnly("1-1-2"))
        assertEquals("", digitsOnly("*#"))
    }

    @Test
    fun formatNumber_groupsDigitsWithOptionalPlus() {
        assertEquals("123", formatNumber("123"))
        assertEquals("123 456", formatNumber("123456"))
        assertEquals("123 456 7890", formatNumber("(123) 456-7890"))
        assertEquals("+919 876 5432 10", formatNumber("+919876543210"))
        assertEquals("123 456 7890 1234", formatNumber("12345678901234"))
        assertEquals("", formatNumber(""))
    }

    @Test
    fun filterContacts_matchesNameOrDigits() {
        val contacts = listOf(
            ContactEntry(1, "Alice", "(123) 456-7890"),
            ContactEntry(2, "Bob", "+91 98765 43210"),
        )
        assertEquals(listOf("Alice"), filterContacts(contacts, "ali").map { it.name })
        assertEquals(listOf("Bob"), filterContacts(contacts, "98765").map { it.name })
        assertEquals(2, filterContacts(contacts, "  ").size)
    }

    @Test
    fun filterCallLog_matchesDigits() {
        val calls = listOf(
            CallEntry(1, "1234567890", 100L, 1, 30L),
            CallEntry(2, "9876543210", 200L, 2, 0L),
        )
        assertEquals(listOf(2L), filterCallLog(calls, "9876").map { it.id })
    }
}
