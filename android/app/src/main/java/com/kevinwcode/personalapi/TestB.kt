package com.kevinwcode.personalapi

import org.json.JSONObject
import java.time.LocalDate
import java.time.LocalDateTime

/**
 * "Test B": a second set of vitals rules (from Kevin's "G feed back" notes, 2026-11-22) worked out side by side with
 * the live ones, so the two can be compared on the same logged data. Nothing here changes the live game: XP, stats,
 * perks and classes come from [Game] unchanged, and only two things differ:
 *
 *  - the vitals ([VitalsB]): a 7.5 h sleep target with an 8 h overcharge to 110, a Mana morning reset, gentler
 *    waking drains, a 30 g sugar buffer, food, workout and study as spend-and-reward, and named debuffs;
 *  - "Prime Condition": on a day all four bars wake up at 70+ (and HP, Stamina and Focus at 80+, so 6 h of sleep or
 *    more), training, commits and journal XP get +10%. The other end of the scale is a "Rest Day": HP, Stamina or Focus
 *    woke under 80 (under 6 h of sleep). It costs no XP. The drain is the same every day, so a low start runs out sooner.
 */
object TestB {
    const val PRIME_MIN = 70.0
    const val PRIME_BONUS = 0.10
    /** Stats that come from something done by hand. Study has no XP line yet, so it isn't in here. */
    val MANUAL_STATS = setOf("kettlebell", "github", "journal")

    /** The day's character with the Test B vitals and Prime Condition. Same arguments as [Game.build]. */
    fun build(
        days: Map<LocalDate, Map<String, Double>>, day: LocalDate, gameStart: LocalDate = Game.DEFAULT_GAME_START,
        now: LocalDateTime = LocalDateTime.now(), profile: Profile = Profile.KEVIN,
    ): Game.State = buildWithCondition(days, day, gameStart, now, profile).first

    /** [build], plus the day's condition (Prime Condition, Steady or Rest Day) for the badge. */
    fun buildWithCondition(
        allDays: Map<LocalDate, Map<String, Double>>, day: LocalDate, gameStart: LocalDate = Game.DEFAULT_GAME_START,
        now: LocalDateTime = LocalDateTime.now(), profile: Profile = Profile.KEVIN,
    ): Pair<Game.State, VitalsB.Condition> = buildDay(allDays, day, gameStart, now, profile).let { it.state to it.condition }

    /** Everything the Character page needs: the character, today's condition, and each day's grade. */
    class Built(val state: Game.State, val condition: VitalsB.Condition, val grades: Map<LocalDate, VitalsB.DayGrade>)

    fun buildDay(
        allDays: Map<LocalDate, Map<String, Double>>, day: LocalDate, gameStart: LocalDate = Game.DEFAULT_GAME_START,
        now: LocalDateTime = LocalDateTime.now(), profile: Profile = Profile.KEVIN,
    ): Built {
        val days = profile.stripDays(allDays)
        val inputs = mutableListOf<Vitals.DayInput>()
        var d = gameStart
        while (d <= day) {
            val m = days[d] ?: emptyMap()
            inputs += Vitals.DayInput(d, m, m["screen.youtube_minutes"] ?: 0.0)
            d = d.plusDays(1)
        }
        val result = VitalsB.run(inputs, Game.todayElapsed(day, now), profile.kcalTarget + VitalsB.KCAL_MARGIN,
            profile.proteinTarget * VitalsB.PROTEIN_SHARE, { profile.socialTarget(days, it) },
            waterCapMl = profile.waterTarget * 1000 * VitalsB.WATER_CAP_SHARE)
        val g = Game.build(
            days, day, gameStart, now, profile,
            extraBuff = { date, lines ->
                listOfNotNull(
                    if (result.prime[date] == true) primeBuff(lines) else null,
                    if (Rules.on(date) && result.grade[date]?.grade == "great") greatDayBuff(lines) else null,
                )
            },
            vitalsRun = { _, _ -> result.bars },
        )
        return Built(g, result.condition[day] ?: VitalsB.Condition.NO_SLEEP, result.grade)
    }

    /** A great day (Stamina, Focus and Mana ending the day high) earns +5% of the day's XP, from the 1.0 rules. */
    const val GREAT_DAY_BONUS = 0.05

    fun greatDayBuff(lines: List<Game.Line>): Game.Buff =
        Game.Buff("Great Day", "Ended the day with your bars high: +5% XP",
            Game.pyRound(maxOf(0, lines.sumOf { it.xp }) * GREAT_DAY_BONUS))

