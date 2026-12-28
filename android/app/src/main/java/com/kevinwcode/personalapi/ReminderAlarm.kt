package com.kevinwcode.personalapi

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.os.Handler
import android.os.Looper
import android.text.SpannableString
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.view.View
import android.widget.RemoteViews
import android.widget.Toast
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * Sets the alarm for the next reminder slot ([Reminders.next]) and, when it goes off, posts the reminder
 * [Reminders.decide] picks from today's data. The alarm is inexact (a 10 minute window), so it needs no special
 * permission and lets Android batch it with other wake-ups. Rescheduled after each slot, on boot, when the app opens,
 * after each sync and when the settings change.
 */
object ReminderAlarm {
    private const val CHANNEL = "reminders"
    private const val NOTIFICATION_ID = 4100
    /** Warnings have their own ids, so a social media warning never replaces a log reminder (or the reverse). */
    private const val SOCIAL_WARNING_ID = 4101
    private const val WATER_WARNING_ID = 4102
    const val ACTION_FIRE = "com.kevinwcode.personalapi.reminder.FIRE"
    const val ACTION_LOG = "com.kevinwcode.personalapi.reminder.LOG"
    const val EXTRA_SLOT = "slot"
    const val EXTRA_WHAT = "what"
    const val EXTRA_MEAL = "meal"
    const val EXTRA_TIER = "tier"
    /** For [DashboardActivity]: the page to open ("quests:dinner"), set on a reminder's tap. */
    const val EXTRA_OPEN = "open"

    private fun prefs(context: Context) = context.getSharedPreferences("reminders", Context.MODE_PRIVATE)

    fun config(context: Context): Reminders.Config = Reminders.Config.decode(prefs(context).getString("config", null)) ?: Reminders.Config()

    fun saveConfig(context: Context, c: Reminders.Config) {
        prefs(context).edit().putString("config", c.encode()).apply()
        schedule(context)
    }

    fun history(context: Context): Reminders.History {
        val p = prefs(context)
        fun time(key: String) = p.getString(key, null)?.let { runCatching { LocalDateTime.parse(it) }.getOrNull() }
        return Reminders.History(p.getInt("ignored", 0), time("last_sent"), time("last_active"))
    }

    /**
     * The person used the app, a widget or a reminder: back-off resets, no reminder for the next 30 minutes, and a
     * showing reminder goes away (it may be about what they just logged). Starts the schedule again after a pause.
     */
    fun markActive(context: Context) {
        prefs(context).edit().putInt("ignored", 0).putString("last_active", LocalDateTime.now().toString()).apply()
        NotificationManagerCompat.from(context).cancel(NOTIFICATION_ID)
        NotificationManagerCompat.from(context).cancel(WATER_WARNING_ID)
        schedule(context)
    }

