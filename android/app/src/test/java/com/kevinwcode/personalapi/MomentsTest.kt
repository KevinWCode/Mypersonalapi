package com.kevinwcode.personalapi

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime

class MomentsTest {
    private val sunday = LocalDate.of(2026, 12, 27)

    private fun game(
        level: Int = 12, cls: String = "Ranger", quests: List<Pair<Int, Int>> = listOf(100 to 100, 0 to 125, 20 to 60),
        history: Map<LocalDate, Double> = emptyMap(), groups: Map<String, Int> = mapOf("STR" to 9, "WIS" to 5),
        condition: Pair<String, String>? = "prime" to "Prime Condition", day: JSONObject? = null,
        streaks: List<Triple<String, Int, String>> = emptyList(),
    ) = JSONObject()
        .put("level", level)
        .put("class", JSONObject().put("name", cls))
        .put("today", JSONObject().put("metrics", JSONArray(quests.map { JSONObject().put("label", "q").put("xp", it.first).put("max", it.second) })))
        .put("history", JSONArray(history.map { (d, xp) -> JSONObject().put("date", d.toString()).put("xp", xp) }))
        .put("groups", JSONArray(groups.map { (a, l) -> JSONObject().put("ability", a).put("level", l) }))
        .put("streaks", JSONArray(streaks.map { JSONObject().put("label", it.first).put("days", it.second).put("unit", it.third) }))
        .apply {
            condition?.let { put("condition", JSONObject().put("state", it.first).put("name", it.second)) }
            day?.let { put("day", it) }
        }

    @Test
    fun morningCardSaysSleepConditionAndQuestsLeft() {
        val c = Moments.morning(game(), 468.0)
        assertEquals("Slept 7.8 h · Prime Condition", c.title)
        assertEquals("Level 12 · Ranger. 2 quests today.", c.text)
    }

    @Test
    fun morningCardUsesTheDayGradeAndItsReasonWhenGiven() {
        val day = JSONObject().put("grade", "rough").put("title", "Rough day").put("why", JSONArray(listOf("Short night: 5.2 h", "Drinks last night")))
        val c = Moments.morning(game(day = day), 312.0)
        assertEquals("Slept 5.2 h · Rough day", c.title)
        assertTrue(c.text.endsWith("Short night: 5.2 h"))
    }

    @Test
    fun morningWithoutSleepSaysSoAndBeforeAClassIsAnAdventurer() {
        val c = Moments.morning(game(level = 1, cls = "", condition = null, quests = listOf(0 to 50)), null)
        assertEquals("No sleep synced", c.title)
        assertEquals("Level 1 · Adventurer. 1 quest today.", c.text)
    }

    @Test
    fun morningWaitsForSleepUntilTen() {
        assertFalse(Moments.morningDue(LocalTime.of(5, 50), true))
        assertTrue(Moments.morningDue(LocalTime.of(6, 30), true))
        assertFalse(Moments.morningDue(LocalTime.of(9, 0), false))
        assertTrue(Moments.morningDue(LocalTime.of(10, 0), false))
    }

    @Test
    fun recapOnlySundayEvening() {
        assertFalse(Moments.recapDue(sunday, LocalTime.of(17, 0)))
        assertTrue(Moments.recapDue(sunday, LocalTime.of(18, 0)))
        assertFalse(Moments.recapDue(sunday.minusDays(1), LocalTime.of(20, 0)))
    }

    @Test
    fun recapComparesWithLastWeekAndNamesLevelUps() {
        val history = (0..13).associate { sunday.minusDays(it.toLong()) to if (it < 7) 300.0 else 250.0 } + (sunday.minusDays(3) to 520.0)
        val last = Moments.Snapshot(10, mapOf("STR" to 8, "WIS" to 5))
        val c = Moments.recap(game(history = history, streaks = listOf(Triple("Reading", 9, "days"))), sunday, last)
        assertEquals("Your week: 2,320 XP, up 33%", c.title)
        assertEquals(
            "Up 2 levels to Level 12 · Ranger. STR reached level 9. Best day: Thursday (520 XP). Longest streak going: reading, 9 days.",
            c.text,
        )
    }

    @Test
    fun firstRecapHasNoComparison() {
        val c = Moments.recap(game(history = mapOf(sunday to 400.0)), sunday, null)
        assertEquals("Your week: 400 XP", c.title)
        assertEquals("Level 12 · Ranger. Best day: Sunday (400 XP).", c.text)
    }

    @Test
    fun recapCountsTheWeeksGoodAndBadDays() {
        val days = JSONArray(listOf("great", "good", "good", "rough", "good", "bad", "good").mapIndexed { i, g ->
            JSONObject().put("date", sunday.minusDays(6L - i).toString()).put("grade", g)
        })
        val c = Moments.recap(game(history = mapOf(sunday to 400.0)).put("days", days), sunday, null)
        assertEquals("Level 12 · Ranger. Days: 1 great, 4 good, 1 rough, 1 bad. Best day: Sunday (400 XP).", c.text)
    }

    @Test
    fun snapshotRoundTrips() {
        val s = Moments.snapshot(game())
        assertEquals(s, Moments.Snapshot.decode(s.encode()))
        assertNull(Moments.Snapshot.decode(null))
    }
}
