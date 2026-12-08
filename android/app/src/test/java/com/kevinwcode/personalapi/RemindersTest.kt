package com.kevinwcode.personalapi

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.LocalTime

class RemindersTest {
    private fun t(h: Int, m: Int = 0) = LocalTime.of(h, m)
    private val nothing = Reminders.Today(emptySet(), 0.0, 3.0, 0.0, 0.0)
    private val high = Reminders.Config(Reminders.Frequency.HIGH, chosen = true)
    private val low = Reminders.Config(Reminders.Frequency.LOW, chosen = true)
    private fun slot(kind: Reminders.SlotKind, at: LocalTime) = Reminders.Slot(at, kind)

    @Test
    fun breakfastSlotAsksAboutBreakfastWithButtons() {
        val r = Reminders.decide(slot(Reminders.SlotKind.BREAKFAST, t(9)), nothing, high, t(9))!!
        assertEquals(Reminders.Item.BREAKFAST, r.ask)
        assertEquals("Breakfast: how was it?", r.title)
        assertEquals("quests:breakfast", r.page)
    }

    @Test
    fun lunchSlotMentionsMissedBreakfastButAsksLunch() {
        val r = Reminders.decide(slot(Reminders.SlotKind.LUNCH, t(13)), nothing, high, t(13))!!
        assertEquals(Reminders.Item.LUNCH, r.ask)
        assertEquals("Breakfast still open too · tap to log", r.text)
    }

    @Test
    fun neverAsksForLunchAtBreakfastTime() {
        val ate = nothing.copy(meals = setOf("breakfast"))
        // Breakfast done at 09:00: lunch and dinner are ahead, reading/journal ahead; water isn't behind yet.
        assertNull(Reminders.decide(slot(Reminders.SlotKind.BREAKFAST, t(9)), ate, high, t(9)))
    }

    @Test
    fun missedBreakfastOnlyWhenItIsTheLastThingLeft() {
        val allButBreakfast = Reminders.Today(setOf("lunch", "dinner"), 3000.0, 3.0, 60.0, 1.0)
        val r = Reminders.decide(slot(Reminders.SlotKind.EVENING, t(20)), allButBreakfast, low, t(20))!!
        assertEquals("Missed breakfast? Log it", r.title)
        assertEquals(Reminders.Item.BREAKFAST, r.ask)
        // With something else open too, the lunch slot doesn't bring breakfast up on its own.
        val twoOpen = nothing.copy(meals = setOf("lunch"), waterMl = 2000.0)
        val mid = Reminders.decide(slot(Reminders.SlotKind.WATER, t(16)), twoOpen, high, t(16))
        assertNull(mid)
    }

    @Test
    fun lowWithBreakfastAndLunchLoggedBundlesDinnerAndOthers() {
        val today = Reminders.Today(setOf("breakfast", "lunch"), 2500.0, 3.0, 0.0, 0.0)
        val r = Reminders.decide(slot(Reminders.SlotKind.EVENING, t(20)), today, low, t(20))!!
        assertNull(r.ask)
        assertEquals("Log dinner + 2 more", r.title)
        assertEquals("Reading and journal still open · tap to log", r.text)
        assertEquals("quests:dinner", r.page)
    }

    @Test
    fun lowLateWithOnlyDinnerLeftOffersTheFourChoices() {
        val today = Reminders.Today(setOf("breakfast", "lunch"), 3000.0, 3.0, 30.0, 1.0)
        val r = Reminders.decide(slot(Reminders.SlotKind.EVENING, t(20)), today, low, t(20))!!
        assertEquals(Reminders.Item.DINNER, r.ask)
        assertEquals("Last one: how was dinner?", r.title)
    }

    @Test
    fun onlyTheBookMissing() {
        val today = Reminders.Today(setOf("breakfast", "lunch", "dinner"), 3000.0, 3.0, 0.0, 1.0)
        val r = Reminders.decide(slot(Reminders.SlotKind.EVENING, t(20)), today, low, t(20))!!
        assertEquals(Reminders.Item.READING, r.ask)
        assertEquals("No reading yet today", r.title)
    }

    @Test
    fun waterOnlyWhenBehind() {
        val ok = nothing.copy(meals = setOf("breakfast", "lunch"), waterMl = 1800.0)
        assertNull(Reminders.decide(slot(Reminders.SlotKind.WATER, t(16)), ok, high, t(16)))
        val behind = ok.copy(waterMl = 750.0)
        val r = Reminders.decide(slot(Reminders.SlotKind.WATER, t(16)), behind, high, t(16))!!
        assertEquals("Water 0.75 / 3 L · top up?", r.title)
    }

    @Test
    fun allLoggedSendsNothingUnlessWrapUpAndQuestsLeft() {
        val done = Reminders.Today(setOf("breakfast", "lunch", "dinner"), 3000.0, 3.0, 60.0, 1.0, "420 XP today · 3 quests left", 3)
        assertNull(Reminders.decide(slot(Reminders.SlotKind.EVENING, t(21, 15)), done, high, t(21, 15)))
        val r = Reminders.decide(slot(Reminders.SlotKind.EVENING, t(21, 15)), done, high.copy(wrapUp = true), t(21, 15))!!
        assertEquals("420 XP today · 3 quests left", r.title)
    }

