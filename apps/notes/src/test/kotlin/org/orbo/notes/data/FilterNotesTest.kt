package org.orbo.notes.data

import org.junit.Assert.assertEquals
import org.junit.Test

class FilterNotesTest {
  private val notes =
    listOf(
      Note(id = 1, title = "Shopping list", body = "Milk and eggs"),
      Note(id = 2, title = "Trip ideas", body = "Visit the coast"),
      Note(id = 3, title = "", body = "Untitled body about milk"),
    )

  @Test
  fun filterNotes_blankQueryReturnsAll() {
    assertEquals(notes, filterNotes(notes, ""))
    assertEquals(notes, filterNotes(notes, "   "))
  }

  @Test
  fun filterNotes_matchesTitleAndBodyCaseInsensitively() {
    assertEquals(listOf(notes[0], notes[2]), filterNotes(notes, "MILK"))
    assertEquals(listOf(notes[1]), filterNotes(notes, "trip"))
  }

  @Test
  fun filterNotes_noMatchReturnsEmpty() {
    assertEquals(emptyList<Note>(), filterNotes(notes, "zzzz"))
  }
}
