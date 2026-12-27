package org.orbo.dialer.data

/** Pure helpers for phone numbers, contacts and call-log filtering. */

data class ContactEntry(
    val id: Long,
    val name: String,
    val number: String,
)

data class CallEntry(
    val id: Long,
    val number: String,
    val date: Long,
    val type: Int,
    val durationSec: Long,
)

/** Strips all formatting; keeps digits only. */
fun digitsOnly(input: String): String = input.filter { it.isDigit() }

/** Groups digits as 3-3-4-4… with an optional leading '+'. */
fun formatNumber(raw: String): String {
    val trimmed = raw.trim()
    if (trimmed.isEmpty()) return ""
    val plus = trimmed.startsWith("+")
    val digits = digitsOnly(trimmed)
    if (digits.isEmpty()) return if (plus) "+" else ""
    val groups = mutableListOf<String>()
    var start = 0
    while (start < digits.length) {
        val size = when (groups.size) {
            0, 1 -> 3
            else -> 4
        }
        groups += digits.substring(start, minOf(start + size, digits.length))
        start += size
    }
    return (if (plus) "+" else "") + groups.joinToString(" ")
}

fun filterContacts(contacts: List<ContactEntry>, query: String): List<ContactEntry> {
    val q = query.trim().lowercase(java.util.Locale.ROOT)
    if (q.isEmpty()) return contacts
    val digitQuery = digitsOnly(q)
    return contacts.filter {
        it.name.lowercase(java.util.Locale.ROOT).contains(q) ||
            (digitQuery.isNotEmpty() && digitsOnly(it.number).contains(digitQuery))
    }
}

fun filterCallLog(calls: List<CallEntry>, query: String): List<CallEntry> {
    val q = query.trim().lowercase(java.util.Locale.ROOT)
    if (q.isEmpty()) return calls
    val digitQuery = digitsOnly(q)
    return calls.filter {
        it.number.lowercase(java.util.Locale.ROOT).contains(q) ||
            (digitQuery.isNotEmpty() && digitsOnly(it.number).contains(digitQuery))
    }
}