    @Test
    fun switchedOffCategoriesAreLeftOut() {
        val noMeals = high.copy(meals = false)
        assertNull(Reminders.decide(slot(Reminders.SlotKind.BREAKFAST, t(9)), nothing, noMeals, t(9)))
    }

    @Test
    fun titlesStayShort() {
        val cases = listOf(
            Reminders.decide(slot(Reminders.SlotKind.BREAKFAST, t(9)), nothing, high, t(9)),
            Reminders.decide(slot(Reminders.SlotKind.EVENING, t(20)), nothing, low, t(20)),
            Reminders.decide(slot(Reminders.SlotKind.WATER, t(16)), nothing.copy(meals = setOf("lunch", "breakfast"), waterMl = 2250.0, waterTargetL = 4.25), high, t(16)),
        )
        cases.forEach { assertTrue(it!!.title, it.title.length <= 40) }
    }

    @Test
    fun nextSlotSkipsQuietHoursAndMovesTheEveningOne() {
        val c = low.copy(quietFrom = t(19, 30), quietUntil = t(7))
        val (at, slot) = Reminders.next(c, Reminders.History(), LocalDateTime.of(2026, 12, 8, 10, 0))!!
        assertEquals(Reminders.SlotKind.EVENING, slot.kind)
        assertEquals(LocalDateTime.of(2026, 12, 8, 19, 0), at)
        // A morning slot inside quiet hours is dropped.
        val late = high.copy(quietFrom = t(23), quietUntil = t(9, 30))
        val first = Reminders.next(late, Reminders.History(), LocalDateTime.of(2026, 12, 8, 6, 0))!!
        assertEquals(Reminders.SlotKind.LUNCH, first.second.kind)
    }

    @Test
    fun nextRollsToTomorrow() {
        val (at, slot) = Reminders.next(high, Reminders.History(), LocalDateTime.of(2026, 12, 8, 22, 0))!!
        assertEquals(LocalDateTime.of(2026, 12, 9, 9, 0), at)
        assertEquals(Reminders.SlotKind.BREAKFAST, slot.kind)
    }

    @Test
    fun backOff() {
        val now = LocalDateTime.of(2026, 12, 8, 12, 0)
        assertEquals(Reminders.Frequency.HIGH, Reminders.effective(high, Reminders.History(2, null, now.minusDays(1)), now))
        assertEquals(Reminders.Frequency.LOW, Reminders.effective(high, Reminders.History(3, null, now.minusDays(1)), now))
        assertEquals(Reminders.Frequency.OFF, Reminders.effective(high, Reminders.History(5, null, now.minusDays(8)), now))
        assertNull(Reminders.next(high, Reminders.History(5, null, now.minusDays(8)), now))
    }

    @Test
    fun shouldSendRespectsQuietRecentUseAndGap() {
        val now = LocalDateTime.of(2026, 12, 8, 13, 0)
        assertTrue(Reminders.shouldSend(high, Reminders.History(), now))
        assertFalse(Reminders.shouldSend(high, Reminders.History(lastActive = now.minusMinutes(10)), now))
        assertFalse(Reminders.shouldSend(high, Reminders.History(lastSent = now.minusMinutes(60)), now))
        assertFalse(Reminders.shouldSend(high, Reminders.History(), LocalDateTime.of(2026, 12, 8, 23, 0)))
        assertFalse(Reminders.shouldSend(Reminders.Config(), Reminders.History(), now))
    }

    @Test
    fun configRoundTripAndChanges() {
        val c = Reminders.apply(Reminders.Config(), JSONObject("""{"frequency":"medium"}"""))
        assertEquals(Reminders.Frequency.MEDIUM, c.frequency)
        assertTrue(c.chosen)
        val d = Reminders.apply(c, JSONObject("""{"water":false,"quiet_from":"23:00"}"""))
        val back = Reminders.Config.decode(d.encode())
        assertNotNull(back)
        assertEquals(d, back)
        assertFalse(Reminders.Config().chosen)
    }

    // ---- warnings ----

    private val noon = LocalDateTime.of(2026, 12, 8, 14, 0)
    private val focus = Reminders.Goal("Keeper of the Mind", 4, "PER")

    private fun warn(c: Reminders.Config, social: Double, water: Double = 500.0, sent: Set<String> = emptySet(), at: LocalDateTime = noon) =
        Reminders.warnings(c, Reminders.History(), at, social, 30.0, water, sent, focus, null)

    private fun warnT(c: Reminders.Config, social: Double, target: Double, sent: Set<String> = emptySet(), at: LocalDateTime = noon) =
        Reminders.warnings(c, Reminders.History(), at, social, target, 500.0, sent, focus, null)

    @Test
    fun fiftyPercentOnlyBeforeNoon() {
        assertTrue(warn(high, 16.0).first.isEmpty())
        val morning = warn(high, 16.0, at = LocalDateTime.of(2026, 12, 8, 10, 30)).first.single()
        assertEquals("Half your social time used already", morning.title)
        assertEquals("14 min left for today · 4 PER levels to Keeper of the Mind", morning.text)
    }

