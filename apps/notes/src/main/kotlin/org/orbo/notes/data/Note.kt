package org.orbo.notes.data

import java.util.Locale

/** Domain note. Stored locally in Room; never leaves the device except
 *  through user-initiated export files. */
data class Note(
    val id: Long = 0,
    val title: String = "",
    val body: String = "",
    val pinned: Boolean = false,
    val createdAt: Long = 0L,
    val updatedAt: Long = 0L,
)

/** Pure filter used by the list search: blank query returns all notes in
 *  their existing order; otherwise matches title/body case-insensitively. */
fun filterNotes(notes: List<Note>, query: String): List<Note> {
    val q = query.trim().lowercase(Locale.ROOT)
    if (q.isEmpty()) return notes
    return notes.filter { note ->
        note.title.lowercase(Locale.ROOT).contains(q) ||
            note.body.lowercase(Locale.ROOT).contains(q)
    }
}
