package com.kevinwcode.personalapi

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime

/** The 1.0 rules from the Dec 28 playtest. They apply from [Rules.SINCE]; earlier days keep the old rules. */
class PlaytestRulesTest {
    private val day = Rules.SINCE.plusDays(10)
    private val old = Rules.SINCE.minusDays(10)
    private val rested = mapOf("sleep.total_minutes" to 480.0, "sleep.deep_minutes" to 100.0, "sleep.rem_minutes" to 80.0)

    private fun built(days: Map<LocalDate, Map<String, Double>>, d: LocalDate = day, hour: Int = 23) =
        TestB.buildDay(days, d, gameStart = days.keys.min(), now = LocalDateTime.of(d.year, d.month, d.dayOfMonth, hour, 59))

    private fun week(last: Map<String, Double>, before: Map<String, Double> = rested, d: LocalDate = day) =
        (6 downTo 1).associate { d.minusDays(it.toLong()) to before } + (d to last)

    @Test
    fun handAddedMinutesAreCappedButTimedOnesCountInFull() {
        assertEquals(30.0, Rules.studyMinutes(mapOf("study.minutes" to 120.0)), 0.0)
        assertEquals(120.0, Rules.studyMinutes(mapOf("study.minutes" to 120.0, "study.timed_minutes" to 120.0)), 0.0)
        // 60 timed + 40 by hand: the hand part counts up to 30.
        assertEquals(90.0, Rules.studyMinutes(mapOf("study.minutes" to 100.0, "study.timed_minutes" to 60.0)), 0.0)
        assertEquals(15.0, Rules.readingMinutes(mapOf("reading.minutes" to 60.0)), 0.0)
    }

    @Test
    fun journalNeedsWords() {
        assertEquals(0, Rules.journalEntries(mapOf("journal.entries" to 1.0)))
        assertEquals(1, Rules.journalEntries(mapOf("journal.entries" to 1.0, "journal.words" to 12.0)))
        assertEquals(1, Rules.journalEntries(mapOf("journal.entries" to 2.0, "journal.words" to 20.0)))
        assertEquals(2, Rules.journalEntries(mapOf("journal.entries" to 2.0, "journal.words" to 40.0)))
    }

    @Test
    fun manualQuestsPayOnlyWhenVerifiedAfterTheCutover() {
        val tapped = rested + mapOf("journal.entries" to 1.0, "study.minutes" to 120.0)
        fun xp(d: LocalDate, key: String) = Game.build(week(tapped, d = d), d, gameStart = d.minusDays(6),
            now = LocalDateTime.of(d.year, d.month, d.dayOfMonth, 23, 59)).lines.first { it.key == key }.xp
        assertEquals(0, xp(day, "journal"))
        assertTrue(xp(old, "journal") > 0)
    }

    @Test
    fun youtubePaysFullOnlyUnderTwentyMinutes() {
        fun yt(min: Double) = Game.build(week(rested + mapOf("screen.total_minutes" to 200.0, "screen.youtube_minutes" to min)), day, gameStart = day.minusDays(6),
            now = LocalDateTime.of(day.year, day.month, day.dayOfMonth, 23, 59)).lines.first { it.key == "youtube" }.xp
        assertEquals(50, yt(15.0))
        assertEquals(25, yt(45.0))
        assertEquals(0, yt(90.0))
    }

    @Test
    fun sleepDebtCountsTheFourNightsBeforeLastNight() {
        // Two 6 h nights against a 7.5 h full night: 3 h short. Missing nights are skipped, not counted as zero.
        assertEquals(3.0, VitalsB.sleepDebt(listOf(360.0, null, 360.0, 450.0, 300.0)), 1e-9)
        // Long nights pay it back, but never below zero.
        assertEquals(0.0, VitalsB.sleepDebt(listOf(540.0, 540.0, 450.0, 450.0)), 1e-9)
    }

    @Test
    fun sleepDebtShowsOnTheBarsAndHoldsPrimeBack() {
        val short = mapOf("sleep.total_minutes" to 330.0)
        val b = built(week(rested, before = short))
        assertEquals("steady", b.condition.state)
        assertTrue(b.condition.detail.contains("Sleep debt"))
        val focus = b.state.vitals.first { it.key == "focus" }
        assertTrue(focus.today.any { it.label.startsWith("Sleep debt") && it.points < 0 })
        // The same night after a rested week is Prime.
        assertEquals("prime", built(week(rested)).condition.state)
    }

