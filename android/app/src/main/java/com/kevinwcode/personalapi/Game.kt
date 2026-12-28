package com.kevinwcode.personalapi

import java.time.LocalDate
import java.time.LocalDateTime
import java.util.Locale

/**
 * The RPG layer, worked out on the phone: each day's stats become XP, and total XP a level from 1 to 110.
 * A port of the server's app/game.py with the same numbers, so the phone and the PC agree. Every day from
 * [DEFAULT_GAME_START] is scored again from the stored stats each time, so a late sync or a rule change re-scores the
 * past, and a day never scores below 0.
 */
object Game {
    val DEFAULT_GAME_START: LocalDate = LocalDate.of(2026, 10, 23)
    const val MAX_LEVEL = 110

    data class Quarter(val name: String, val first: Int, val last: Int, val start: Int, val step: Int)

    val QUARTERS = listOf(
        Quarter("Initiate", 1, 27, 500, 60),
        Quarter("Challenger", 28, 55, 2300, 50),
        Quarter("Veteran", 56, 83, 3800, 50),
        Quarter("Master", 84, 109, 5300, 50),
    )

    fun levelCost(level: Int): Int {
        val q = QUARTERS.first { level in it.first..it.last }
        return q.start + (level - q.first) * q.step
    }

    fun tier(level: Int): String = QUARTERS.firstOrNull { level <= it.last }?.name ?: QUARTERS.last().name

    val XP_TO_MAX: Int = (1 until MAX_LEVEL).sumOf { levelCost(it) }

    data class LevelInfo(val level: Int, val tier: String, val levelXp: Int, val levelCost: Int?, val xpToNext: Int)

    /** Python's round(): halves go to the even number, so the phone rounds exactly like the server. */
    fun pyRound(x: Double): Int = Math.rint(x).toInt()

    /** scale shrinks the curve for a single stat (its daily max / the whole day's max). */
    fun levelFor(totalXp: Double, scale: Double = 1.0): LevelInfo {
        var level = 1
        var left = totalXp
        while (level < MAX_LEVEL && left >= levelCost(level) * scale - 1e-6) {
            left -= levelCost(level) * scale
            level += 1
        }
        val cost = if (level < MAX_LEVEL) pyRound(levelCost(level) * scale) else null
        return LevelInfo(
            level = level, tier = tier(level),
            levelXp = if (cost != null && cost != 0) pyRound(left) else 0,
            levelCost = cost,
            xpToNext = if (cost != null && cost != 0) pyRound(cost - left) else 0,
        )
    }

    val STAT_RANKS = listOf(27 to "Novice", 55 to "Adept", 83 to "Expert", MAX_LEVEL to "Master")

    /** 8 at level 1 up to 20 at level 110, and its modifier (score - 10) / 2 rounded down, so -1 to +5. */
    fun abilityScore(level: Int): Pair<Int, Int> {
        val score = 8 + level * 12 / MAX_LEVEL
        return score to Math.floorDiv(score - 10, 2)
    }

    data class Line(val key: String, val label: String, val stat: String, var xp: Int, val max: Int, val detail: String)

    data class Ctx(
        val rhrBase: Double? = null, val hrvBase: Double? = null, val youtube: Double = 0.0,
        /** Social media minutes to stay under for XP; over twice this costs 50. See [Profile.socialTarget]. */
        val socialTarget: Double = Profile.SOCIAL_DEFAULT_TARGET,
        /** The 1.0 rules (from [Rules.SINCE]): timed study and reading, journal words, real bests, YouTube scale. */
        val newRules: Boolean = false,
        /** The best logged for "Something to improve" on any earlier day; null = none yet. */
        val goalBestBefore: Double? = null,
    )

    private fun truthy(v: Double?) = v != null && v != 0.0
    // Halves round to even, like Python's f"{v:.0f}", so a 60.5 average reads 60 on both.
    private fun f0(v: Double) = String.format(Locale.UK, "%.0f", Math.rint(v))