    fun primeBuff(lines: List<Game.Line>): Game.Buff {
        val manual = lines.filter { it.key in MANUAL_STATS }.sumOf { maxOf(0, it.xp) }
        return Game.Buff("Prime Condition", "Woke up rested and strong: +10% XP on training, commits and journal",
            Game.pyRound(manual * PRIME_BONUS))
    }

    /** The same JSON as GET /game, plus what the Test B page needs: the rule set, debuff names, and the Prime line. */
    fun toJson(g: Game.State, condition: VitalsB.Condition? = null, grades: Map<LocalDate, VitalsB.DayGrade> = emptyMap()): JSONObject {
        val out = GameJson.toJson(g, VitalsB.BARS).put("rules", "test_b").put("prime_min", PRIME_MIN)
            .put("pace", JSONObject().put("end_level", VitalsB.END_LEVEL).put("prime", VitalsB.PRIME_PACE).put("low", VitalsB.LOW_PACE)
                .put("prime_wake", VitalsB.PRIME_WAKE).put("prime_floor", VitalsB.PRIME_FLOOR))
        if (condition != null) {
            out.put("condition", JSONObject().put("state", condition.state).put("name", condition.title).put("detail", condition.detail))
        }
        // How the day is going (great, good, rough or bad) and the last 7 days', for the day's look and a weekly recap.
        fun gradeJson(dg: VitalsB.DayGrade) = JSONObject().put("grade", dg.grade).put("title", dg.title).put("score", dg.score)
            .put("why", org.json.JSONArray(dg.why)).put("best", dg.best ?: JSONObject.NULL)
        grades[g.date]?.let { out.put("day", gradeJson(it)) }
        out.put("days", org.json.JSONArray((6 downTo 0).mapNotNull { k ->
            val date = g.date.minusDays(k.toLong())
            grades[date]?.let { gradeJson(it).put("date", date.toString()) }
        }))
        val vitals = out.getJSONArray("vitals")
        for (i in 0 until vitals.length()) {
            val v = vitals.getJSONObject(i)
            val debuff = VitalsB.DEBUFFS.getValue(v.getString("key"))
            v.put("debuff", JSONObject().put("name", debuff.name).put("why", debuff.why).put("fix", debuff.fix))
        }
        return out
    }
}

/**
 * The Test B vital bars. Same shapes as [Vitals] (bars, effects, start, end), different numbers. Rules, in order:
 *
 *  - Sleep sets HP, Stamina and Focus to 100 x minutes / 450 up to 7.5 h, then on up to 110 at 8 h ("Overcharge").
 *  - Sleep sets Mana to 52, +20 for 7.5 h or more, +25 when deep + REM is 35% or more of the night.
 *  - No sleep logged: HP, Stamina and Focus start the day at 70 and Mana at 52 (missing data is not a bad night).
 *  - Sleep debt (from Dec 29): hours short of 7.5 h over the 4 nights before last night (long nights pay it back)
 *    cost Stamina and Focus 3 an hour, up to 15, so one good night after a bad week doesn't read as fully rested.
 *  - Over the 16 waking hours from the time the watch says you woke up (07:00 when it doesn't say), Stamina and
 *    Focus drain [DRAIN] and Mana [MANA_DRAIN]: the same every day, so a full night's start (100, Mana 72) ends at
 *    [END_LEVEL] before the day's gains and costs. A good day ends clearly high and a bad one clearly empty.
 *    HP regenerates 12 a day up to 100.
 *  - Context tags for the day: drinks last night (-10 Focus, -5 HP), ill (-15 Stamina and Focus, a Sick Day),
 *    a broken night (-8 Focus; also when the watch logs 45+ min awake), night shift (no Rest Day, the drain follows
 *    your own waking day).
 *  - Sugar: -1 HP per 2 g above a 30 g buffer; a sugar rush of +1 Stamina per 2 g (up to +15, that day only).
 *  - Food: +10 HP for 135 g protein or more; +8 HP for no more than the calorie target + 150 kcal (2,150 for Kevin) over at least two meals.
 *  - Water +2 Stamina and +2 Focus per 250 ml, for the first half of the water target (1.5 L of 3 L). Coffee +3 Focus a cup (first 2); cups 3 and on cost 6 HP each.
 *  - Workout (same counting as live): -25 Stamina, +15 Focus, +5 HP today; +12 Stamina tomorrow, +20 if that day's
 *    protein reached 135 g.
 *  - Study, per 30 min up to 90 min: -5 Mana and -5 Focus (concentrating spends both). Study never costs HP.
 *    Study and reading count timer minutes in full and hand-added ones up to a cap (see [Rules]).
 *  - Reading +15 Mana and +5 Focus per 30 min. A journal entry +20 Mana, +8 Focus.
 *  - Social media drains as live (-1 HP and Mana per 5 min, -1 Focus per 2 min) after 10 free minutes a day;
 *    YouTube as live. Under 30 min of social media yesterday gives +15 Focus.
 */
