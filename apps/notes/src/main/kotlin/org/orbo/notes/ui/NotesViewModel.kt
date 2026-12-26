package org.orbo.notes.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import org.orbo.notes.data.Note
import org.orbo.notes.data.NotesRepository

class NotesViewModel(private val repository: NotesRepository) : ViewModel() {
    val notes: StateFlow<List<Note>> =
        repository.notes.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    suspend fun create(): Long = repository.create()

    suspend fun getById(id: Long): Note? = repository.getById(id)

    fun save(note: Note) {
        viewModelScope.launch { repository.save(note) }
    }

    fun setPinned(note: Note, pinned: Boolean) {
        viewModelScope.launch { repository.setPinned(note, pinned) }
    }

    fun delete(note: Note) {
        viewModelScope.launch { repository.delete(note) }
    }

    fun restore(note: Note) {
        viewModelScope.launch { repository.restore(note) }
    }

    suspend fun deleteById(id: Long) {
        repository.deleteById(id)
    }

    fun buildExportJson(notes: List<Note>): String = repository.exportJson(notes)

    suspend fun importFromJson(text: String): Int {
        val parsed = repository.parseImportJson(text)
        repository.importNotes(parsed)
        return parsed.size
    }
}