    /** One line per stat. m is the day's metrics from [DayMetrics.build]; ctx holds baselines from earlier days. */
    fun scoreDay(m: Map<String, Double>, ctx: Ctx, profile: Profile = Profile.KEVIN): List<Line> =
        allLines(m, ctx, profile).filter { profile.lineOn(it.key) }

    /** Every line, switched on or not. The kettlebell line is the strength line, named after the person's training. */
    private fun allLines(m: Map<String, Double>, ctx: Ctx, profile: Profile = Profile.KEVIN): List<Line> {
        val lines = mutableListOf<Line>()

        // Sleep: 7.5 h asleep, plus deep and REM together making up 35% or more of it.
        val sleep = m["sleep.total_minutes"]
        if (truthy(sleep)) {
            val s = sleep!!
            val deepRem = (m["sleep.deep_minutes"] ?: 0.0) + (m["sleep.rem_minutes"] ?: 0.0)
            val xp = (if (s >= 450) 75 else 0) + (if (deepRem >= 0.35 * s) 50 else 0)
            lines += Line("sleep", "Sleep", "CON", xp, 125,
                String.format(Locale.UK, "%.1f h, deep + REM %.0f%%", s / 60, 100 * deepRem / s))
        } else lines += Line("sleep", "Sleep", "CON", 0, 125, "No sleep synced")

        // Heart: resting HR no more than 2 bpm over its 30-day average, and HRV above its average.
        val rhr = m["health.resting_heart_rate"]
        val hrv = m["health.hrv_rmssd"]
        var xp = 0
        val parts = mutableListOf<String>()
        if (truthy(rhr)) {
            val base = ctx.rhrBase
            if (base == null || rhr!! <= base + 2) xp += 40
            parts += "resting ${f0(rhr!!)} bpm" + (if (truthy(base)) " (avg ${f0(base!!)})" else "")
        }
        if (truthy(hrv)) {
            val base = ctx.hrvBase
            if (base == null || hrv!! > base) xp += 35
            parts += "HRV ${f0(hrv!!)} ms"
        } else parts += "no HRV from your health app"
        lines += Line("heart", "Heart rate & HRV", "CON", xp, 75, parts.joinToString(", "))

        val steps = m["health.steps"] ?: 0.0
        lines += Line("steps", "Steps", "CON", minOf(Math.floor(steps / 1000).toInt() * 10, 100), 100,
            String.format(Locale.UK, "%,.0f steps", steps))

        val sessions = m["workout.sessions"] ?: 0.0
        val minutes = m["workout.minutes"] ?: 0.0
        xp = (if (sessions != 0.0) 75 else 0) + (if (sessions != 0.0 && minutes >= 30) 40 else 0)
        lines += Line("workout", "Workout", "STR", xp, 150,
            if (sessions != 0.0) "${f0(sessions)} session(s), ${f0(minutes)} min" else "No workout")

        val kb = m.any { (k, v) -> v > 0 && k.startsWith("kb.") && (k.endsWith(".sets") || k.endsWith(".done")) }
        lines += Line("kettlebell", profile.training.ifBlank { "Training" }, "STR", if (kb) 75 else 0, 75, if (kb) "Session logged" else "No session")

        // Something to improve (Kevin's catch drill): 50 XP on a day a best is logged.
        val goal = profile.goal
        val isCatch = goal == null || goal.metric == Profile.CATCH_METRIC
        val best = m[goal?.metric ?: Profile.CATCH_METRIC]
        // From the 1.0 rules a logged number only scores when it beats every earlier best.
        val newBest = truthy(best) && (!ctx.newRules || ctx.goalBestBefore == null || best!! > ctx.goalBestBefore)
        lines += Line("catch", if (isCatch) "Catch drill" else goal!!.name, "STR", if (newBest) 50 else 0, 50,
            when {
                truthy(best) && ctx.newRules && !newBest -> "${f0(best!!)} ${goal?.unit ?: "yd"}".trimEnd() + " (best so far ${f0(ctx.goalBestBefore!!)}: beat it for XP)"
                truthy(best) && ctx.newRules && ctx.goalBestBefore != null -> "${f0(best!!)} ${goal?.unit ?: "yd"}".trimEnd() + " (new best!)"
                truthy(best) -> "${f0(best!!)} ${goal?.unit ?: "yd"}".trimEnd()
                isCatch -> "No drill"
                else -> "Nothing logged yet"
            })

        // INT: study and GitHub. Study is 25 XP per 30 minutes, up to 2 hours.
        val study = m["study.minutes"] ?: 0.0
        val studyCounted = if (ctx.newRules) Rules.studyMinutes(m) else study
        lines += Line("study", "Study", "INT", 25 * minOf(Math.floor(studyCounted / 30).toInt(), 4), 100,
            if (studyCounted < study) "${f0(study)} min (${f0(studyCounted)} count: time it for full XP)" else "${f0(study)} min")

        val commits = m["github.commits"] ?: 0.0
        lines += Line("github", "GitHub commits", "INT", 25 * minOf(commits.toInt(), 4), 100, "${f0(commits)} commit(s)")

        // WIS: reading and journal. Reading is 25 XP per 15 minutes, up to 45 minutes.
        val reading = m["reading.minutes"] ?: 0.0
        val readingCounted = if (ctx.newRules) Rules.readingMinutes(m) else reading
        lines += Line("reading", "Reading", "WIS", 25 * minOf(Math.floor(readingCounted / 15).toInt(), 3), 75,
            if (readingCounted < reading) "${f0(reading)} min (${f0(readingCounted)} count: time it for full XP)" else "${f0(reading)} min")

        val journal = m["journal.entries"] ?: 0.0
        val journalCounted = if (ctx.newRules) Rules.journalEntries(m).toDouble() else journal
        xp = (if (journalCounted >= 1) 75 else 0) + (if (journalCounted >= 2) 25 else 0)
        lines += Line("journal", "Journal", "WIS", xp, 100,
            when {
                journal == 0.0 -> "No entry yet"
                journalCounted < journal -> "${f0(journal)} entr${if (journal == 1.0) "y" else "ies"}, ${f0(m["journal.words"] ?: 0.0)} words (write ${f0(if (journalCounted < 1) Rules.JOURNAL_WORDS else Rules.JOURNAL_WORDS_SECOND)}+ in the app for XP)"
                else -> "${f0(journal)} entr${if (journal == 1.0) "y" else "ies"}"
            })

        // Screen time only counts once the phone has synced that day, so a missing day isn't read as 0 minutes.
        val synced = "screen.total_minutes" in m

        // CHA: time on calls and messaging apps, 25 XP per 10 minutes, up to 40 minutes.
        val talk = m["screen.communication_minutes"] ?: 0.0
        lines += Line("connect", "Calls & messages", "CHA", if (synced) 25 * minOf(Math.floor(talk / 10).toInt(), 4) else 0, 100,
            if (synced) "${f0(talk)} min" else "Phone not synced")

        // PER: less distraction. YouTube and social media.
        val yt = ctx.youtube
        // From the 1.0 rules: 50 for 20 min or less, 25 up to 60 min.
        val ytXp = when {
            !synced -> 0
            !ctx.newRules -> if (yt <= 60) 50 else 0
            yt <= YOUTUBE_FULL_MINUTES -> 50
            yt <= 60 -> 25
            else -> 0
        }
        lines += Line("youtube", "YouTube", "PER", ytXp, 50,
            if (!synced) "Phone not synced" else if (ctx.newRules) "${f0(yt)} min (20 or less: 50, up to 60: 25)" else "${f0(yt)} min (limit 60)")

        val social = m["screen.social_media_minutes"] ?: 0.0
        val target = ctx.socialTarget
        xp = if (!synced) 0 else if (social < target) 100 else if (social > 2 * target) -50 else 0
        lines += Line("social", "Social media", "PER", xp, 100,
            if (synced) "${f0(social)} min (under ${f0(target)} earns XP, over ${f0(2 * target)} costs 50)" else "Phone not synced")
        return lines
    }

