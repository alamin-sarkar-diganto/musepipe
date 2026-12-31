package com.musepipe.app

sealed interface PipeAction {
    data class Tap(val text: String) : PipeAction
    data class TapAt(val x: Float, val y: Float) : PipeAction
    data class Swipe(val x1: Float, val y1: Float, val x2: Float, val y2: Float) : PipeAction
    data class Type(val text: String) : PipeAction
    data class Open(val pkg: String) : PipeAction
    data object ReadScreen : PipeAction
    data object Back : PipeAction
    data object Home : PipeAction
    data object Done : PipeAction
    data class LongPress(val text: String) : PipeAction
    data object ScrollDown : PipeAction
    data object ScrollUp : PipeAction
    data class Wait(val ms: Long) : PipeAction
    data object Recents : PipeAction
    data object Notifications : PipeAction
    data class Find(val text: String) : PipeAction
    data class WaitFor(val text: String, val ms: Long) : PipeAction
    data object ClearText : PipeAction
    data object PressEnter : PipeAction
    data class OpenUrl(val url: String) : PipeAction
    data class TapDesc(val text: String) : PipeAction
    data class TapExact(val text: String) : PipeAction
    data class React(val text: String, val emoji: String) : PipeAction
}

object ActionProtocol {
    const val MAX_PLAN_STEPS = 10

    fun prompt(command: String, screen: String): String =
        "[MusePipe] Command: $command\nScreen:\n$screen\n" +
            "Reply ONLY JSON: one action {\"action\":\"tap\",\"text\":\"Settings\"} " +
            "or a plan array of up to $MAX_PLAN_STEPS actions " +
            "[{\"action\":\"open\",\"package\":\"com.android.settings\"},{\"action\":\"tap\",\"text\":\"Display\"}]. " +
            "Actions: tap text, tap_at x y (0-1000), swipe x1 y1 x2 y2, type text, " +
            "open package, long_press text, scroll_down, scroll_up, wait ms (max 5000), wait_for text ms, find text, clear_text, press_enter, open_url url, tap_desc text, tap_exact text, react text emoji, recents, notifications, read, back, home, done. No other text."

    fun parse(raw: String): PipeAction? = parseObject(raw)

    /** Every action object in [raw], in order, capped at [MAX_PLAN_STEPS]. */
    fun parsePlan(raw: String): List<PipeAction> =
        Regex("""\{[^{}]*"action"[^{}]*\}""").findAll(raw)
            .mapNotNull { parseObject(it.value) }
            .take(MAX_PLAN_STEPS)
            .toList()

    private fun parseObject(raw: String): PipeAction? {
        val s = raw.substringAfter("{", "").substringBeforeLast("}", "")
        if (s.isBlank()) return null
        fun str(k: String) = Regex(""""$k"\s*:\s*"((?:\\.|[^"\\])*)"""")
            .find(s)?.groupValues?.get(1)?.replace("\\\"", "\"")?.replace("\\\\", "\\")
        fun num(k: String) = Regex(""""$k"\s*:\s*(-?[0-9.]+)""")
            .find(s)?.groupValues?.get(1)?.toFloatOrNull()
        return when (str("action")) {
            "tap" -> str("text")?.let { PipeAction.Tap(it) }
            "tap_at" -> PipeAction.TapAt(num("x") ?: return null, num("y") ?: return null)
            "swipe" -> PipeAction.Swipe(
                num("x1") ?: return null, num("y1") ?: return null,
                num("x2") ?: return null, num("y2") ?: return null,
            )
            "type" -> str("text")?.let { PipeAction.Type(it) }
            "open" -> str("package")?.let { PipeAction.Open(it) }
            "read" -> PipeAction.ReadScreen
            "back" -> PipeAction.Back
            "home" -> PipeAction.Home
            "done" -> PipeAction.Done
            "long_press" -> str("text")?.let { PipeAction.LongPress(it) }
            "scroll_down" -> PipeAction.ScrollDown
            "scroll_up" -> PipeAction.ScrollUp
            "wait" -> PipeAction.Wait((num("ms")?.toLong() ?: 1000L).coerceIn(0L, 5000L))
            "recents" -> PipeAction.Recents
            "notifications" -> PipeAction.Notifications
            "find" -> str("text")?.let { PipeAction.Find(it) }
            "wait_for" -> str("text")?.let { PipeAction.WaitFor(it, (num("ms")?.toLong() ?: 10000L).coerceIn(0L, 30000L)) }
            "clear_text" -> PipeAction.ClearText
            "press_enter" -> PipeAction.PressEnter
            "open_url" -> str("url")?.let { PipeAction.OpenUrl(it) }
            "tap_desc" -> str("text")?.let { PipeAction.TapDesc(it) }
            "tap_exact" -> str("text")?.let { PipeAction.TapExact(it) }
            "react" -> str("text")?.let { t -> str("emoji")?.let { e -> PipeAction.React(t, e) } }
            else -> null
        }
    }
}
