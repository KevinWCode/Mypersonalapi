package com.kevinwcode.personalapi

import java.time.LocalDate

/**
 * The 1.0 rule changes from the Dec 28 playtest, and the day they start. Every day is scored again from the stored
 * data each time, so the new XP rules only apply from [SINCE]: earlier days keep the XP, Prime days and class they had.
 *
 *  - Study and reading: minutes from the Start/Stop timer count in full. Minutes added by hand count for up to
 *    [HAND_STUDY_MINUTES] of study and [HAND_READING_MINUTES] of reading a day (the timer logs both
 *    "study.minutes" and "study.timed_minutes", so hand-added minutes are the difference).
 *  - Journal: an entry counts once the day has [JOURNAL_WORDS]+ words written in the app, a second one at
 *    [JOURNAL_WORDS_SECOND]+.
 *  - Something to improve: 50 XP only on a day that beats every earlier best (the first one logged counts).
 *  - Context tags ("tag.drinks", "tag.ill", "tag.night_shift", "tag.broken_night"): set for a day with one tap. They
 *    change the bars and the day's badge, never XP.
 */
object Rules {
    val SINCE: LocalDate = LocalDate.of(2026, 12, 29)

    fun on(day: LocalDate) = day >= SINCE

    const val HAND_STUDY_MINUTES = 30.0
    const val HAND_READING_MINUTES = 15.0
    const val JOURNAL_WORDS = 10.0
    const val JOURNAL_WORDS_SECOND = 30.0

    val TAGS = listOf("drinks", "ill", "night_shift", "broken_night")

    fun tag(m: Map<String, Double>, name: String) = (m["tag.$name"] ?: 0.0) > 0

    /** Minutes of study or reading that count: all timed minutes, plus hand-added ones up to [handCap]. */
    fun countedMinutes(m: Map<String, Double>, kind: String, handCap: Double): Double {
        val total = m["$kind.minutes"] ?: 0.0
        val timed = (m["$kind.timed_minutes"] ?: 0.0).coerceIn(0.0, total)
        return minOf(total, timed + minOf(handCap, total - timed))
    }

    fun studyMinutes(m: Map<String, Double>) = countedMinutes(m, "study", HAND_STUDY_MINUTES)
    fun readingMinutes(m: Map<String, Double>) = countedMinutes(m, "reading", HAND_READING_MINUTES)

    /** Journal entries that count toward XP: the first needs [JOURNAL_WORDS] words that day, the second [JOURNAL_WORDS_SECOND]. */
    fun journalEntries(m: Map<String, Double>): Int {
        val entries = (m["journal.entries"] ?: 0.0).toInt()
        val words = m["journal.words"] ?: 0.0
        return when {
            entries >= 2 && words >= JOURNAL_WORDS_SECOND -> 2
            entries >= 1 && words >= JOURNAL_WORDS -> 1
            else -> 0
        }
    }
}
