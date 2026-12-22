package com.streamflixreborn.streamflix.fragments.settings.about

import android.content.Context
import android.os.Handler
import android.os.Looper
import androidx.preference.Preference
import com.streamflixreborn.streamflix.R
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

/**
 * Metadata-only notice. No source download, code execution or package installation.
 * The reference is informational, not an assertion that upstream changes are approved.
 */
internal object VisionUpdates {
    private const val REVIEWED_REFERENCE_SHA = "efcbfe5a6a1f9c3bbd87df21fd89553be37e2896"
    private const val CHECK_INTERVAL_MS = 6L * 60L * 60L * 1000L
    private val worker = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private val shaPattern = Regex("^[a-f0-9]{40}$")

    fun bind(context: Context, pref: Preference, isActive: () -> Boolean) {
        val app = context.applicationContext
        val cache = app.getSharedPreferences("vision_update_metadata", Context.MODE_PRIVATE)
        val cached = cache.getString("last_seen", null)?.takeIf { shaPattern.matches(it) }
        fun display(sha: String) {
            val label = if (sha == REVIEWED_REFERENCE_SHA) R.string.vision_updates_same else R.string.vision_updates_changed
            pref.summary = app.getString(label, sha.take(8))
        }
        if (cached != null) display(cached) else pref.setSummary(R.string.vision_updates_unknown)

        fun check(force: Boolean) {
            val age = System.currentTimeMillis() - cache.getLong("last_check", 0L)
            if (!force && cached != null && age in 0 until CHECK_INTERVAL_MS) return
            pref.isEnabled = false
            pref.setSummary(R.string.vision_updates_checking)
            worker.execute {
                val sha = runCatching { fetchReference() }.getOrNull()
                if (sha != null) {
                    cache.edit().putString("last_seen", sha)
                        .putLong("last_check", System.currentTimeMillis()).apply()
                }
                main.post {
                    if (isActive()) {
                        pref.isEnabled = true
                        if (sha != null) display(sha)
                        else {
                            val last = cache.getString("last_seen", null)?.takeIf { shaPattern.matches(it) }
                            if (last == null) pref.setSummary(R.string.vision_updates_error)
                            else pref.summary = app.getString(R.string.vision_updates_cached, last.take(8))
                        }
                    }
                }
            }
        }
        pref.setOnPreferenceClickListener { check(true); true }
        check(false)
    }

    fun refresh(context: Context): Boolean {
        val sha = runCatching { fetchReference() }.getOrNull() ?: return false
        context.applicationContext.getSharedPreferences("vision_update_metadata", Context.MODE_PRIVATE)
            .edit().putString("last_seen", sha)
            .putLong("last_check", System.currentTimeMillis()).apply()
        return true
    }

    private fun fetchReference(): String {
        val connection = URL("https://api.github.com/repos/CineSearch/CineSearch/commits/main")
            .openConnection() as HttpURLConnection
        try {
            connection.requestMethod = "GET"
            connection.instanceFollowRedirects = false
            connection.connectTimeout = 5000
            connection.readTimeout = 5000
            connection.setRequestProperty("Accept", "application/vnd.github+json")
            connection.setRequestProperty("User-Agent", "VisionEvolution-UpdateMetadata")
            check(connection.responseCode == 200)
            // Bound response size; never use response instructions, download URLs or binaries.
            val body = connection.inputStream.bufferedReader(Charsets.UTF_8).use { reader ->
                val out = StringBuilder()
                val block = CharArray(2048)
                while (true) {
                    val count = reader.read(block)
                    if (count < 0) break
                    check(out.length + count <= 131072)
                    out.append(block, 0, count)
                }
                out.toString()
            }
            return JSONObject(body).getString("sha").also { check(shaPattern.matches(it)) }
        } finally {
            connection.disconnect()
        }
    }
}
