package org.orbo.files.data

import org.junit.Assert.assertEquals
import org.junit.Test

class FileEntryTest {
  private fun file(name: String, size: Long = 0, modified: Long = 0, dir: Boolean = false) =
    FileEntry(
      documentId = name,
      name = name,
      mimeType = if (dir) "vnd.android.document/directory" else "text/plain",
      size = size,
      lastModified = modified,
      isDirectory = dir,
    )

  @Test
  fun uniqueName_noConflictReturnsDesired() {
    assertEquals("a.txt", uniqueName(setOf("b.txt"), "a.txt"))
    assertEquals("README", uniqueName(setOf("a.txt"), "README"))
  }

  @Test
  fun uniqueName_incrementsBeforeExtension() {
    assertEquals("a (1).txt", uniqueName(setOf("a.txt"), "a.txt"))
    assertEquals("a (2).txt", uniqueName(setOf("a.txt", "a (1).txt"), "a.txt"))
    assertEquals("README (1)", uniqueName(setOf("README"), "README"))
    assertEquals(".hidden (1)", uniqueName(setOf(".hidden"), ".hidden"))
  }

  @Test
  fun sortEntries_foldersFirstThenName() {
    val entries = listOf(file("b.txt"), file("Adir", dir = true), file("a.txt"))
    assertEquals(
      listOf("Adir", "a.txt", "b.txt"),
      sortEntries(entries, SortMode.NAME).map { it.name },
    )
  }

  @Test
  fun sortEntries_sizeAndDateModes() {
    val entries =
      listOf(
        file("small.txt", size = 10, modified = 300),
        file("big.txt", size = 999, modified = 100),
        file("mid.txt", size = 100, modified = 200),
      )
    assertEquals(
      listOf("big.txt", "mid.txt", "small.txt"),
      sortEntries(entries, SortMode.SIZE).map { it.name },
    )
    assertEquals(
      listOf("small.txt", "mid.txt", "big.txt"),
      sortEntries(entries, SortMode.DATE).map { it.name },
    )
  }

  @Test
  fun filterEntries_matchesNameCaseInsensitively() {
    val entries = listOf(file("Hello.txt"), file("photo.jpg"), file("hello-notes.md"))
    assertEquals(
      listOf("Hello.txt", "hello-notes.md"),
      filterEntries(entries, "HELLO").map { it.name },
    )
    assertEquals(entries, filterEntries(entries, ""))
  }
}