    /** The whole day's max with everything on. Each stat's level curve is scaled against it, whatever is switched off. */
    val DAILY_MAX: Int = allLines(emptyMap(), Ctx()).sumOf { it.max }

    /** The day's max for what this person tracks. */
    fun dailyMax(profile: Profile): Int = scoreDay(emptyMap(), Ctx(), profile).sumOf { it.max }

    const val YOUTUBE_FULL_MINUTES = 20.0
    const val WELL_RESTED_MINUTES = 450.0
    const val WELL_RESTED_BONUS = 0.10

    data class StatSheet(
        val key: String, val label: String, val stat: String, val xp: Int, val level: Int, val rank: String,
        val score: Int, val modifier: Int, val levelXp: Int, val levelCost: Int?, val xpToNext: Int,
    )

    fun statSheet(key: String, label: String, stat: String, xp: Double, maxXp: Int): StatSheet {
        val lv = levelFor(xp, maxXp.toDouble() / DAILY_MAX)
        val (score, mod) = abilityScore(lv.level)
        return StatSheet(key, label, stat, pyRound(xp), lv.level, STAT_RANKS.first { lv.level <= it.first }.second,
            score, mod, lv.levelXp, lv.levelCost, lv.xpToNext)
    }

    private fun sheets(statXp: Map<String, Double>, profile: Profile = Profile.KEVIN): List<StatSheet> =
        allLines(emptyMap(), Ctx(), profile).map { statSheet(it.key, it.label, it.stat, statXp[it.key] ?: 0.0, it.max) }