    @Test
    fun primeNeedsSevenHoursFromTheCutoverButNotBefore() {
        // 6.6 h with plenty of deep + REM: bars wake 70+, which used to be enough.
        val m = mapOf("sleep.total_minutes" to 400.0, "sleep.deep_minutes" to 110.0, "sleep.rem_minutes" to 90.0)
        val before = built(week(m, d = old), d = old).condition.state
        val after = built(week(m)).condition.state
        if (before == "prime") assertEquals("steady", after)
        assertNotEquals("prime", after)
    }

    @Test
    fun waterCountsUpToHalfTheTarget() {
        val lots = built(mapOf(day to rested + ("water.ml" to 4000.0)), hour = 12).state.vitals.first { it.key == "stamina" }
        val water = lots.today.first { it.label.startsWith("Water") }
        // Kevin's 3 L target: the first 1.5 L counts, +2 per 250 ml = +12.
        assertEquals(12.0, water.points, 0.0)
        assertTrue(water.label.contains("first"))
    }

    @Test
    fun tagsExplainALowDayAndAnIllDayIsNeverBad() {
        val drinks = built(mapOf(day to rested + ("tag.drinks" to 1.0)), hour = 12)
        assertNotEquals("prime", drinks.condition.state)
        assertTrue(drinks.state.vitals.first { it.key == "focus" }.today.any { it.label.startsWith("Drinks") })
        val ill = built(mapOf(day to mapOf("sleep.total_minutes" to 300.0, "tag.ill" to 1.0)))
        assertEquals("sick", ill.condition.state)
        assertEquals("rough", ill.grades.getValue(day).grade)
    }

    @Test
    fun goodAndBadDaysLookCompletelyDifferent() {
        val good = built(week(rested + mapOf("water.ml" to 1500.0, "reading.minutes" to 30.0, "reading.timed_minutes" to 30.0)))
            .grades.getValue(day)
        val bad = built(week(mapOf("sleep.total_minutes" to 300.0, "screen.social_media_minutes" to 200.0,
            "food.sugar_g" to 90.0), before = mapOf("sleep.total_minutes" to 330.0))).grades.getValue(day)
        assertTrue(good.grade == "great" || good.grade == "good")
        assertEquals("bad", bad.grade)
        assertTrue(good.score - bad.score >= 25)
        // A bad day says why, starting with the short night.
        assertEquals("Short night", bad.why.first())
        assertTrue(good.why.isNotEmpty())
    }

    @Test
    fun aGreatDayEarnsTheGreatDayBuffOnlyFromTheCutover() {
        val m = rested + mapOf("water.ml" to 1500.0, "reading.minutes" to 60.0, "reading.timed_minutes" to 60.0,
            "kb.swing.sets" to 3.0)
        val now = built(week(m))
        assertEquals("great", now.grades.getValue(day).grade)
        assertTrue(now.state.buffs.any { it.name == "Great Day" })
        val then = built(week(m, d = old), d = old)
        assertFalse(then.state.buffs.any { it.name == "Great Day" })
    }

    @Test
    fun jsonCarriesTodaysGradeAndTheWeek() {
        val b = built(week(rested))
        val json = TestB.toJson(b.state, b.condition, b.grades)
        val dayJson = json.getJSONObject("day")
        assertTrue(dayJson.getString("grade") in setOf("great", "good", "rough", "bad"))
        assertTrue(dayJson.has("why"))
        assertEquals(7, json.getJSONArray("days").length())
    }

    @Test
    fun improvingPaysOnlyOnANewBest() {
        val goal = Profile.Goal("Push-ups", "reps", null)
        val p = Profile.NEW_TESTER.copy(goal = goal)
        fun xp(today: Double) = Game.build(
            mapOf(day.minusDays(1) to mapOf(goal.metric to 20.0), day to mapOf(goal.metric to today)), day,
            gameStart = day.minusDays(1), now = LocalDateTime.of(day.year, day.month, day.dayOfMonth, 23, 59), profile = p,
        ).lines.first { it.key == "catch" }.xp
        assertEquals(0, xp(18.0))
        assertEquals(50, xp(21.0))
    }

    @Test
    fun classNeedsAFewDaysOfEffort() {
        val g = Game.build(mapOf(day to rested), day, gameStart = day, now = LocalDateTime.of(day.year, day.month, day.dayOfMonth, 23, 59))
        assertEquals("Adventurer", g.characterClass.name)
    }
}
