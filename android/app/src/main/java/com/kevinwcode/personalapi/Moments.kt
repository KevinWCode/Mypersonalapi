package com.kevinwcode.personalapi

import org.json.JSONObject
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import kotlin.math.roundToInt

/**
 * The two moments to look forward to: a short **morning card** once last night's sleep is in ("Slept 7.8 h · Prime
 * Condition. Level 12 Ranger. 9 quests today.") and a **Sunday recap** of the week ("1,840 XP, up 12% on last week.
 * Strength reached level 9. Best day Thursday."). Pure: built from the /game-b JSON, so it's tested on the JVM and
 * shows the same numbers as the Character page. [MomentsNotifier] decides when to post them.
 */
object Moments {
    data class Card(val title: String, val text: String)

    /** The morning card is posted once a day, at the first sync from 06:00 with last night's sleep, or at 10:00 without. */
    val MORNING_FROM: LocalTime = LocalTime.of(6, 0)
    val MORNING_LATEST: LocalTime = LocalTime.of(10, 0)
    /** The recap goes out on Sunday from 18:00. */
    val RECAP_FROM: LocalTime = LocalTime.of(18, 0)

    fun morningDue(now: LocalTime, sleepIn: Boolean) = now >= MORNING_FROM && (sleepIn || now >= MORNING_LATEST)
    fun recapDue(day: LocalDate, now: LocalTime) = day.dayOfWeek == DayOfWeek.SUNDAY && now >= RECAP_FROM

    private fun count(n: Double) = WidgetText.count(n)

    fun hours(minutes: Double): String = String.format(java.util.Locale.UK, "%.1f", minutes / 60).removeSuffix(".0") + " h"

    /** "Level 12 · Ranger", or "Level 3 · Adventurer" before a class. */
    fun who(game: JSONObject): String {
        val cls = game.optJSONObject("class")?.optString("name").orEmpty().ifEmpty { "Adventurer" }
        return "Level ${game.optInt("level", 1)} · $cls"
    }

    /**
     * Today's grade, when the rules give one ("day": {"grade", "title", "why", "best"}), else the morning condition
     * (Prime Condition, Rest Day, Steady).
     */
    fun dayTitle(game: JSONObject): String? {
        game.optJSONObject("day")?.optString("title")?.takeIf { it.isNotEmpty() }?.let { return it }
        val c = game.optJSONObject("condition") ?: return null
        return if (c.optString("state") == "prime") "Prime Condition" else c.optString("name").ifEmpty { null }
    }

    fun morning(game: JSONObject, sleepMinutes: Double?): Card {
        val quests = game.optJSONObject("today")?.optJSONArray("metrics")
        val open = (0 until (quests?.length() ?: 0)).count { i -> quests!!.getJSONObject(i).let { it.getInt("xp") < it.getInt("max") } }
        val title = listOfNotNull(
            sleepMinutes?.takeIf { it > 0 }?.let { "Slept ${hours(it)}" } ?: "No sleep synced",
            dayTitle(game),
        ).joinToString(" · ")
        val why = game.optJSONObject("day")?.optJSONArray("why")?.optString(0)?.takeIf { it.isNotEmpty() }
        val text = listOfNotNull(
            who(game) + ".",
            if (open == 1) "1 quest today." else "$open quests today.",
            why,
        ).joinToString(" ")
        return Card(title, text)
    }

    /** What last Sunday's recap saw, to compare this week with. Saved by [MomentsNotifier]. */
    data class Snapshot(val level: Int, val groups: Map<String, Int>) {
        fun encode(): String = JSONObject().put("level", level).put("groups", JSONObject(groups as Map<*, *>)).toString()

        companion object {
            fun decode(s: String?): Snapshot? = runCatching {
                val o = JSONObject(s!!)
                val g = o.getJSONObject("groups")
                Snapshot(o.getInt("level"), g.keys().asSequence().associateWith { g.getInt(it) })
            }.getOrNull()
        }
    }