object VitalsB {
    const val TOP = 100.0
    const val OVERCHARGE_TOP = 110.0
    const val LOW = 25.0
    /** The waking day's drain on Stamina and Focus, and on Mana. */
    const val DRAIN = 60.0
    const val MANA_DRAIN = 45.0
    /** Where a full night's Stamina and Focus are drained down to by bedtime, before the day's gains and costs. */
    const val END_LEVEL = TOP - DRAIN
    /** Each bar's own state compares it with a good day's line (100 on waking, END_LEVEL at 23:00; HP stays at 100). */
    const val PRIME_PACE = 0.85
    const val LOW_PACE = 0.5
    /** A bar shows Prime (and glows) only if it also woke up at this or more and is still above [PRIME_FLOOR]. */
    const val PRIME_WAKE = 85.0
    const val PRIME_FLOOR = 25.0
    /** HP, Stamina or Focus waking under this (under 6 h of sleep) makes the day a Rest Day. */
    const val REST_DAY_BELOW = 80.0
    const val NO_SLEEP_START = 70.0

    val BARS = listOf(
        Vitals.Bar("hp", "HP", "Sleep sets it (7.5 h = 100, 8 h = 110); regenerates 12 a day; sugar over 30 g, coffee after 2 cups and screens lower it; protein, sensible calories and workouts raise it", 12.0),
        Vitals.Bar("stamina", "Stamina", "Sleep sets it (7.5 h = 100, 8 h = 110); drains 60 over your 16 waking hours (100 down to 40); sleep debt, being ill and workouts spend it (workouts pay it back tomorrow); water and a sugar rush top it up", -DRAIN),
        Vitals.Bar("mana", "Mana", "Resets to 52 each morning (+20 for 7.5 h sleep, +25 for deep + REM 35%); drains 45 over your 16 waking hours (72 down to 27); study and social media spend it, reading and journal refill it", -MANA_DRAIN),
        Vitals.Bar("focus", "Focus", "Sleep sets it (7.5 h = 100, 8 h = 110); drains 60 over your 16 waking hours (100 down to 40); sleep debt, a broken night, drinks, study and screens spend it; reading, water, workouts and a calm social day yesterday raise it", -DRAIN),
    )

    fun topOf(key: String) = if (key == "mana") TOP else OVERCHARGE_TOP

    const val SLEEP_FULL_MINUTES = 450.0
    const val SLEEP_OVERCHARGE_MINUTES = 480.0

    const val MANA_RESET = 52.0
    const val MANA_RESTED = 20.0
    const val MANA_DEEP_REM = 25.0

    const val SUGAR_BUFFER_G = 30.0
    const val SUGAR_RUSH_CAP = 15.0
    const val PROTEIN_TARGET_G = 135.0
    /** The HP protein rule counts from this share of the person's protein target (Kevin: 150 g x 0.9 = 135 g). */
    const val PROTEIN_SHARE = 0.9
    const val PROTEIN_HP = 10.0
    const val KCAL_LIMIT = 2150.0
    /** The HP calorie rule allows this much over the person's own calorie target (Kevin: 2,000 + 150 = 2,150). */
    const val KCAL_MARGIN = 150.0
    const val KCAL_HP = 8.0
    const val COFFEE_FREE_CUPS = 2.0
    const val COFFEE_HP = -6.0

    const val WORKOUT_STAMINA = -25.0
    const val WORKOUT_FOCUS = 15.0
    const val WORKOUT_HP = 5.0
    const val WORKOUT_NEXT_DAY_STAMINA = 12.0
    const val WORKOUT_NEXT_DAY_STAMINA_FED = 20.0

    const val STUDY_MAX_MINUTES = 90.0
    const val STUDY_MANA = -5.0
    const val STUDY_FOCUS = -5.0
    const val READING_MANA = 15.0
    const val READING_FOCUS = 5.0
    const val JOURNAL_MANA = 20.0
    const val JOURNAL_FOCUS = 8.0

    const val SOCIAL_GRACE_MINUTES = 10.0
    const val CALM_SOCIAL_MINUTES = 30.0
    const val CALM_NEXT_DAY_FOCUS = 15.0