    fun schedule(context: Context) {
        val alarms = context.getSystemService(AlarmManager::class.java) ?: return
        val pi = PendingIntent.getBroadcast(
            context, 0, Intent(context, ReminderReceiver::class.java).setAction(ACTION_FIRE),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        alarms.cancel(pi)
        val next = Reminders.next(config(context), history(context), LocalDateTime.now()) ?: return
        // The slot rides along in the intent, so a late alarm still knows which slot it was for.
        val fire = PendingIntent.getBroadcast(
            context, 0,
            Intent(context, ReminderReceiver::class.java).setAction(ACTION_FIRE).putExtra(EXTRA_SLOT, next.second.kind.name),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val at = next.first.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        alarms.setWindow(AlarmManager.RTC_WAKEUP, at, 10 * 60 * 1000L, fire)
    }

    /** "19:00 dinner" for the Settings tab, or null when nothing is planned. */
    fun nextText(context: Context): String? {
        val (at, slot) = Reminders.next(config(context), history(context), LocalDateTime.now()) ?: return null
        val day = if (at.toLocalDate() == LocalDate.now()) "" else "tomorrow "
        return "$day${at.toLocalTime()} ${slot.kind.name.lowercase()}"
    }

    /** Today so far, from the phone's own data, like the widgets read it. */
    fun today(context: Context): Reminders.Today {
        val data = DashboardActivity.StoreData(context)
        val today = LocalDate.now()
        val day = data.days()[today] ?: emptyMap()
        val character = runCatching {
            PhoneApi(data).handle("GET", "/game-b", null).takeIf { it.status == 200 }?.body?.let { WidgetCards.character(it) }
        }.getOrNull()
        val left = character?.quests?.count { !it.done } ?: 0
        return Reminders.Today(
            meals = data.meals(today).map { it.second.meal }.toSet(),
            waterMl = day["water.ml"] ?: 0.0,
            waterTargetL = data.profile().waterTarget,
            readingMin = day["reading.minutes"] ?: 0.0,
            journal = day["journal.entries"] ?: 0.0,
            wrapUp = character?.let { c -> c.xpToday.substringBefore(" /") + " XP today · " + if (left == 1) "1 quest left" else "$left quests left" },
            questsLeft = left,
        )
    }

    /** A slot's alarm went off: post its reminder if there's something to ask, then set the next alarm. */
    fun fire(context: Context, slotName: String?) {
        try {
            val c = config(context)
            val h = history(context)
            val now = LocalDateTime.now()
            val kind = slotName?.let { n -> Reminders.SlotKind.entries.firstOrNull { it.name == n } } ?: return
            if (!Reminders.shouldSend(c, h, now)) return
            if (!NotificationManagerCompat.from(context).areNotificationsEnabled()) return
            val slot = Reminders.Slot(now.toLocalTime(), kind)
            val r = Reminders.decide(slot, today(context), c, now.toLocalTime()) ?: return
            // The last reminder went unanswered if nothing was used since it was sent.
            val ignored = if (h.lastSent != null && (h.lastActive == null || h.lastActive < h.lastSent)) h.ignoredInARow + 1 else h.ignoredInARow
            prefs(context).edit().putInt("ignored", ignored).putString("last_sent", now.toString()).apply()
            post(context, NOTIFICATION_ID, r.title, r.text, r.ask, r.page)
        } finally {
            schedule(context)
        }
    }

    /**
     * After each sync: social media past 60/85/99% of today's target, or no water by midday. Each warning at most once
     * a day; see [Reminders.warnings]. The text names the title the person is working towards in that stat group.
     */
    fun checkWarnings(context: Context) {
        val c = config(context)
        if (!c.warnings || c.frequency == Reminders.Frequency.OFF) return
        if (!NotificationManagerCompat.from(context).areNotificationsEnabled()) return
        val p = prefs(context)
        val today = LocalDate.now()
        val sent = if (p.getString("warn_day", null) == today.toString()) p.getStringSet("warn_sent", emptySet())!!.toSet() else emptySet()
        val data = DashboardActivity.StoreData(context)
        val days = data.days()
        val day = days[today] ?: emptyMap()
        val profile = data.profile()
        val game = runCatching { PhoneApi(data).handle("GET", "/game-b", null).takeIf { it.status == 200 }?.body }.getOrNull()
        val (list, done) = Reminders.warnings(
            c, history(context), LocalDateTime.now(),
            socialMin = day["screen.social_media_minutes"] ?: 0.0,
            socialTarget = profile.socialTarget(days, today),
            waterMl = day["water.ml"] ?: 0.0,
            sent = sent,
            focusGoal = Reminders.goal(game, "per"),
            vitalityGoal = Reminders.goal(game, "con"),
        )
        if (done != sent) p.edit().putString("warn_day", today.toString()).putStringSet("warn_sent", done).apply()
        for (w in list) post(context, if (w.ask == null) SOCIAL_WARNING_ID else WATER_WARNING_ID, w.title, w.text, w.ask, w.page, w.pause)
    }

    private val TIER_COLOURS = mapOf("Green" to "#3FB46B", "Amber" to "#E0A030", "Red" to "#E0533A", "Protein-rich" to "#7FA2FF")

    /** A notification button. [open] set: it opens the app at that page instead of logging (the journal needs words). */
    private class Button(val label: CharSequence, val extras: Map<String, String>, val open: String? = null)

    private fun buttons(item: Reminders.Item): List<Button> = when {
        item.isMeal -> Food.QUALITIES.map { tier ->
            val name = if (tier == "Protein-rich") "Protein" else tier
            val text = SpannableString("● $name")
            text.setSpan(ForegroundColorSpan(Color.parseColor(TIER_COLOURS.getValue(tier))), 0, 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            Button(text, mapOf(EXTRA_WHAT to "meal", EXTRA_MEAL to item.title, EXTRA_TIER to tier))
        }
        item == Reminders.Item.WATER -> listOf(Button("+250 ml", mapOf(EXTRA_WHAT to "water250")), Button("+500 ml", mapOf(EXTRA_WHAT to "water500")))
        // Hand-added reading counts up to Rules.HAND_READING_MINUTES for XP; the timer in the app counts it all.
        item == Reminders.Item.READING -> listOf(Button("+15 min", mapOf(EXTRA_WHAT to "read15")), Button("Open timer", emptyMap(), "quests:reading"))
        else -> listOf(Button("Write entry", emptyMap(), "quests:journal"))
    }

    private fun post(context: Context, id: Int, title: String, text: String, ask: Reminders.Item?, page: String, pause: Boolean = false) {
        val nm = context.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL, "Log reminders", NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = "Reminders to log what you haven't yet, at the times you chose"
            },
        )
        val open = Intent(context, DashboardActivity::class.java).putExtra(EXTRA_OPEN, page)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        val tap = PendingIntent.getActivity(context, id, open, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val b = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(android.R.drawable.ic_popup_reminder)
            .setContentTitle(title)
            .setContentText(text)
            .setContentIntent(tap)
            .setAutoCancel(true)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setOnlyAlertOnce(true)
        if (pause) {
            // The 100% pause: a conscious choice instead of a hard block. Either button just closes it, with a word back.
            fun choice(what: String, code: Int) = PendingIntent.getBroadcast(
                context, id * 10 + code, Intent(context, ReminderReceiver::class.java).setAction(ACTION_LOG).putExtra(EXTRA_WHAT, what),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            b.addAction(0, "I'm done for today", choice("social_done", 1))
            b.addAction(0, "Continue anyway", choice("social_continue", 2))
            b.setPriority(NotificationCompat.PRIORITY_HIGH)
        }
        ask?.let { item ->
            val list = buttons(item)
            val views = RemoteViews(context.packageName, R.layout.notif_buttons)
            views.setTextViewText(R.id.title, title)
            views.setTextViewText(R.id.text, text)
            val ids = listOf(R.id.c0, R.id.c1, R.id.c2, R.id.c3)
            ids.forEachIndexed { i, viewId ->
                val button = list.getOrNull(i)
                if (button == null) {
                    views.setViewVisibility(viewId, View.GONE)
                } else {
                    views.setTextViewText(viewId, button.label)
                    val pending = if (button.open != null) {
                        val go = Intent(context, DashboardActivity::class.java).putExtra(EXTRA_OPEN, button.open)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                        PendingIntent.getActivity(context, id * 10 + i, go, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
                    } else {
                        val intent = Intent(context, ReminderReceiver::class.java).setAction(ACTION_LOG)
                        button.extras.forEach { (k, v) -> intent.putExtra(k, v) }
                        PendingIntent.getBroadcast(context, id * 10 + i, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
                    }
                    views.setOnClickPendingIntent(viewId, pending)
                }
            }
            b.setStyle(NotificationCompat.DecoratedCustomViewStyle()).setCustomBigContentView(views)
        }
        NotificationManagerCompat.from(context).notify(id, b.build())
    }

    /** A button on a reminder: log it like the app's own buttons do. */
    fun log(context: Context, intent: Intent) {
        val data = DashboardActivity.StoreData(context)
        val today = LocalDate.now()
        val note = when (intent.getStringExtra(EXTRA_WHAT)) {
            "meal" -> {
                val meal = intent.getStringExtra(EXTRA_MEAL) ?: return
                val tier = intent.getStringExtra(EXTRA_TIER) ?: return
                val store = LocalStore.get(context)
                when (val pick = WidgetCards.pick(meal, tier, store.meals(today)) ?: return) {
                    is WidgetCards.Pick.Add -> store.addMeals(listOf(pick.preset.toMeal(today)))
                    is WidgetCards.Pick.Change -> {
                        store.removeMeal(pick.removeId)
                        store.addMeals(listOf(pick.preset.toMeal(today)))
                    }
                    // Already logged as that: leave it (a notification button never undoes).
                    is WidgetCards.Pick.Undo -> Unit
                }
                "Logged ${tier.lowercase()} $meal"
            }
            "water250" -> { data.log(today, listOf(ManualLog.Entry("water.ml", 250.0, "ml"))); "Added 250 ml water" }
            "water500" -> { data.log(today, listOf(ManualLog.Entry("water.ml", 500.0, "ml"))); "Added 500 ml water" }
            "read15" -> { data.log(today, listOf(ManualLog.Entry("reading.minutes", 15.0, "minutes"))); "Added 15 min of reading" }
            // Old notifications still on screen from before the update.
            "read30", "read60" -> { data.log(today, listOf(ManualLog.Entry("reading.minutes", 15.0, "minutes"))); "Added 15 min of reading (time longer reads in the app)" }
            "social_done", "social_continue" -> {
                NotificationManagerCompat.from(context).cancel(SOCIAL_WARNING_ID)
                val note = if (intent.getStringExtra(EXTRA_WHAT) == "social_done") "Nice. The rest of today is yours" else "Okay, your call. No more nudges for a while"
                Handler(Looper.getMainLooper()).post { Toast.makeText(context, note, Toast.LENGTH_SHORT).show() }
                return
            }
            else -> return
        }
        markActive(context)
        Handler(Looper.getMainLooper()).post { Toast.makeText(context, note, Toast.LENGTH_SHORT).show() }
        Widgets.drawAll(context)
        HomeWidget.refreshFromPhone(context)
        DashboardActivity.syncSoon(context)
    }
}

/** The reminder alarm and a reminder's buttons. Not exported: only this app's own alarms and notifications reach it. */
class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext
        val pending = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                when (intent.action) {
                    ReminderAlarm.ACTION_FIRE -> ReminderAlarm.fire(app, intent.getStringExtra(ReminderAlarm.EXTRA_SLOT))
                    ReminderAlarm.ACTION_LOG -> ReminderAlarm.log(app, intent)
                }
            } finally {
                pending.finish()
            }
        }
    }
}

/** Boot, an app update and clock or time zone changes clear or move alarms, so the next one is set again. */
class ReminderBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED, Intent.ACTION_TIME_CHANGED,
            Intent.ACTION_TIMEZONE_CHANGED -> ReminderAlarm.schedule(context.applicationContext)
        }
    }
}
