package com.kevinwcode.personalapi

import org.json.JSONObject
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

/**
 * Smart log reminders: what to remind about, and when. Only asks about things not logged yet, each at a time that
 * suits it (no lunch at breakfast time), and backs off when reminders are ignored. Kept apart from Android so it can
 * be unit tested; [ReminderAlarm] sets the alarms and posts the notifications.
 *
 * How it works: each frequency has a few fixed slots in the day. At each slot [decide] looks at what's still open:
 *  - a log is "due" while the time is inside its window (breakfast 08:00-10:30, lunch 12:00-14:30, dinner 18:00-21:30,
 *    water from 11:00 when behind, reading and journal from 20:00);
 *  - a meal is never asked about before its window, and after it only when it's the last thing left;
 *  - one thing to ask about: its buttons go in the notification; several: tapping opens the page to log them.
 */
object Reminders {
    enum class Frequency(val id: String, val label: String) {
        OFF("off", "Off"), LOW("low", "Low"), MEDIUM("medium", "Medium"), HIGH("high", "High");

        companion object {
            fun of(id: String?) = entries.firstOrNull { it.id == id }
        }
    }

    /** What a slot is for: a meal or water slot asks about that first; the evening slot sweeps up what's left. */
    enum class SlotKind { BREAKFAST, LUNCH, WATER, DINNER, EVENING }

    data class Slot(val time: LocalTime, val kind: SlotKind)

    /** At least 2 hours apart, with the evening ones in the 8-10 pm window when people respond most. */
    val SLOTS = mapOf(
        Frequency.OFF to emptyList(),
        Frequency.LOW to listOf(Slot(LocalTime.of(20, 0), SlotKind.EVENING)),
        Frequency.MEDIUM to listOf(
            Slot(LocalTime.of(13, 0), SlotKind.LUNCH), Slot(LocalTime.of(19, 0), SlotKind.DINNER),
            Slot(LocalTime.of(21, 15), SlotKind.EVENING),
        ),
        Frequency.HIGH to listOf(
            Slot(LocalTime.of(9, 0), SlotKind.BREAKFAST), Slot(LocalTime.of(13, 0), SlotKind.LUNCH),
            Slot(LocalTime.of(16, 0), SlotKind.WATER), Slot(LocalTime.of(19, 0), SlotKind.DINNER),
            Slot(LocalTime.of(21, 15), SlotKind.EVENING),
        ),
    )

    /** The person's choices. [chosen] is false until they've picked a frequency (first start, or once on Today). */
    data class Config(
        val frequency: Frequency = Frequency.OFF,
        val chosen: Boolean = false,
        val meals: Boolean = true,
        val water: Boolean = true,
        val mind: Boolean = true,
        val wrapUp: Boolean = false,
        /** Social media at 60/85/99% of the day's target, and no water by midday. */
        val warnings: Boolean = true,
        val quietFrom: LocalTime = LocalTime.of(22, 30),
        val quietUntil: LocalTime = LocalTime.of(7, 30),
    ) {
        fun toJson(): JSONObject = JSONObject().put("frequency", frequency.id).put("chosen", chosen).put("meals", meals)
            .put("water", water).put("mind", mind).put("wrap_up", wrapUp)
            .put("warnings", warnings).put("quiet_from", quietFrom.toString()).put("quiet_until", quietUntil.toString())

        fun encode(): String = toJson().toString()

        fun inQuiet(t: LocalTime): Boolean =
            if (quietFrom == quietUntil) false
            else if (quietFrom < quietUntil) t >= quietFrom && t < quietUntil
            else t >= quietFrom || t < quietUntil

        companion object {
            fun decode(text: String?): Config? = text?.let {
                runCatching {
                    val o = JSONObject(it)
                    Config(
                        frequency = Frequency.of(o.optString("frequency")) ?: Frequency.OFF,
                        chosen = o.optBoolean("chosen", false),
                        meals = o.optBoolean("meals", true), water = o.optBoolean("water", true),
                        mind = o.optBoolean("mind", true), wrapUp = o.optBoolean("wrap_up", false),
                        warnings = o.optBoolean("warnings", true),
                        quietFrom = LocalTime.parse(o.optString("quiet_from", "22:30")),
                        quietUntil = LocalTime.parse(o.optString("quiet_until", "07:30")),
                    )
                }.getOrNull()
            }
        }
    }