    const val DEBT_NIGHTS = 4
    const val DEBT_PER_HOUR = 3.0
    const val DEBT_MAX = 15.0
    /** Prime Condition also needs this much sleep and no more than [PRIME_MAX_DEBT_HOURS] of sleep debt (from Dec 29). */
    const val PRIME_SLEEP_MINUTES = 420.0
    const val PRIME_MAX_DEBT_HOURS = 2.0
    const val BROKEN_AWAKE_MINUTES = 45.0
    const val BROKEN_FOCUS = -8.0
    const val DRINKS_FOCUS = -10.0
    const val DRINKS_HP = -5.0
    const val ILL_STAMINA = -15.0
    const val ILL_FOCUS = -15.0
    /** The waking day: from the watch's wake-up time (minute of the day), or 07:00, for 16 hours. */
    const val DEFAULT_WAKE_MINUTE = 420.0
    const val AWAKE_MINUTES = 960.0
    /** Water tops up Stamina and Focus for this share of the person's water target. */
    const val WATER_CAP_SHARE = 0.5
    const val DEFAULT_WATER_CAP_ML = 1500.0

    data class Debuff(val name: String, val why: String, val fix: String)

    val DEBUFFS = mapOf(
        "hp" to Debuff("Sluggish", "Sugar crash or poor sleep",
            "sleep 7.5 h, keep sugar under 30 g, hit 135 g protein (+10) or work out (+5)."),
        "stamina" to Debuff("Fatigued", "Needs hydration or a rest day",
            "drink water (+2 per 250 ml, first 1.5 L), sleep 7.5 h, and pay back sleep debt with a few full nights; yesterday's workout pays back +12 (+20 with 135 g protein)."),
        "mana" to Debuff("Brain Fog", "Mana is running dry",
            "read 30 min (+15), write a journal entry (+20) or sleep 7.5 h for a bigger morning reset."),
        "focus" to Debuff("Scattered", "Running on empty",
            "the reason lines show what took it; keep social media short (+15 tomorrow under your target), drink water, read, and sleep 7.5 h."),
    )

    fun afterSleep(minutes: Double): Double {
        if (minutes <= SLEEP_FULL_MINUTES) return TOP * minutes / SLEEP_FULL_MINUTES
        val extra = minOf(minutes, SLEEP_OVERCHARGE_MINUTES) - SLEEP_FULL_MINUTES
        return TOP + (OVERCHARGE_TOP - TOP) * extra / (SLEEP_OVERCHARGE_MINUTES - SLEEP_FULL_MINUTES)
    }

    fun deepRemOk(m: Map<String, Double>, sleep: Double): Boolean =
        (m["sleep.deep_minutes"] ?: 0.0) + (m["sleep.rem_minutes"] ?: 0.0) >= 0.35 * sleep

    fun manaReset(m: Map<String, Double>, sleep: Double): Double =
        MANA_RESET + (if (sleep >= SLEEP_FULL_MINUTES) MANA_RESTED else 0.0) + (if (deepRemOk(m, sleep)) MANA_DEEP_REM else 0.0)

    fun proteinHit(m: Map<String, Double>, min: Double = PROTEIN_TARGET_G) = (m["food.protein_g"] ?: 0.0) >= min - 1e-9

    fun mealsLogged(m: Map<String, Double>) = Food.MEALS.count { (m["food.$it.kcal"] ?: 0.0) > 0 }

