package com.encore.music.data

import android.content.Context

data class SupportLink(val label: String, val url: String)

/**
 * The occasional "support the developer" prompt. It never shows on the first days of use, at most
 * once every few weeks, and can be turned off from the prompt itself or in Settings.
 */
class Support(context: Context, private val library: Library) {
    private val prefs = context.getSharedPreferences("support", Context.MODE_PRIVATE)

    init {
        if (prefs.getLong(KEY_FIRST_OPEN, 0) == 0L) prefs.edit().putLong(KEY_FIRST_OPEN, System.currentTimeMillis()).apply()
    }

    /** Called once per app open. */
    fun recordOpen() {
        prefs.edit().putInt(KEY_OPENS, prefs.getInt(KEY_OPENS, 0) + 1).apply()
    }

    fun shouldPrompt(): Boolean {
        if (LINKS.isEmpty() || !library.settings.value.supportPrompts) return false
        val now = System.currentTimeMillis()
        return prefs.getInt(KEY_OPENS, 0) >= MIN_OPENS &&
            now - prefs.getLong(KEY_FIRST_OPEN, now) >= MIN_AGE_MS &&
            now - prefs.getLong(KEY_LAST_PROMPT, 0) >= REPEAT_MS
    }

    fun markPrompted() {
        prefs.edit().putLong(KEY_LAST_PROMPT, System.currentTimeMillis()).apply()
    }

    fun disablePrompts() = library.updateSettings { it.copy(supportPrompts = false) }

    companion object {
        /**
         * Where supporters can send money. Add your own pages here (Ko-fi, PayPal.me, Buy Me a Coffee,
         * GitHub Sponsors, Cash App…). While this list is empty the prompt and the Settings entry stay hidden.
         */
        val LINKS: List<SupportLink> = listOf(
            // SupportLink("Ko-fi", "https://ko-fi.com/your-name"),
            // SupportLink("PayPal", "https://paypal.me/your-name"),
        )

        private const val MIN_OPENS = 5
        private const val MIN_AGE_MS = 3L * 24 * 60 * 60 * 1000
        private const val REPEAT_MS = 30L * 24 * 60 * 60 * 1000
        private const val KEY_OPENS = "opens"
        private const val KEY_FIRST_OPEN = "firstOpen"
        private const val KEY_LAST_PROMPT = "lastPrompt"
    }
}