    /** Applies one change from the Settings tab, e.g. {"frequency":"low"} or {"quiet_from":"23:00"}. */
    fun apply(old: Config, change: JSONObject): Config {
        var c = old
        if (change.has("frequency")) {
            val f = Frequency.of(change.optString("frequency")) ?: throw IllegalArgumentException("Pick how often")
            c = c.copy(frequency = f, chosen = true)
        }
        if (change.has("meals")) c = c.copy(meals = change.getBoolean("meals"))
        if (change.has("water")) c = c.copy(water = change.getBoolean("water"))
        if (change.has("mind")) c = c.copy(mind = change.getBoolean("mind"))
        if (change.has("wrap_up")) c = c.copy(wrapUp = change.getBoolean("wrap_up"))
        if (change.has("warnings")) c = c.copy(warnings = change.getBoolean("warnings"))
        if (change.has("quiet_from")) c = c.copy(quietFrom = LocalTime.parse(change.getString("quiet_from")))
        if (change.has("quiet_until")) c = c.copy(quietUntil = LocalTime.parse(change.getString("quiet_until")))
        return c
    }

    /** Back-off memory: how many reminders in a row went unanswered, and when the person last used the app or a reminder. */
    data class History(
        val ignoredInARow: Int = 0,
        val lastSent: LocalDateTime? = null,
        val lastActive: LocalDateTime? = null,
    )

    /** Ignore this many in a row and only the evening slot is used (like Low). */
    const val EASE_OFF_AFTER = 3
    /** No app use or reminder tap for this long (and still ignoring): reminders pause until the app is opened. */
    val PAUSE_AFTER: Duration = Duration.ofDays(7)
    /** Used the app this recently: no reminder, the person is already here. */
    val RECENTLY_ACTIVE: Duration = Duration.ofMinutes(30)

    /** Today so far, from the phone's own data. */
    data class Today(
        val meals: Set<String>,
        val waterMl: Double,
        val waterTargetL: Double,
        val readingMin: Double,
        val journal: Double,
        /** e.g. "420 XP today · 3 quests left", or null when the game isn't worked out. */
        val wrapUp: String? = null,
        val questsLeft: Int = 0,
    )

    enum class Item(val title: String) {
        BREAKFAST("breakfast"), LUNCH("lunch"), DINNER("dinner"), WATER("water"), READING("reading"), JOURNAL("journal");

        val isMeal get() = this == BREAKFAST || this == LUNCH || this == DINNER
    }

    private val WINDOWS = mapOf(
        Item.BREAKFAST to (LocalTime.of(8, 0) to LocalTime.of(10, 30)),
        Item.LUNCH to (LocalTime.of(12, 0) to LocalTime.of(14, 30)),
        Item.DINNER to (LocalTime.of(18, 0) to LocalTime.of(21, 30)),
        Item.WATER to (LocalTime.of(11, 0) to LocalTime.MAX),
        Item.READING to (LocalTime.of(20, 0) to LocalTime.MAX),
        Item.JOURNAL to (LocalTime.of(20, 0) to LocalTime.MAX),
    )

    /** Water is "behind" when under the share of the target a steady day would have by now (07:00-22:00), less a glass. */
    fun waterBehind(t: Today, now: LocalTime): Boolean {
        if (t.waterTargetL <= 0) return false
        val share = ((now.toSecondOfDay() - 7 * 3600) / (15.0 * 3600)).coerceIn(0.0, 1.0)
        return t.waterMl < t.waterTargetL * 1000 * share - 250
    }

    /** Everything not logged yet that the person wants reminding about, in priority order. */
    fun open(t: Today, c: Config, now: LocalTime): List<Item> = buildList {
        if (c.meals) {
            if ("breakfast" !in t.meals) add(Item.BREAKFAST)
            if ("lunch" !in t.meals) add(Item.LUNCH)
            if ("dinner" !in t.meals) add(Item.DINNER)
        }
        if (c.water && waterBehind(t, now)) add(Item.WATER)
        if (c.mind) {
            if (t.readingMin <= 0) add(Item.READING)
            if (t.journal <= 0) add(Item.JOURNAL)
        }
    }

    enum class Where { DUE, PAST, AHEAD }

    fun where(item: Item, now: LocalTime): Where {
        val (from, until) = WINDOWS.getValue(item)
        return when {
            now < from -> Where.AHEAD
            now > until -> Where.PAST
            else -> Where.DUE
        }
    }