    @Test
    fun mainWarningIsClampedBetween5And20MinutesLeft() {
        // 30 min target: 20% = 6 min left.
        assertTrue(warn(high, 23.0).first.isEmpty())
        assertEquals("6 min of social media left", warn(high, 24.0).first.single().title)
        // 15 min target: floor of 5 min left. 4 h target: ceiling of 20 min left.
        assertEquals("5 min of social media left", warnT(high, 10.0, 15.0).first.single().title)
        assertTrue(warnT(high, 219.0, 240.0).first.isEmpty())
        assertEquals("20 min of social media left", warnT(high, 220.0, 240.0).first.single().title)
    }

    @Test
    fun ninetyOnlyForLongTargetsOrAMissedEighty() {
        val (_, s80) = warn(high, 24.0)
        // 30 min target, 80% already sent: no 90% one.
        assertTrue(warn(high, 27.5, sent = s80).first.isEmpty())
        // Jumped past 90% between syncs (80% never sent): the main warning still goes, with the real minutes left.
        assertEquals("3 min of social media left", warn(high, 27.5).first.single().title)
        // ...and right at the end, the last call stands in for it.
        assertEquals("social90", warn(high, 29.2).first.single().key)
        // 4 h target: main warning at 20 min left, last call at 15 min left (not before the main one).
        assertEquals("social80", warnT(high, 220.0, 240.0).first.single().key)
        assertEquals("social90", warnT(high, 225.0, 240.0, sent = setOf("social50", "social80")).first.single().key)
        // 2 h target: 80% at 96 min, then 90% at 108 min.
        val (w80, s) = warnT(high, 100.0, 120.0)
        assertEquals("20 min of social media left", w80.single().title)
        assertEquals("12 min of social left · last call", warnT(high, 108.0, 120.0, sent = s).first.single().title)
    }

    @Test
    fun reachedIsAPauseThenOneCheckInThenSilence() {
        val (_, s80) = warn(high, 24.0)
        val (w100, s100) = warn(high, 30.0, sent = s80)
        assertTrue(w100.single().pause)
        assertEquals("Social budget reached: 30 min", w100.single().title)
        assertTrue(warn(high, 40.0, sent = s100).first.isEmpty())
        val (w120, s120) = warn(high, 45.0, sent = s100)
        assertEquals("social120", w120.single().key)
        assertTrue(warn(high, 90.0, sent = s120).first.isEmpty())
    }

    @Test
    fun aJumpSendsOnlyTheFurthestAndLowSkipsTheExtras() {
        val (w, done) = warn(high, 31.0)
        assertEquals("social100", w.single().key)
        assertTrue(done.containsAll(listOf("social50", "social80", "social90")))
        assertTrue(warn(low, 16.0, at = LocalDateTime.of(2026, 12, 8, 10, 0)).first.isEmpty())
        assertEquals("social80", warn(low, 24.0).first.single().key)
        val (_, low80) = warn(low, 24.0)
        assertTrue(warn(low, 27.5, sent = low80).first.isEmpty())
    }

    @Test
    fun warningTitlesStayShort() {
        listOf(warn(high, 16.0, at = LocalDateTime.of(2026, 12, 8, 9, 0)), warnT(high, 220.0, 240.0), warnT(high, 108.0, 120.0, sent = setOf("social80")),
            warnT(high, 200.0, 180.0), warnT(high, 230.0, 180.0)).forEach { r ->
            r.first.forEach { assertTrue(it.title, it.title.length <= 40) }
        }
    }

    @Test
    fun noWaterByMidday() {
        assertTrue(warn(high, 0.0, water = 0.0, at = LocalDateTime.of(2026, 12, 8, 11, 0)).first.isEmpty())
        val w = warn(high, 0.0, water = 0.0).first.single()
        assertEquals("No water yet today", w.title)
        assertEquals(Reminders.Item.WATER, w.ask)
        assertTrue(warn(high, 0.0, water = 0.0, sent = setOf("water")).first.isEmpty())
    }

    @Test
    fun warningsRespectOffQuietAndToggle() {
        assertTrue(warn(Reminders.Config(), 30.0).first.isEmpty())
        assertTrue(warn(high.copy(warnings = false), 30.0).first.isEmpty())
        assertTrue(warn(high, 30.0, at = LocalDateTime.of(2026, 12, 8, 23, 0)).first.isEmpty())
    }

    @Test
    fun goalFromGameGroups() {
        val game = JSONObject("""{"groups":[{"key":"per","ability":"PER","level":24,"perks":[
            {"title":"Keeper of the Mind","unlock_level":10,"earned":true},
            {"title":"High Archon of Focus","unlock_level":28,"earned":false}]}]}""")
        val g = Reminders.goal(game, "per")!!
        assertEquals("4 PER levels to High Archon of Focus", g.line)
        assertNull(Reminders.goal(game, "con"))
    }
}
