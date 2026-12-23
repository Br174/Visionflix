package com.streamflixreborn.streamflix.fragments.settings.about

import android.os.Bundle
import androidx.leanback.preference.LeanbackPreferenceFragmentCompat
import androidx.preference.Preference
import com.streamflixreborn.streamflix.BuildConfig
import com.streamflixreborn.streamflix.R

class SettingsAboutTvFragment : LeanbackPreferenceFragmentCompat() {

    override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) {
        setPreferencesFromResource(R.xml.settings_about_tv, rootKey)

        displaySettingsAbout()
        val crash = com.streamflixreborn.streamflix.utils.TvCrashDiagnostics.lastCrash(requireContext())
        preferenceScreen.addPreference(Preference(requireContext()).apply {
            key = "p_vision_tv_last_crash"
            title = "Diagnostica ultimo crash"
            summary = if (crash == null) "Nessun crash registrato da questa versione" else "Seleziona per vedere i dettagli tecnici"
            setOnPreferenceClickListener {
                android.app.AlertDialog.Builder(requireContext())
                    .setTitle("Diagnostica ultimo crash")
                    .setMessage(crash ?: "Nessun crash registrato da questa versione")
                    .setPositiveButton("OK", null)
                    .show()
                true
            }
        })
        findPreference<Preference>("p_vision_updates")?.let { pref ->
            VisionUpdates.bind(requireContext(), pref) { isAdded }
        }
    }

    private fun displaySettingsAbout() {
        findPreference<Preference>("p_settings_about_version")?.apply {
            summary = getString(R.string.settings_about_version_name, BuildConfig.VERSION_NAME)
        }

    }
}