package org.orbo.messages.data

import java.util.Locale

/** One local SMS row (read-only). */
data class SmsMessage(
    val id: Long,
    val threadId: Long,
    val address: String,
    val body: String,
    val date: Long,
    val type: Int,
    val isRead: Boolean,
    val isIncoming: Boolean,
)

/** One conversation summary derived from its messages. */
data class Conversation(
    val threadId: Long,
    val address: String,
    val snippet: String,
    val date: Long,
    val unreadCount: Int,
    val messageCount: Int,
)

/** Collapses whitespace/newlines for list previews. */
fun snippet(body: String, maxLength: Int = 90): String {
    val flat = body.trim().replace(Regex("\\s+"), " ")
    return if (flat.length <= maxLength) flat else flat.take(maxLength - 1) + "…"
}

/** Groups messages by thread and summarizes each conversation. */
fun groupConversations(messages: List<SmsMessage>): List<Conversation> =
    messages.groupBy { it.threadId }.map { (threadId, list) ->
        val latest = list.maxByOrNull { it.date } ?: list.first()
        Conversation(
            threadId = threadId,
            address = latest.address,
            snippet = snippet(latest.body),
            date = latest.date,
            unreadCount = list.count { it.isIncoming && !it.isRead },
            messageCount = list.size,
        )
    }

/** Newest conversation first, then thread id for stable ordering. */
fun sortConversations(conversations: List<Conversation>): List<Conversation> =
    conversations.sortedWith(compareByDescending<Conversation> { it.date }.thenBy { it.threadId })

fun filterConversations(conversations: List<Conversation>, query: String): List<Conversation> {
    val q = query.trim().lowercase(Locale.ROOT)
    if (q.isEmpty()) return conversations
    return conversations.filter {
        it.address.lowercase(Locale.ROOT).contains(q) ||
            it.snippet.lowercase(Locale.ROOT).contains(q)
    }
}