    private val POWER_ORDER = compareBy<Pair<Int, Int>>({ it.first }, { it.second })

    /** Each group's (highest stat level, that stat's XP). */
    fun groupPower(stats: List<StatSheet>): Map<String, Pair<Int, Int>> {
        val byKey = stats.associateBy { it.key }
        return Perks.GROUPS.mapValues { (_, g) ->
            g.stats.map { byKey.getValue(it).level to byKey.getValue(it).xp }.maxWithOrNull(POWER_ORDER)!!
        }
    }

    data class CharacterClass(val name: String, val groups: List<String>, val detail: String)

    fun characterClass(stats: List<StatSheet>): CharacterClass {
        val power = groupPower(stats)
        val order = power.keys.sortedWith { a, b -> POWER_ORDER.compare(power.getValue(b), power.getValue(a)) }
        val first = order[0]
        val second = order[1]
        val ability = { g: String -> Perks.GROUPS.getValue(g).ability }
        val p1 = power.getValue(first).first
        val p2 = power.getValue(second).first
        return when {
            p1 < 2 -> CharacterClass("Adventurer", emptyList(), "Level a stat to 2 to find your class")
            p1 >= 2 * p2 -> CharacterClass(Perks.PURE_CLASSES.getValue(first), listOf(first), "Pure ${ability(first)}")
            else -> CharacterClass(Perks.DUAL_CLASSES.getValue(setOf(first, second)), listOf(first, second),
                "${ability(first)} + ${ability(second)}")
        }
    }

    /** The class from the 1.0 rules looks at the last 28 days. */
    const val CLASS_DAYS = 28
    /** Lines that fill up without effort count half toward the class, so effort decides it. */
    val PASSIVE_LINES = setOf("connect", "youtube", "social", "heart")
    const val PASSIVE_WEIGHT = 0.5
    /** A group needs this share of its best line's XP over the period before it can name a class. */
    const val CLASS_MIN_RATE = 0.10

    /** Each group's effort over the days given: its best line's share of that line's max, passive lines at half. */
    fun recentPower(history: List<List<Line>>): Map<String, Double> {
        val sum = mutableMapOf<String, Double>()
        val max = mutableMapOf<String, Double>()
        for (lines in history) for (l in lines) {
            sum[l.key] = (sum[l.key] ?: 0.0) + maxOf(0, l.xp)
            max[l.key] = (max[l.key] ?: 0.0) + l.max
        }
        return Perks.GROUPS.mapValues { (_, g) ->
            g.stats.filter { (max[it] ?: 0.0) > 0 }.maxOfOrNull {
                sum.getValue(it) / max.getValue(it) * (if (it in PASSIVE_LINES) PASSIVE_WEIGHT else 1.0)
            } ?: 0.0
        }
    }

