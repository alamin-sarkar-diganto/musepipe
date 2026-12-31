package com.musepipe.app

/** Small screen replies: full screen text is the slowest part of a reply.
 *  Modes: full (default, compat) | short (first N lines) | diff (only lines
 *  added/removed vs previous reply) | none (no screen field content). */
object ScreenReply {
    fun apply(mode: String, screen: String, previous: String?, shortLines: Int = 25): String =
        when (mode.lowercase()) {
            "none" -> ""
            "short" -> screen.lineSequence().take(shortLines).joinToString("\n")
            "diff" -> diff(previous.orEmpty(), screen)
            else -> screen
        }

    fun diff(previous: String, current: String): String {
        if (previous == current) return "(no change)"
        val prev = previous.lineSequence().filter { it.isNotBlank() }.toSet()
        val cur = current.lineSequence().filter { it.isNotBlank() }.toSet()
        val added = cur - prev
        val removed = prev - cur
        if (added.isEmpty() && removed.isEmpty()) return "(no change)"
        val out = StringBuilder()
        added.forEach { out.append("+ ").append(it).append("\n") }
        removed.forEach { out.append("- ").append(it).append("\n") }
        return out.toString().trimEnd()
    }
}
