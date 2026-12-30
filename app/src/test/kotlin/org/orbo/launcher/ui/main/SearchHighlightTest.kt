package org.orbo.launcher.ui.main

import org.junit.Assert.assertEquals
import org.junit.Test

class SearchHighlightTest {
  @Test
  fun blankQueryHasNoRanges() {
    assertEquals(emptyList<IntRange>(), matchRanges("Camera", ""))
    assertEquals(emptyList<IntRange>(), matchRanges("Camera", "   "))
  }

  @Test
  fun caseInsensitiveRange() {
    assertEquals(listOf(0..2), matchRanges("Camera", "CAM"))
  }

  @Test
  fun innerMatch() {
    assertEquals(listOf(2..4), matchRanges("MyCamera", "cam"))
  }

  @Test
  fun trimsQuery() {
    assertEquals(listOf(0..2), matchRanges("Camera", "  cam "))
  }

  @Test
  fun noLabelMatchWhenOnlyPackageMatches() {
    assertEquals(emptyList<IntRange>(), matchRanges("Camera", "camera2"))
  }
}
