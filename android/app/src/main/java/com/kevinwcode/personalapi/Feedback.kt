package com.kevinwcode.personalapi

/** The details the Feedback button adds under a tester's message, so Kevin knows which app and phone it came from. */
object Feedback {
    const val SCREENSHOT_AUTHORITY_SUFFIX = ".files"

    /**
     * Where the Feedback button's email goes. Placeholder: left blank for now, so the tester's email app opens with
     * an empty "To". Put Kevin's feedback address here when there is one.
     */
    const val EMAIL = ""

    fun details(appVersion: String?, manufacturer: String?, model: String?, androidRelease: String?, sdk: Int): String {
        val maker = manufacturer?.trim().orEmpty().replaceFirstChar { it.uppercase() }
        val name = model?.trim().orEmpty()
        val phone = when {
            name.isEmpty() -> maker
            maker.isEmpty() || name.startsWith(maker, ignoreCase = true) -> name
            else -> "$maker $name"
        }.ifEmpty { "unknown" }
        val android = androidRelease?.trim().orEmpty().ifEmpty { "?" }
        return "App: ${appVersion?.ifBlank { null } ?: "unknown"} · Phone: $phone · Android $android (API $sdk)"
    }
}