    /** The day's changes to each bar. */
    fun effects(
        m: Map<String, Double>, youtubeMinutes: Double, yesterday: Map<String, Double>,
        kcalLimit: Double = KCAL_LIMIT, proteinMin: Double = PROTEIN_TARGET_G, calmMinutes: Double = CALM_SOCIAL_MINUTES,
        debtHours: Double = 0.0, waterCapMl: Double = DEFAULT_WATER_CAP_ML,
    ): Map<String, MutableList<Vitals.Effect>> {
        val out = BARS.associate { it.key to mutableListOf<Vitals.Effect>() }
        fun add(bar: String, label: String, points: Double, temporary: Boolean = false) {
            val p = Math.rint(points * 10) / 10
            if (p != 0.0) out.getValue(bar).add(Vitals.Effect(label, p, temporary))
        }

        val synced = "screen.total_minutes" in m
        val social = m["screen.social_media_minutes"] ?: 0.0
        val counted = maxOf(0.0, social - SOCIAL_GRACE_MINUTES)
        if (synced) {
            for (bar in listOf("hp", "mana", "focus")) {
                val every = if (bar == "focus") Vitals.SOCIAL_FOCUS_MINUTES else Vitals.SOCIAL_HP_MANA_MINUTES
                add(bar, "Social media (${social.toInt()} min, first ${SOCIAL_GRACE_MINUTES.toInt()} free)",
                    Vitals.screenDrain(counted, every))
            }
        }
        for (bar in listOf("hp", "mana", "focus")) {
            val every = (if (bar == "focus") Vitals.SOCIAL_FOCUS_MINUTES else Vitals.SOCIAL_HP_MANA_MINUTES) * Vitals.YOUTUBE_FACTOR
            add(bar, "YouTube (${youtubeMinutes.toInt()} min)", Vitals.screenDrain(youtubeMinutes, every))
        }

        // Food.
        val sugar = m["food.sugar_g"] ?: 0.0
        val sugarLabel = Math.rint(sugar).toInt()
        add("hp", "Sugar ($sugarLabel g, ${SUGAR_BUFFER_G.toInt()} g free)", -Math.floor(maxOf(0.0, sugar - SUGAR_BUFFER_G) / 2))
        add("stamina", "Sugar rush ($sugarLabel g, today only)", minOf(SUGAR_RUSH_CAP, Math.floor(sugar / 2)), temporary = true)
        if (proteinHit(m, proteinMin)) add("hp", "Protein ${Math.rint(proteinMin).toInt()} g+", PROTEIN_HP)
        val kcal = m["food.kcal"] ?: 0.0
        if (kcal > 0 && kcal <= kcalLimit && mealsLogged(m) >= 2) add("hp", "Calories on target (${kcal.toInt()} kcal)", KCAL_HP)

        // Last night and today: sleep debt, a broken night, drinks, being ill.
        if (debtHours >= 0.5) {
            val label = "Sleep debt: ${"%.1f".format(java.util.Locale.UK, debtHours)} h short over the $DEBT_NIGHTS nights before"
            val cost = -minOf(DEBT_MAX, Math.rint(DEBT_PER_HOUR * debtHours))
            add("stamina", label, cost)
            add("focus", label, cost)
        }
        val awake = m["sleep.awake_minutes"] ?: 0.0
        if (Rules.tag(m, "broken_night")) add("focus", "Broken night", BROKEN_FOCUS)
        else if (awake >= BROKEN_AWAKE_MINUTES) add("focus", "Broken night (${awake.toInt()} min awake)", BROKEN_FOCUS)
        if (Rules.tag(m, "drinks")) {
            add("focus", "Drinks last night", DRINKS_FOCUS)
            add("hp", "Drinks last night", DRINKS_HP)
        }
        if (Rules.tag(m, "ill")) {
            add("stamina", "Ill", ILL_STAMINA)
            add("focus", "Ill", ILL_FOCUS)
        }

        // Drinks.
        val ml = m["water.ml"] ?: 0.0
        val water = Vitals.WATER_PER_250_ML * Math.floor(minOf(ml, waterCapMl) / 250)
        val waterLabel = if (ml > waterCapMl) "Water (first ${"%.1f".format(java.util.Locale.UK, waterCapMl / 1000)} L count)" else "Water"
        add("stamina", waterLabel, water)
        add("focus", waterLabel, water)
        val cups = m["coffee.cups"] ?: 0.0
        add("focus", "Coffee", 3 * minOf(cups, COFFEE_FREE_CUPS))
        add("hp", "Coffee past ${COFFEE_FREE_CUPS.toInt()} cups", COFFEE_HP * maxOf(0.0, Math.floor(cups) - COFFEE_FREE_CUPS))

        // Workouts: spend today, recover tomorrow.
        if (Vitals.workedOut(yesterday)) {
            if (proteinHit(yesterday, proteinMin)) add("stamina", "Recovery: yesterday's workout + protein", WORKOUT_NEXT_DAY_STAMINA_FED)
            else add("stamina", "Recovery: yesterday's workout", WORKOUT_NEXT_DAY_STAMINA)
        }
        if (Vitals.workedOut(m)) {
            add("stamina", "Workout", WORKOUT_STAMINA)
            add("focus", "Workout", WORKOUT_FOCUS)
            add("hp", "Workout", WORKOUT_HP)
        }

        // Mind: reading and journal refill Mana, study spends it.
        val reading = Rules.readingMinutes(m)
        add("mana", "Reading", READING_MANA * reading / 30)
        add("focus", "Reading", READING_FOCUS * reading / 30)
        val journal = Rules.journalEntries(m) >= 1
        if (journal) {
            add("mana", "Journal entry", JOURNAL_MANA)
            add("focus", "Journal entry", JOURNAL_FOCUS)
        }
        val blocks = minOf(Rules.studyMinutes(m), STUDY_MAX_MINUTES) / 30
        if (blocks > 0) {
            add("mana", "Study", STUDY_MANA * blocks)
            add("focus", "Study (concentrating)", STUDY_FOCUS * blocks)
        }

        val calm = "screen.total_minutes" in yesterday && (yesterday["screen.social_media_minutes"] ?: 0.0) < calmMinutes
        if (calm) add("focus", "Social media under ${Math.rint(calmMinutes).toInt()} min yesterday", CALM_NEXT_DAY_FOCUS)
        return out
    }

