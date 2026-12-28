package org.orbo.messages.data

import org.junit.Assert.assertEquals
import org.junit.Test

class MessageDataTest {
    private fun sms(
        id: Long,
        threadId: Long,
        body: String,
        date: Long,
        incoming: Boolean = true,
        read: Boolean = true,
    ) = SmsMessage(
        id = id,
        threadId = threadId,
        address = "100$threadId",
        body = body,
        date = date,
        type = if (incoming) 1 else 2,
        isRead = read,
        isIncoming = incoming,
    )

    @Test
    fun snippet_collapsesWhitespaceAndCapsLength() {
        assertEquals("Hello world", snippet("  Hello\n\n world  "))
        assertEquals(10, snippet("123456789012345", 10).length)
    }

    @Test
    fun groupConversations_summarizesLatestAndUnread() {
        val messages = listOf(
            sms(1, 10, "first", 100L),
            sms(2, 10, "latest\nmessage", 300L, read = false),
            sms(3, 20, "other", 200L, incoming = false),
        )
        val groups = sortConversations(groupConversations(messages))
        assertEquals(listOf(10L, 20L), groups.map { it.threadId })
        assertEquals("latest message", groups[0].snippet)
        assertEquals(1, groups[0].unreadCount)
        assertEquals(2, groups[0].messageCount)
        assertEquals(0, groups[1].unreadCount)
    }

    @Test
    fun filterConversations_matchesAddressOrSnippet() {
        val groups = listOf(
            Conversation(1, "1001", "Hello there", 100L, 0, 1),
            Conversation(2, "2002", "Lunch at noon", 200L, 2, 3),
        )
        assertEquals(listOf(2L), filterConversations(groups, "lunch").map { it.threadId })
        assertEquals(listOf(1L), filterConversations(groups, "1001").map { it.threadId })
        assertEquals(2, filterConversations(groups, "   ").size)
    }
}
