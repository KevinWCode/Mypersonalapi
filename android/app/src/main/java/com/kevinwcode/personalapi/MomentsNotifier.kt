package com.kevinwcode.personalapi

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import org.json.JSONObject
import java.time.LocalDate
import java.time.LocalDateTime

/**
 * Posts the [Moments] (morning card, Sunday recap) from the background sync, each at most once a day / week.
 * Its own on/off switch, separate from the log reminders: these are the good news, not nags.
 */
object MomentsNotifier {
    private const val CHANNEL = "moments"
    private const val MORNING_ID = 4200
    private const val RECAP_ID = 4201
    /** For the page: a tap on the recap opens its sheet. */
    const val OPEN_RECAP = "recap"

    private fun prefs(context: Context) = context.getSharedPreferences("moments", Context.MODE_PRIVATE)

    fun enabled(context: Context) = prefs(context).getBoolean("on", true)
    fun setEnabled(context: Context, on: Boolean) = prefs(context).edit().putBoolean("on", on).apply()

    private fun game(context: Context): JSONObject? = runCatching {
        PhoneApi(DashboardActivity.StoreData(context)).handle("GET", "/game-b", null).takeIf { it.status == 200 }?.body
    }.getOrNull()

    /** After each sync. */
    fun check(context: Context, now: LocalDateTime = LocalDateTime.now()) {
        if (!enabled(context) || !NotificationManagerCompat.from(context).areNotificationsEnabled()) return
        val p = prefs(context)
        val today = now.toLocalDate()
        if (p.getString("morning_on", null) != today.toString()) {
            val sleep = DashboardActivity.StoreData(context).days()[today]?.get("sleep.total_minutes")
            if (Moments.morningDue(now.toLocalTime(), (sleep ?: 0.0) > 0)) {
                val g = game(context) ?: return
                p.edit().putString("morning_on", today.toString()).apply()
                val c = Moments.morning(g, sleep)
                post(context, MORNING_ID, c.title, c.text, "today")
            }
        }
        if (p.getString("recap_on", null) != today.toString() && Moments.recapDue(today, now.toLocalTime())) {
            val g = game(context) ?: return
            val c = recap(context, g, today)
            p.edit().putString("recap_on", today.toString()).putString("recap_previous", p.getString("recap_snapshot", null))
                .putString("recap_snapshot", Moments.snapshot(g).encode()).apply()
            post(context, RECAP_ID, c.title, c.text, OPEN_RECAP)
        }
    }

    /** This week's recap, against what last week's recap saw (for the page's recap sheet too). */
    fun recap(context: Context, g: JSONObject, end: LocalDate): Moments.Card {
        val p = prefs(context)
        // On the Sunday itself, after it was sent, compare with the snapshot from the week before.
        val key = if (p.getString("recap_on", null) == end.toString()) "recap_previous" else "recap_snapshot"
        return Moments.recap(g, end, Moments.Snapshot.decode(p.getString(key, null)))
    }

    private fun post(context: Context, id: Int, title: String, text: String, page: String) {
        val nm = context.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL, "Morning card and Sunday recap", NotificationManager.IMPORTANCE_LOW).apply {
                description = "Your character each morning once sleep is in, and your week every Sunday evening"
            },
        )
        val open = Intent(context, DashboardActivity::class.java).putExtra(ReminderAlarm.EXTRA_OPEN, page)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        val tap = PendingIntent.getActivity(context, id, open, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val n = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(android.R.drawable.star_on)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(tap)
            .setAutoCancel(true)
            .build()
        NotificationManagerCompat.from(context).notify(id, n)
    }
}