    /** The share of the waking day (16 h from [wakeMinute]) that has passed at [dayShare] of the calendar day. */
    fun awakeShare(dayShare: Double, wakeMinute: Double = DEFAULT_WAKE_MINUTE): Double =
        ((dayShare * 1440 - wakeMinute) / AWAKE_MINUTES).coerceIn(0.0, 1.0)

    fun tickShare(bar: Vitals.Bar, dayShare: Double, wakeMinute: Double = DEFAULT_WAKE_MINUTE) =
        if (bar.tickPerDay > 0) dayShare else awakeShare(dayShare, wakeMinute)

    /** When the watch says you got up (minute of the day), or 07:00. */
    fun wakeMinute(m: Map<String, Double>): Double =
        m["sleep.wake_minute"]?.takeIf { it in 0.0..1439.0 && (m["sleep.total_minutes"] ?: 0.0) > 0 } ?: DEFAULT_WAKE_MINUTE

    fun endValue(key: String, start: Double, gained: Double, tick: Double): Double {
        val top = topOf(key)
        return Vitals.applyTick((start + gained).coerceIn(0.0, top), tick).coerceIn(0.0, top)
    }

    /**
     * Sleep debt going into a day: hours short of 7.5 h over the [DEBT_NIGHTS] nights before last night, with longer
     * nights paying it back, never below 0. [nights] is newest first and starts with the night before last night;
     * nights with no sleep synced are skipped (missing data is not a bad night).
     */
    fun sleepDebt(nights: List<Double?>): Double {
        val known = nights.take(DEBT_NIGHTS).filterNotNull().filter { it > 0 }
        return maxOf(0.0, known.sumOf { SLEEP_FULL_MINUTES - it } / 60)
    }

    /** The day's overall state, judged on how you woke up, shown as the badge above the bars. */
    data class Condition(val state: String, val title: String, val detail: String) {
        companion object {
            val PRIME = Condition("prime", "Prime Condition", "You slept 7 h+ with no real sleep debt and woke with all four bars strong: training, commits and journal earn +10% XP all day.")
            val STEADY = Condition("steady", "Steady", "A fair start. Sleep 7 h+ and keep sleep debt under 2 h for Prime Condition: +10% XP on training, commits and journal.")
            val REST = Condition("rest", "Rest Day", "A short night (under 6 h), so your bars started low. No XP is lost, but they drain at the usual pace, so they run low sooner today. Top up with water, go easy, and an early night brings Prime back.")
            val BROKEN = Condition("rest", "Rest Day", "A broken, short night, so your bars started low. That's not on you: no XP is lost. Go easy, and catch up on sleep when you can.")
            val SICK = Condition("sick", "Sick Day", "You're ill, so your bars are lower and that's expected. No XP is lost. Rest, drink water, and come back when you're better.")
            val SHIFT = Condition("shift", "Night shift", "Your bars follow your own waking day, starting when you woke up. No Rest Day for sleeping in the daytime.")
            val NO_SLEEP = Condition("unknown", "Steady", "No sleep logged yet, so the bars start at 70. Sync your watch to see today's real condition.")
        }
    }

    fun condition(
        start: Map<String, Double>, sleepLogged: Boolean, m: Map<String, Double> = emptyMap(), debtHours: Double = 0.0,
        newRules: Boolean = false,
    ): Condition {
        val barsPrime = BARS.all { start.getValue(it.key) >= TestB.PRIME_MIN }
        val short = listOf("hp", "stamina", "focus").any { start.getValue(it) < REST_DAY_BELOW }
        if (!newRules) return when {
            !sleepLogged -> Condition.NO_SLEEP
            short -> Condition.REST
            barsPrime -> Condition.PRIME
            else -> Condition.STEADY
        }
        val sleep = m["sleep.total_minutes"] ?: 0.0
        return when {
            Rules.tag(m, "ill") -> Condition.SICK
            Rules.tag(m, "night_shift") -> Condition.SHIFT
            !sleepLogged -> Condition.NO_SLEEP
            short -> if (Rules.tag(m, "broken_night")) Condition.BROKEN else Condition.REST
            barsPrime && sleep >= PRIME_SLEEP_MINUTES && debtHours <= PRIME_MAX_DEBT_HOURS && !Rules.tag(m, "drinks") -> Condition.PRIME
            debtHours > PRIME_MAX_DEBT_HOURS -> Condition("steady", "Steady",
                "Sleep debt of ${"%.1f".format(java.util.Locale.UK, debtHours)} h from the last few nights holds Prime back. A couple of full nights pays it off.")
            Rules.tag(m, "drinks") -> Condition("steady", "Steady", "Drinks last night hold Prime back today.")
            barsPrime -> Condition("steady", "Steady", "Nearly there: Prime needs 7 h+ of sleep as well.")
            else -> Condition.STEADY
        }
    }