    /** One reminder. [ask] has buttons when it's set; otherwise tapping opens [page] to log the rest. */
    data class Reminder(
        val title: String,
        val text: String,
        val ask: Item?,
        /** The dashboard tab to open, and the meal to open on it ("quests:dinner"). */
        val page: String,
        val items: List<Item>,
    )

    private fun slotItem(kind: SlotKind): Item? = when (kind) {
        SlotKind.BREAKFAST -> Item.BREAKFAST
        SlotKind.LUNCH -> Item.LUNCH
        SlotKind.DINNER -> Item.DINNER
        SlotKind.WATER -> Item.WATER
        SlotKind.EVENING -> null
    }

    private fun cap(s: String) = s.replaceFirstChar { it.uppercase() }

    private fun names(items: List<Item>): String = when (items.size) {
        0 -> ""
        1 -> cap(items[0].title)
        else -> cap(items.dropLast(1).joinToString(", ") { it.title }) + " and " + items.last().title
    }

    private fun pageFor(item: Item?): String = when {
        item == null -> "quests"
        item.isMeal -> "quests:${item.title}"
        else -> "quests"
    }

    private fun single(item: Item, t: Today, lastOne: Boolean, others: List<Item>, past: Boolean): Reminder {
        val title = when {
            item.isMeal && past -> "Missed ${item.title}? Log it"
            item.isMeal && lastOne -> "Last one: how was ${item.title}?"
            item.isMeal -> "${cap(item.title)}: how was it?"
            item == Item.WATER -> "Water ${litres(t.waterMl / 1000)} / ${litres(t.waterTargetL)} L · top up?"
            item == Item.READING -> "No reading yet today"
            else -> "No journal entry yet today"
        }
        val text = when {
            others.isNotEmpty() -> "${names(others)} still open too · tap to log"
            lastOne && past -> "Last thing open today"
            lastOne -> "Everything else is done today"
            item == Item.WATER -> "+2 Stamina and +2 Focus a glass"
            else -> t.wrapUp ?: "One tap logs it · +XP"
        }
        return Reminder(title, text, item, pageFor(item), listOf(item) + others)
    }

    fun litres(l: Double): String = String.format(java.util.Locale.UK, "%.2f", l).trimEnd('0').trimEnd('.')

    /**
     * What to show at [slot] (at [now]), or null to skip it. Doesn't look at quiet hours or back-off; [shouldSend] does.
     */
    fun decide(slot: Slot, t: Today, c: Config, now: LocalTime): Reminder? {
        val open = open(t, c, now)
        val mine = slotItem(slot.kind)
        if (slot.kind != SlotKind.EVENING) {
            // A meal or water slot: ask about its own log if it's still open, mentioning meals already missed.
            if (mine != null && mine in open && where(mine, now) == Where.DUE) {
                val missed = open.filter { it.isMeal && it != mine && where(it, now) == Where.PAST }
                return single(mine, t, open.size == 1, missed, past = false)
            }
            // Its own log is done: something else that's due now, else the last thing left even if its time has passed.
            val due = open.firstOrNull { where(it, now) == Where.DUE }
            if (due != null) return single(due, t, open.size == 1, emptyList(), past = false)
            val last = open.singleOrNull()?.takeIf { where(it, now) == Where.PAST }
            return last?.let { single(it, t, true, emptyList(), past = true) }
        }
        // The evening sweep: everything that isn't ahead of its time.
        val left = open.filter { where(it, now) != Where.AHEAD }
        if (left.isEmpty()) {
            // All logged. Only the wrap-up (if on) when quests are still left.
            if (c.wrapUp && t.wrapUp != null && t.questsLeft > 0) return Reminder(t.wrapUp, "Tap to see what's left", null, "quests", emptyList())
            return null
        }
        if (left.size == 1) {
            val item = left[0]
            val r = single(item, t, lastOne = true, others = emptyList(), past = where(item, now) == Where.PAST)
            return if (c.wrapUp && t.wrapUp != null) r.copy(text = t.wrapUp) else r
        }
        // Several left: name the most likely one (dinner, if it's open) and count the rest; tapping opens the page.
        val first = left.firstOrNull { it == Item.DINNER } ?: left.first()
        val rest = left - first
        val title = "Log ${first.title} + ${rest.size} more"
        val text = if (c.wrapUp && t.wrapUp != null) t.wrapUp else "${names(rest)} still open · tap to log"
        return Reminder(title, text, null, pageFor(first), left)
    }

