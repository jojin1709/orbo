package org.orbo.launcher.ui.main

/**
 * Range (0-based, end-exclusive via last index) of [label] that matches the
 * trimmed [query], case-insensitive. Empty when the query is blank or only
 * matches the package name, not the label.
 */
internal fun matchRanges(label: String, query: String): List<IntRange> {
  val q = query.trim()
  if (q.isEmpty()) return emptyList()
  val start = label.indexOf(q, ignoreCase = true)
  if (start < 0) return emptyList()
  return listOf(start until start + q.length)
}