    /** The class from the last 28 days of effort: the two strongest groups, a pure class when one is twice the other. */
    fun recentClass(history: List<List<Line>>): CharacterClass {
        val power = recentPower(history)
        val order = power.keys.sortedByDescending { power.getValue(it) }
        val first = order[0]
        val second = order[1]
        val ability = { g: String -> Perks.GROUPS.getValue(g).ability }
        val p1 = power.getValue(first)
        val p2 = power.getValue(second)
        return when {
            history.size < 3 || p1 < CLASS_MIN_RATE -> CharacterClass("Adventurer", emptyList(), "Keep going for a few days to find your class")
            p1 >= 2 * p2 -> CharacterClass(Perks.PURE_CLASSES.getValue(first), listOf(first), "Pure ${ability(first)} (last 4 weeks)")
            else -> CharacterClass(Perks.DUAL_CLASSES.getValue(setOf(first, second)), listOf(first, second),
                "${ability(first)} + ${ability(second)} (last 4 weeks)")
        }
    }

    data class GroupSheet(
        val key: String, val name: String, val ability: String, val level: Int, val tier: Int,
        val score: Int, val modifier: Int, val title: String?, val nextTierLevel: Int?,
        val earnedPerks: List<Pair<Int, Perks.Perk>>, val claimed: Map<Int, String>,
    )

    fun groupSheets(stats: List<StatSheet>, claims: Map<Pair<String, Int>, String>): List<GroupSheet> {
        val power = groupPower(stats)
        return Perks.GROUPS.map { (g, group) ->
            val level = power.getValue(g).first
            val tier = Perks.tierFor(level)
            val nextTier = Perks.TIERS.keys.firstOrNull { it > tier }
            val (score, mod) = abilityScore(level)
            GroupSheet(
                key = g, name = group.name, ability = group.ability, level = level, tier = tier,
                score = score, modifier = mod,
                title = if (tier > 0) Perks.PERKS.getValue(g to tier).title else null,
                nextTierLevel = nextTier?.let { Perks.TIERS.getValue(it).second },
                earnedPerks = Perks.TIERS.filter { (_, v) -> level >= v.second }.keys.map { it to Perks.PERKS.getValue(g to it) },
                claimed = claims.filterKeys { it.first == g }.mapKeys { it.key.second },
            )
        }
    }

    data class Buff(val name: String, val detail: String, val xp: Int)
    data class HistoryDay(val date: LocalDate, val xp: Int, val wellRested: Boolean, val socialOk: Boolean, val committed: Boolean)
    data class Streak(val key: String, val label: String, val days: Int, val unit: String)

    val STREAKS = listOf(
        Triple("social_ok", "social under 30 min", "day"),
        Triple("well_rested", "Well-Rested", "night"),
        Triple("committed", "any commit", "day"),
    )

    private fun kept(h: HistoryDay, key: String) = when (key) {
        "social_ok" -> h.socialOk
        "well_rested" -> h.wellRested
        else -> h.committed
    }

    /** Days in a row each habit was kept. Today counts as in progress, so a streak runs to yesterday until today meets it. */
    fun streaks(history: List<HistoryDay>): List<Streak> = STREAKS.map { (key, label, unit) ->
        val days = if (history.isNotEmpty() && !kept(history.last(), key)) history.dropLast(1) else history
        Streak(key, label, days.asReversed().takeWhile { kept(it, key) }.size, unit)
    }

    fun todayElapsed(day: LocalDate, now: LocalDateTime = LocalDateTime.now()): Double = when {
        day < now.toLocalDate() -> 1.0
        day > now.toLocalDate() -> 0.0
        else -> (now.hour * 3600 + now.minute * 60 + now.second) / 86400.0
    }

