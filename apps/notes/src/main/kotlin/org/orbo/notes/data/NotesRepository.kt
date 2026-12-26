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
}
