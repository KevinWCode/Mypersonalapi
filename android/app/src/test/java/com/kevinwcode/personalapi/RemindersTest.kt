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

    @Test
    fun socialWarningsAtEachLineOnHigh() {
        assertTrue(warn(high, 17.0).first.isEmpty())
        val (w60, s60) = warn(high, 18.0)
        assertEquals("60% of social media: 18 / 30 min", w60.single().title)
        assertEquals("Ease off · 4 PER levels to Keeper of the Mind", w60.single().text)
        assertTrue(warn(high, 20.0, sent = s60).first.isEmpty())
        val (w85, s85) = warn(high, 26.0, sent = s60)
        assertEquals("85% of social media: 26 / 30 min", w85.single().title)
        val w99 = warn(high, 30.0, sent = s85).first.single()
        assertEquals("Social media limit: 30 / 30 min", w99.title)
        assertTrue(w99.text.startsWith("Stop here"))
    }

    @Test
    fun aJumpSendsOnlyTheHighestAndLowSendsOnly99() {
        val (w, done) = warn(high, 27.0)
        assertEquals("social85", w.single().key)
        assertTrue("social60" in done)
        assertTrue(warn(low, 27.0).first.isEmpty())
        assertEquals("social99", warn(low, 29.8).first.single().key)
        val med = Reminders.Config(Reminders.Frequency.MEDIUM, chosen = true)
        assertTrue(warn(med, 19.0).first.isEmpty())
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
