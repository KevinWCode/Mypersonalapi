package com.kevinwcode.personalapi

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * The settings part of a backup (version 3), so a backup moves a person's whole set-up to another install, such as
 * from the test build to SpecMe: activities and targets, main health app, today's quick log, reminders, morning card
 * and recap, widget theme, and the page's own choices (theme, focus, Labs, first run done).
 *
 * Never included: the "keys" file (GitHub and Alpaca), the PC server's address and token, and per-install state
 * (game start, last sync), which the new install works out itself.
 */
object BackupPrefs {
    private val FILES = listOf("settings", "manual", "reminders", "moments", "widget")
    private val SKIP = setOf("token", "server_url", "server_enabled", "game_start", "last_sync")

    fun dump(context: Context, page: JSONObject?): JSONObject {
        val out = JSONObject()
        for (file in FILES) {
            val o = JSONObject()
            context.getSharedPreferences(file, Context.MODE_PRIVATE).all.forEach { (k, v) ->
                if (file == "settings" && k in SKIP) return@forEach
                encode(v)?.let { o.put(k, it) }
            }
            out.put(file, o)
        }
        if (page != null) out.put("page", page)
        return out
    }

    /** Writes the backup's settings over this install's. Returns the page's choices, for the page to store. */
    fun apply(context: Context, settings: JSONObject): JSONObject? {
        for (file in FILES) {
            val o = settings.optJSONObject(file) ?: continue
            val edit = context.getSharedPreferences(file, Context.MODE_PRIVATE).edit()
            o.keys().forEach { k ->
                if (file == "settings" && k in SKIP) return@forEach
                val v = o.optJSONObject(k) ?: return@forEach
                when {
                    v.has("b") -> edit.putBoolean(k, v.getBoolean("b"))
                    v.has("i") -> edit.putInt(k, v.getInt("i"))
                    v.has("l") -> edit.putLong(k, v.getLong("l"))
                    v.has("f") -> edit.putFloat(k, v.getDouble("f").toFloat())
                    v.has("s") -> edit.putString(k, v.getString("s"))
                    v.has("set") -> v.getJSONArray("set").let { a -> edit.putStringSet(k, (0 until a.length()).map(a::getString).toSet()) }
                }
            }
            edit.commit()
        }
        return settings.optJSONObject("page")
    }

    private fun encode(v: Any?): JSONObject? = when (v) {
        is Boolean -> JSONObject().put("b", v)
        is Int -> JSONObject().put("i", v)
        is Long -> JSONObject().put("l", v)
        is Float -> JSONObject().put("f", v.toDouble())
        is String -> JSONObject().put("s", v)
        is Set<*> -> JSONObject().put("set", JSONArray(v.map { it.toString() }))
        else -> null
    }
}