    /** The day's tick: the same every day, whatever the start (no gentler drain on a Rest Day). */
    fun dayTick(bar: Vitals.Bar): Double = bar.tickPerDay

    /** A good day's line at this point of the day: 100 on waking, falling to END_LEVEL at bedtime (HP stays at 100). */
    fun paceLine(bar: Vitals.Bar, dayShare: Double, wakeMinute: Double = DEFAULT_WAKE_MINUTE): Double =
        if (bar.tickPerDay > 0) TOP else TOP - (TOP - END_LEVEL) * awakeShare(dayShare, wakeMinute)

    /**
     * How the day is going, from where Stamina, Focus and Mana will end up by bedtime with what's logged so far, and
     * the day's condition. [why] holds the biggest reasons (costs on a rough or bad day, gains on a good one), [best]
     * the line that helped most. Shown as "day" in /game-b, so good and bad days can look completely different.
     */
    data class DayGrade(val grade: String, val title: String, val score: Int, val why: List<String>, val best: String?)

    // Calibrated on 1,800 simulated adults (2026-12-28): a typical day lands "good" or "rough", real bad days "bad".
    const val GREAT_SCORE = 42
    const val GOOD_SCORE = 24
    const val ROUGH_SCORE = 10

    /** Lines that are an investment, not a reason a day went badly (a workout costs Stamina today, pays it back tomorrow). */
    private val NOT_A_COST = setOf("Workout")

    fun grade(ends: Map<String, Double>, fx: Map<String, List<Vitals.Effect>>, cond: Condition, m: Map<String, Double> = emptyMap()): DayGrade {
        val score = Math.rint(listOf("stamina", "focus", "mana").map { ends.getValue(it) }.average()).toInt()
        // A night that wasn't your choice (ill, a broken night, a night shift) is never called a bad day.
        val excused = cond.state == "sick" || Rules.tag(m, "broken_night") || Rules.tag(m, "night_shift")
        val g = when {
            cond.state == "sick" -> "rough"
            score >= GREAT_SCORE && cond.state != "rest" -> "great"
            score >= GOOD_SCORE -> "good"
            score >= ROUGH_SCORE || excused -> "rough"
            else -> "bad"
        }
        // Reasons: the same label on several bars is one reason, its points added up.
        val byLabel = linkedMapOf<String, Double>()
        for (k in listOf("stamina", "focus", "mana")) for (e in fx[k].orEmpty()) {
            // The sugar rush wears off and isn't a reason the day went well.
            if (e.points == 0.0 || e.temporary) continue
            val label = e.label.substringBefore(" (").substringBefore(":")
            byLabel[label] = (byLabel[label] ?: 0.0) + e.points
        }
        val costs = byLabel.filterValues { it < 0 }.filterKeys { it !in NOT_A_COST }.entries.sortedBy { it.value }.map { it.key }
        val gains = byLabel.filterValues { it > 0 }.entries.sortedByDescending { it.value }.map { it.key }
        val sleepNote = when (cond.state) {
            "rest" -> "Short night"
            else -> null
        }
        val why = (if (g == "great" || g == "good") gains else listOfNotNull(sleepNote) + costs).take(3)
        val title = when (g) {
            "great" -> "Great day"
            "good" -> "Good day"
            "rough" -> when {
                cond.state == "sick" -> "Sick day: go easy"
                excused && score < ROUGH_SCORE -> "Tough night: go easy on yourself"
                else -> "Rough day"
            }
            else -> "Running on empty"
        }
        return DayGrade(g, title, score, why, gains.firstOrNull())
    }

    class Result(
        val bars: List<Vitals.BarState>, val prime: Map<LocalDate, Boolean>, val condition: Map<LocalDate, Condition> = emptyMap(),
        val grade: Map<LocalDate, DayGrade> = emptyMap(),
    )