    data class State(
        val date: LocalDate, val level: LevelInfo, val totalXp: Int, val dayNumber: Int,
        val characterClass: CharacterClass, val title: String?, val todayXp: Int, val dailyMax: Int,
        val buffs: List<Buff>, val lines: List<Line>, val avgDailyXp14d: Int?, val daysToMaxLevel: Int?,
        val streaks: List<Streak>, val vitals: List<Vitals.BarState>, val stats: List<StatSheet>,
        val groups: List<GroupSheet>, val history: List<HistoryDay>, val profile: Profile = Profile.KEVIN,
    )

    private fun avg(values: List<Double>): Double? = if (values.isEmpty()) null else values.sum() / values.size

    /**
     * Scores every day from [gameStart] to [day]. [days] maps a date to that day's metrics (from [DayMetrics.build]).
     */
    fun build(
        allDays: Map<LocalDate, Map<String, Double>>, day: LocalDate, gameStart: LocalDate = DEFAULT_GAME_START,
        now: LocalDateTime = LocalDateTime.now(),
        // What this person tracks: switched-off activities are left out of the XP and the vitals.
        profile: Profile = Profile.KEVIN,
        // Test B hooks: an extra XP buff for a day, and a different vitals engine. The defaults are the live rules.
        extraBuff: ((LocalDate, List<Line>) -> List<Buff>)? = null,
        vitalsRun: (List<Vitals.DayInput>, Double) -> List<Vitals.BarState> = Vitals::run,
    ): State {
        val days = profile.stripDays(allDays)
        val lookback = gameStart.minusDays(30)
        val sortedDates = days.keys.sorted()

        // When each perk token was first logged as claimed. A claim only counts once the token was earned.
        val logged = Perks.PERKS.keys.associateWith { (g, t) ->
            sortedDates.firstOrNull { (days.getValue(it)[Perks.claimMetric(g, t)] ?: 0.0) > 0 }
        }
        val claims = linkedMapOf<Pair<String, Int>, LocalDate>()

        val history = mutableListOf<HistoryDay>()
        val statXp = mutableMapOf<String, Double>()
        val rhrSeen = mutableListOf<Double>()
        val hrvSeen = mutableListOf<Double>()
        var todayLines: List<Line> = emptyList()
        var todayBuffs: List<Buff> = emptyList()
        val vitalDays = mutableListOf<Vitals.DayInput>()
        val goalMetric = profile.goal?.metric ?: Profile.CATCH_METRIC
        var goalBest: Double? = null
        // Each day's line XP, for the class (the last [CLASS_DAYS] days of effort).
        val lineHistory = mutableListOf<List<Line>>()

        var d = lookback
        while (d <= day) {
            val m = days[d] ?: emptyMap()
            val youtube = m["screen.youtube_minutes"] ?: 0.0
            if (d >= gameStart) {
                val power = groupPower(sheets(statXp, profile))
                for ((gt, on) in logged) {
                    if (on == d && gt !in claims && power.getValue(gt.first).first >= Perks.TIERS.getValue(gt.second).second) {
                        claims[gt] = d
                    }
                }
                val yesterday = d.minusDays(1)
                val active = claims.filterValues { it == d }.keys
                val buffs = mutableListOf<Buff>()

                val ctx = Ctx(
                    rhrBase = avg(rhrSeen.takeLast(30)), hrvBase = avg(hrvSeen.takeLast(30)),
                    youtube = youtube, socialTarget = profile.socialTarget(days, d),
                    newRules = Rules.on(d), goalBestBefore = goalBest,
                )
                val lines = scoreDay(m, ctx, profile)
                vitalDays += Vitals.DayInput(d, m, youtube)
                val byKey = lines.associateBy { it.key }
                if (("per" to 1) in active) {
                    byKey["social"]?.let { it.xp = maxOf(0, it.xp) }
                    byKey["youtube"]?.let { it.xp = it.max }
                    buffs += Buff("Unrestricted Media Pass", "Social media and YouTube can't cost XP today", 0)
                }

                val base = maxOf(0, lines.sumOf { it.xp })
                val rested = (m["sleep.total_minutes"] ?: 0.0) >= WELL_RESTED_MINUTES
                val passUsed = listOf("con" to 1, "con" to 2).firstOrNull { it in active }?.let { Perks.PERKS.getValue(it).token }
                // The buff adds to the character's XP only; each stat keeps the XP it earned itself.
                val bonus = if (rested || passUsed != null) pyRound(base * WELL_RESTED_BONUS) else 0
                if (bonus != 0) {
                    buffs += Buff("Well-Rested",
                        if (passUsed != null && !rested) "$passUsed: +10% XP today" else "7.5 h+ sleep: +10% XP today", bonus)
                }
                var xp = base + bonus
                // A chosen social media cut: stay under that lower target for a matching XP bonus.
                val cut = profile.socialCut ?: 0
                val social = m["screen.social_media_minutes"] ?: 0.0
                if (cut > 0 && "screen.total_minutes" in m && social < ctx.socialTarget) {
                    val extra = pyRound(base * cut / 100.0)
                    buffs += Buff("Clear Mind", "Social media under your target (${f0(ctx.socialTarget)} min, $cut% cut): +$cut% XP", extra)
                    xp += extra
                }
                extraBuff?.invoke(d, lines)?.forEach {
                    buffs += it
                    xp += it.xp
                }
                if (("per" to 4) in active || claims["per" to 4] == yesterday) {
                    val floor = pyRound(avg(history.takeLast(14).map { it.xp.toDouble() }) ?: 0.0)
                    if (floor > xp) {
                        buffs += Buff("Digital Detox Retreat", "Scored at your 14-day average", floor - xp)
                        xp = floor
                    }
                }
                val synced = "screen.total_minutes" in m
                history += HistoryDay(d, xp, bonus != 0,
                    synced && (m["screen.social_media_minutes"] ?: 0.0) < ctx.socialTarget, (m["github.commits"] ?: 0.0) > 0)
                for (line in lines) {
                    // A stat's XP never drops below 0, so a bad social media day can't undo levels.
                    statXp[line.key] = maxOf(0.0, (statXp[line.key] ?: 0.0) + line.xp)
                }
                lineHistory += lines.map { it.copy() }
                if (d == day) {
                    todayLines = lines
                    todayBuffs = buffs
                }
            }
            m[goalMetric]?.takeIf { it > 0 }?.let { goalBest = maxOf(goalBest ?: it, it) }
            m["health.resting_heart_rate"]?.let { rhrSeen += it }
            m["health.hrv_rmssd"]?.let { hrvSeen += it }
            d = d.plusDays(1)
        }

        val total = history.sumOf { it.xp }
        val vitalBars = vitalsRun(vitalDays, todayElapsed(day, now))
        val stats = sheets(statXp, profile)
        val groups = groupSheets(stats, claims.mapValues { it.value.toString() })
        val top = groups.maxWithOrNull(compareBy<GroupSheet>({ it.tier }, { it.level }))!!
        val recent = avg(history.takeLast(14).map { it.xp.toDouble() })
        val remaining = maxOf(0, XP_TO_MAX - total)
        val daysLeft = when {
            remaining == 0 -> 0
            recent != null && recent != 0.0 -> pyRound(remaining / recent)
            else -> null
        }
        return State(
            date = day, level = levelFor(total.toDouble()), totalXp = total, dayNumber = history.size,
            characterClass = if (Rules.on(day)) recentClass(lineHistory.takeLast(CLASS_DAYS)) else characterClass(stats), title = top.title,
            todayXp = history.lastOrNull()?.xp ?: 0, dailyMax = dailyMax(profile), buffs = todayBuffs, lines = todayLines,
            avgDailyXp14d = recent?.let { pyRound(it) }, daysToMaxLevel = daysLeft,
            streaks = streaks(history).map {
                if (it.key == "social_ok" && profile.socialCut != null) it.copy(label = "social under target") else it
            }, vitals = vitalBars, stats = stats, groups = groups,
            history = history.takeLast(30), profile = profile,
        )
    }
}
