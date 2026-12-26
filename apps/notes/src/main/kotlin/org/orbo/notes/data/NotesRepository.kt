package org.orbo.notes.data

import android.content.Context
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/** Local-only repository. All storage is Room/SQLite in app-private
 *  storage; nothing is sent anywhere. */
class NotesRepository(context: Context) {
    private val dao = NotesDatabaseProvider.get(context).noteDao()

    val notes: Flow<List<Note>> = dao.observeAll().map { list -> list.map { it.toDomain() } }

    suspend fun create(): Long {
        val now = System.currentTimeMillis()
        return dao.insert(
            NoteEntity(title = "", body = "", pinned = false, createdAt = now, updatedAt = now),
        )
    }

    suspend fun getById(id: Long): Note? = dao.getById(id)?.toDomain()

    suspend fun save(note: Note) {
        dao.update(note.toEntity(updatedAt = System.currentTimeMillis()))
    }

    suspend fun setPinned(note: Note, pinned: Boolean) {
        dao.update(note.copy(pinned = pinned).toEntity(updatedAt = note.updatedAt))
    }

    suspend fun delete(note: Note) {
        dao.deleteById(note.id)
    }

    suspend fun deleteById(id: Long) {
        dao.deleteById(id)
    }

    /** Re-inserts a snapshot with its original id (undo). */
    suspend fun restore(note: Note) {
        dao.insert(note.toEntity())
    }

    suspend fun importNotes(notes: List<Note>) {
        dao.insertAll(notes.map { it.copy(id = 0).toEntity() })
    }

    /** Serializes notes to the export file format (see PLAN.md). */
    fun exportJson(notes: List<Note>): String {
        val array = org.json.JSONArray()
        notes.forEach { note ->
            array.put(
                org.json.JSONObject()
                    .put("title", note.title)
                    .put("body", note.body)
                    .put("pinned", note.pinned)
                    .put("createdAt", note.createdAt)
                    .put("updatedAt", note.updatedAt),
            )
        }
        return org.json.JSONObject()
            .put("app", "orbo-notes")
            .put("version", 1)
            .put("notes", array)
            .toString(2)
    }

    companion object {
        /** Import safety limits: files/entries beyond these are rejected
         *  before anything is inserted, so a huge or hostile file cannot
         *  crash the app or damage existing notes. */
        const val MAX_IMPORT_BYTES = 10 * 1024 * 1024
        const val MAX_IMPORT_NOTES = 10_000
        const val MAX_TITLE_CHARS = 10_000
        const val MAX_BODY_CHARS = 250_000
    }

    /** Parses an export file (object with "notes" array, or a bare array).
     *  Blank entries are skipped; ids are regenerated on import.
     *  Throws IllegalArgumentException when over the note-count limit. */
    fun parseImportJson(text: String): List<Note> {
        val trimmed = text.trim()
        val array =
            if (trimmed.startsWith("[")) {
                org.json.JSONArray(trimmed)
            } else {
                org.json.JSONObject(trimmed).getJSONArray("notes")
            }
        if (array.length() > MAX_IMPORT_NOTES) {
            throw IllegalArgumentException("too many notes: ${array.length()}")
        }
        val now = System.currentTimeMillis()
        val result = mutableListOf<Note>()
        for (i in 0 until array.length()) {
            val item = array.optJSONObject(i) ?: continue
            val title = item.optString("title", "")
            val body = item.optString("body", "")
            if (title.isBlank() && body.isBlank()) continue
            if (title.length > MAX_TITLE_CHARS || body.length > MAX_BODY_CHARS) continue
            result += Note(
                title = title,
                body = body,
                pinned = item.optBoolean("pinned", false),
                createdAt = item.optLong("createdAt", now),
                updatedAt = item.optLong("updatedAt", now),
            )
        }
        return result
    }
}