    fun snapshot(game: JSONObject): Snapshot {
        val groups = game.optJSONArray("groups")
        val levels = (0 until (groups?.length() ?: 0)).associate { i ->
            val g = groups!!.getJSONObject(i)
            g.getString("ability") to g.getInt("level")
        }
        return Snapshot(game.optInt("level", 1), levels)
    }

    data class Week(val xp: Double, val previousXp: Double, val bestDay: LocalDate?, val bestXp: Double, val days: Int)

    /** The 7 days ending [end] from the game's daily history, and the 7 before them. */
    fun week(game: JSONObject, end: LocalDate): Week {
        val history = game.optJSONArray("history")
        val xp = (0 until (history?.length() ?: 0)).associate { i ->
            val h = history!!.getJSONObject(i)
            LocalDate.parse(h.getString("date")) to h.optDouble("xp", 0.0)
        }
        val days = (0..6).map { end.minusDays(it.toLong()) }
        val before = (7..13).map { end.minusDays(it.toLong()) }
        val best = days.filter { (xp[it] ?: 0.0) > 0 }.maxByOrNull { xp[it] ?: 0.0 }
        return Week(days.sumOf { xp[it] ?: 0.0 }, before.sumOf { xp[it] ?: 0.0 }, best, best?.let { xp[it] } ?: 0.0, days.count { it in xp })
    }

    fun recap(game: JSONObject, end: LocalDate, last: Snapshot?): Card {
        val w = week(game, end)
        val now = snapshot(game)
        val change = when {
            w.previousXp <= 0 -> null
            else -> ((w.xp - w.previousXp) / w.previousXp * 100).roundToInt()
        }
        val title = "Your week: ${count(w.xp)} XP" + when {
            change == null -> ""
            change > 0 -> ", up $change%"
            change < 0 -> ", down ${-change}%"
            else -> ", same as last week"
        }
        val ups = last?.let { prev ->
            now.groups.filter { (k, v) -> v > (prev.groups[k] ?: v) }.map { (k, v) -> "$k reached level $v" }
        }.orEmpty()
        val levels = last?.let { now.level - it.level } ?: 0
        val lines = mutableListOf<String>()
        if (levels > 0) lines += "Up $levels level${if (levels == 1) "" else "s"} to ${who(game)}."
        else lines += "${who(game)}."
        if (ups.isNotEmpty()) lines += ups.take(3).joinToString(", ").replaceFirstChar { it.uppercase() } + "."
        weekGrades(game)?.let { lines += it }
        w.bestDay?.let { lines += "Best day: ${it.dayOfWeek.name.lowercase().replaceFirstChar { c -> c.uppercase() }} (${count(w.bestXp)} XP)." }
        topStreak(game)?.let { lines += it }
        return Card(title, lines.joinToString(" "))
    }

    /** "Days: 1 great, 4 good, 2 rough." from the rules' grades for the last 7 days ("days" on /game-b), when given. */
    fun weekGrades(game: JSONObject): String? {
        val days = game.optJSONArray("days") ?: return null
        val grades = (0 until days.length()).map { days.getJSONObject(it).optString("grade") }.filter { it.isNotEmpty() }
        if (grades.isEmpty()) return null
        val parts = listOf("great", "good", "rough", "bad").mapNotNull { g -> grades.count { it == g }.takeIf { it > 0 }?.let { "$it $g" } }
        return "Days: ${parts.joinToString(", ")}."
    }

    /** "Longest streak: reading, 9 days." when one is going (3 days or more). */
    fun topStreak(game: JSONObject): String? {
        val streaks = game.optJSONArray("streaks") ?: return null
        val top = (0 until streaks.length()).map { streaks.getJSONObject(it) }.maxByOrNull { it.optInt("days") } ?: return null
        val days = top.optInt("days")
        if (days < 3) return null
        return "Longest streak going: ${top.optString("label").lowercase()}, $days ${top.optString("unit").ifEmpty { "days" }}."
    }
}
