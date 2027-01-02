package com.streamflixreborn.streamflix.fragments.movie

import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.fragment.app.Fragment
import androidx.navigation.fragment.findNavController
import com.streamflixreborn.streamflix.providers.Cb01Denied

internal fun Fragment.showCb01Details(error: Throwable, model: MovieViewModel): Boolean {
    if (error !is Cb01Denied) return false
    val previous = findNavController().previousBackStackEntry?.destination?.id
    val screen = previous?.let { runCatching { resources.getResourceEntryName(it) }.getOrNull() }
    val report = error.report(screen.orEmpty())
    val context = requireContext()
    val dialog = AlertDialog.Builder(context)
        .setTitle("Dettagli errore")
        .setMessage(report)
        .setNegativeButton("Chiudi", null)
        .setNeutralButton("Copia") { _, _ ->
            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            clipboard.setPrimaryClip(ClipData.newPlainText("CB01", report))
        }
    if (error.saved != null) {
        dialog.setPositiveButton("Apri scheda salvata") { _, _ -> model.showSavedCard(error) }
    }
    dialog.show()
    return true
}