    /** Past days apply in full; the last day only ticks by the share of it that has passed (0 to 1). */
    fun run(
        days: List<Vitals.DayInput>, todayElapsed: Double = 1.0, kcalLimit: Double = KCAL_LIMIT,
        proteinMin: Double = PROTEIN_TARGET_G,
        // Yesterday's social media target, for the calm day bonus (the person's own target, see Profile.socialTarget).
        socialTarget: (LocalDate) -> Double = { CALM_SOCIAL_MINUTES },
        waterCapMl: Double = DEFAULT_WATER_CAP_ML,
    ): Result {
        val values = BARS.associate { it.key to Vitals.START_VALUE }.toMutableMap()
        val last = mutableMapOf<String, Triple<Double, Double, List<Vitals.Effect>>>()
        val prime = linkedMapOf<LocalDate, Boolean>()
        val conditions = linkedMapOf<LocalDate, Condition>()
        val grades = linkedMapOf<LocalDate, DayGrade>()
        val dayTicks = mutableMapOf<String, Double>()
        var lastShare = 1.0
        var lastWake = DEFAULT_WAKE_MINUTE
        var yesterday: Map<String, Double> = emptyMap()
        days.forEachIndexed { i, d ->
            val m = d.metrics
            val isToday = i == days.size - 1
            val share = if (isToday) todayElapsed else 1.0
            val newRules = Rules.on(d.date)
            val start = values.toMutableMap()
            val resets = mutableMapOf<String, String>()
            val sleep = m["sleep.total_minutes"]
            if (sleep != null && sleep != 0.0) {
                val hours = "%.1f".format(java.util.Locale.UK, sleep / 60)
                for (k in listOf("hp", "stamina", "focus")) {
                    start[k] = afterSleep(sleep)
                    resets[k] = "Slept $hours h: set to ${Math.rint(start.getValue(k)).toInt()}" +
                        if (sleep > SLEEP_FULL_MINUTES) " (Overcharge)" else ""
                }
                start["mana"] = manaReset(m, sleep)
                resets["mana"] = "Morning reset to ${start.getValue("mana").toInt()}" + listOfNotNull(
                    if (sleep >= SLEEP_FULL_MINUTES) "7.5 h sleep +20" else null,
                    if (deepRemOk(m, sleep)) "deep + REM +25" else null,
                ).joinToString("") { ", $it" }
            } else {
                // Missing data is not a bad night: start from a neutral 70 (Mana its usual 52) rather than last night's low.
                for (k in listOf("hp", "stamina", "focus")) {
                    start[k] = NO_SLEEP_START
                    resets[k] = "No sleep logged: starts at ${NO_SLEEP_START.toInt()}"
                }
                start["mana"] = MANA_RESET
                resets["mana"] = "No sleep logged: morning reset to ${MANA_RESET.toInt()}"
            }
            // The nights before last night, newest first.
            val debt = if (newRules) sleepDebt((1..DEBT_NIGHTS).map { k -> days.getOrNull(i - k)?.metrics?.get("sleep.total_minutes") }) else 0.0
            val fx = effects(m, d.youtubeMinutes, yesterday, kcalLimit, proteinMin, socialTarget(d.date.minusDays(1)),
                debtHours = debt, waterCapMl = if (newRules) waterCapMl else Double.MAX_VALUE)
            for ((k, label) in resets) fx.getValue(k).add(0, Vitals.Effect(label, 0.0))
            yesterday = m

            // The day's condition is judged on how you woke up, after the morning reset. It then lasts the day.
            val cond = condition(start, sleep != null && sleep != 0.0, m, debt, newRules)
            conditions[d.date] = cond
            prime[d.date] = cond.state == "prime"
            lastShare = share
            val wake = if (newRules) wakeMinute(m) else DEFAULT_WAKE_MINUTE
            lastWake = wake
            val ends = mutableMapOf<String, Double>()
            for (bar in BARS) {
                val all = fx.getValue(bar.key)
                val gained = all.sumOf { it.points }
                // The sugar rush shows on its own day but has worn off by the next.
                val lasting = gained - all.filter { it.temporary }.sumOf { it.points }
                val s = start.getValue(bar.key)
                val tick = dayTick(bar)
                values[bar.key] = endValue(bar.key, s, if (isToday) gained else lasting, tick * tickShare(bar, share, wake))
                ends[bar.key] = endValue(bar.key, s, gained, tick)
                last[bar.key] = Triple(s, gained, all)
                dayTicks[bar.key] = tick
            }
            grades[d.date] = grade(ends, fx, cond, m)
        }
        val bars = BARS.map { bar ->
            val (start, gained, fx) = last[bar.key] ?: Triple(Vitals.START_VALUE, 0.0, emptyList())
            val value = values.getValue(bar.key)
            Vitals.BarState(
                key = bar.key, name = bar.name, about = bar.about, value = Math.rint(value).toInt(),
                low = value < LOW_PACE * paceLine(bar, lastShare, lastWake), top = topOf(bar.key),
                startOfDay = Math.rint(start * 10) / 10, gainedToday = Math.rint(gained * 10) / 10,
                endOfDay = Math.rint(endValue(bar.key, start, gained, dayTicks[bar.key] ?: bar.tickPerDay)).toInt(), today = fx,
                tickPerDay = Math.rint((dayTicks[bar.key] ?: bar.tickPerDay) * 10) / 10,
                tickFromHour = if (bar.tickPerDay < 0) lastWake / 60 else null,
            )
        }
        return Result(bars, prime, conditions, grades)
    }
}