    /** The frequency in effect after back-off: ignored a few in a row = the evening only; ignored for a week = paused. */
    fun effective(c: Config, h: History, now: LocalDateTime): Frequency {
        if (c.frequency == Frequency.OFF) return Frequency.OFF
        if (h.ignoredInARow >= EASE_OFF_AFTER) {
            val since = h.lastActive ?: return Frequency.LOW
            if (Duration.between(since, now) >= PAUSE_AFTER) return Frequency.OFF
            return Frequency.LOW
        }
        return c.frequency
    }

    /** The slot time, moved out of quiet hours: an evening slot moves to 30 min before quiet starts; others are dropped. */
    fun adjusted(slot: Slot, c: Config): LocalTime? {
        if (!c.inQuiet(slot.time)) return slot.time
        if (slot.kind != SlotKind.EVENING) return null
        val moved = c.quietFrom.minusMinutes(30)
        return if (c.inQuiet(moved) || moved < LocalTime.of(12, 0)) null else moved
    }

    /** The next slot after [now] (today or a later day), with the time it fires. */
    fun next(c: Config, h: History, now: LocalDateTime): Pair<LocalDateTime, Slot>? {
        for (dayOffset in 0L..2L) {
            val day: LocalDate = now.toLocalDate().plusDays(dayOffset)
            // Back-off is judged from now; a pause holds until the app is opened (which reschedules).
            val f = effective(c, h, now)
            for (slot in SLOTS.getValue(f)) {
                val t = adjusted(slot, c) ?: continue
                val at = day.atTime(t)
                if (at.isAfter(now)) return at to slot
            }
        }
        return null
    }

    /** Whether to actually post at this moment: not in quiet hours, not right after the app was used or a reminder went out. */
    fun shouldSend(c: Config, h: History, now: LocalDateTime): Boolean {
        if (effective(c, h, now) == Frequency.OFF) return false
        if (c.inQuiet(now.toLocalTime())) return false
        if (h.lastActive != null && Duration.between(h.lastActive, now) < RECENTLY_ACTIVE) return false
        if (h.lastSent != null && Duration.between(h.lastSent, now) < Duration.ofMinutes(90)) return false
        return true
    }

    // ---- warnings ----

    /**
     * Warnings are alerts about the day's state rather than reminders to log: they go out as soon as a sync sees the
     * line crossed, outside quiet hours, whatever the reminder slots are, and each one at most once a day.
     *  - social media against the day's target, in stages (see [socialStage]);
     *  - no water logged by 12:00.
     */
    enum class SocialStage(val key: String) {
        /** 50%, but only before 12:00 (burning the day's allowance early). Later, 50% is normal pacing: no push. */
        HALF("social50"),
        /** The main warning: 80%, with the time left kept between 5 and 20 minutes. */
        WRAP_UP("social80"),
        /** 90% (at least 5 min after the main one): only for targets of 90 min or more, or when the 80% one wasn't sent. */
        LAST_CALL("social90"),
        /** 100%: a pause, "continue anyway?". */
        REACHED("social100"),
        /** Still going 15-20 minutes past the target: one calm check-in, then nothing more today. */
        CHECK_IN("social120"),
    }

    /** Minutes left when the main warning goes: 20% of the target, at least 5 and at most 20. */
    fun wrapUpLeft(target: Double): Double = (target * 0.2).coerceIn(5.0, 20.0)

    /** Minutes left for the 90% one: 10% of the target, but always at least 5 minutes after the main warning. */
    fun lastCallLeft(target: Double): Double = minOf(target * 0.1, wrapUpLeft(target) - 5)

    /** Minutes past the target for the one check-in: 20% of the target, at least 15 and at most 20. */
    fun checkInOver(target: Double): Double = (target * 0.2).coerceIn(15.0, 20.0)

    /** Low gets the main warning, the pause and the check-in; Medium and High get the early-half and last-call ones too. */
    fun socialStages(f: Frequency): Set<SocialStage> = when (f) {
        Frequency.OFF -> emptySet()
        Frequency.LOW -> setOf(SocialStage.WRAP_UP, SocialStage.REACHED, SocialStage.CHECK_IN)
        else -> SocialStage.entries.toSet()
    }

    /** The furthest stage reached now (null for none). [sent] decides the 90% one. */
    fun socialStage(minutes: Double, target: Double, now: LocalTime, sent: Set<String>): SocialStage? {
        if (target <= 0) return null
        val left = target - minutes
        return when {
            minutes - target >= checkInOver(target) -> SocialStage.CHECK_IN
            minutes >= target -> SocialStage.REACHED
            left <= lastCallLeft(target) && (target >= 90 || SocialStage.WRAP_UP.key !in sent) -> SocialStage.LAST_CALL
            left <= wrapUpLeft(target) -> SocialStage.WRAP_UP
            minutes >= target / 2 && now < LocalTime.NOON -> SocialStage.HALF
            else -> null
        }
    }

    /** The title the person is working towards in a stat group: the next one, or the top one once all are earned. */
    data class Goal(val title: String, val levelsLeft: Int, val ability: String) {
        val line get() = if (levelsLeft <= 0) "keep $title" else "$levelsLeft $ability level${if (levelsLeft == 1) "" else "s"} to $title"
    }

    /** From the game's "groups" (GET /game-b): the next title in group [key] ("per", "con", "wis"...). */
    fun goal(game: JSONObject?, key: String): Goal? {
        val groups = game?.optJSONArray("groups") ?: return null
        for (i in 0 until groups.length()) {
            val g = groups.getJSONObject(i)
            if (g.optString("key") != key) continue
            val level = g.optInt("level", 0)
            val perks = g.optJSONArray("perks") ?: return null
            val list = (0 until perks.length()).map { perks.getJSONObject(it) }
            val next = list.firstOrNull { !it.optBoolean("earned") }
            return if (next != null) Goal(next.getString("title"), next.getInt("unlock_level") - level, g.optString("ability"))
            else list.lastOrNull()?.let { Goal(it.getString("title"), 0, g.optString("ability")) }
        }
        return null
    }

    /** [pause] = the 100% one, with "I'm done for today" and "Continue anyway" buttons. */
    data class Warning(val key: String, val title: String, val text: String, val ask: Item?, val page: String, val pause: Boolean = false)

    /**
     * Which warnings to send now, given what was already sent today ([sent] holds keys like "social60", "water").
     * When social media jumps past two stages between syncs, only the furthest is sent (the earlier ones count as sent),
     * so the person never gets a stack of them at once, and nothing ever comes after the check-in.
     */
    fun warnings(
        c: Config, h: History, now: LocalDateTime, socialMin: Double, socialTarget: Double, waterMl: Double,
        sent: Set<String>, focusGoal: Goal?, vitalityGoal: Goal?,
    ): Pair<List<Warning>, Set<String>> {
        val f = effective(c, h, now)
        if (!c.warnings || f == Frequency.OFF || c.inQuiet(now.toLocalTime())) return emptyList<Warning>() to sent
        val out = mutableListOf<Warning>()
        val done = sent.toMutableSet()
        val stage = socialStage(socialMin, socialTarget, now.toLocalTime(), sent)
        if (stage != null && stage.key !in sent) {
            SocialStage.entries.filter { it.ordinal <= stage.ordinal }.forEach { done += it.key }
            if (stage in socialStages(f)) {
                val left = kotlin.math.ceil(socialTarget - socialMin).toInt().coerceAtLeast(1)
                val goal = focusGoal?.line
                fun with(text: String) = if (goal != null) "$text · $goal" else text
                out += when (stage) {
                    SocialStage.HALF -> Warning(stage.key, "Half your social time used already", with("$left min left for today"), null, "testb")
                    SocialStage.WRAP_UP -> Warning(stage.key, "$left min of social media left", with("Time to wrap up"), null, "testb")
                    SocialStage.LAST_CALL -> Warning(stage.key, "$left min of social left · last call", with("A good place to stop"), null, "testb")
                    SocialStage.REACHED -> Warning(stage.key, "Social budget reached: ${socialTarget.toInt()} min",
                        "Take a breath. Continue anyway?", null, "testb", pause = true)
                    SocialStage.CHECK_IN -> Warning(stage.key, "Still scrolling? That's okay",
                        "Stopping now still counts. Tomorrow starts fresh", null, "testb")
                }
            }
        }
        if (c.water && "water" !in sent && waterMl <= 0 && now.toLocalTime() >= LocalTime.of(12, 0)) {
            done += "water"
            val text = vitalityGoal?.let { "+2 Stamina a glass · ${it.line}" } ?: "+2 Stamina and +2 Focus a glass"
            out += Warning("water", "No water yet today", text, Item.WATER, "quests")
        }
        return out to done
    }
}
