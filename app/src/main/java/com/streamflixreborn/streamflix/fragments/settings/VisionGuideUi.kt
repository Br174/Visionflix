package com.streamflixreborn.streamflix.fragments.settings

import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import com.streamflixreborn.streamflix.R
import com.streamflixreborn.streamflix.utils.LocalXmlTvGuide
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.DateFormat

internal object VisionGuideUi {
    private const val PREFS = "vision_local_guide"
    private const val URI_KEY = "local_document"

    fun choose(fragment: Fragment, onImport: () -> Unit) {
        val ctx = fragment.requireContext()
        val previous = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(URI_KEY, null)
        if (previous == null) { onImport(); return }
        AlertDialog.Builder(ctx).setTitle(R.string.vision_guide_title)
            .setItems(arrayOf(ctx.getString(R.string.vision_guide_open), ctx.getString(R.string.vision_guide_import))) { _, index ->
                if (index == 0) open(fragment, Uri.parse(previous), remember = false)
                else onImport()
            }.setNegativeButton(android.R.string.cancel, null).show()
    }

    fun open(fragment: Fragment, uri: Uri, remember: Boolean) {
        if (uri.scheme != "content") {
            Toast.makeText(fragment.requireContext(), R.string.vision_guide_error, Toast.LENGTH_LONG).show()
            return
        }
        val ctx = fragment.requireContext().applicationContext
        fragment.viewLifecycleOwner.lifecycleScope.launch {
            val result = try {
                withContext(Dispatchers.IO) {
                    val stream = ctx.contentResolver.openInputStream(uri) ?: error("File non leggibile")
                    val rows = LocalXmlTvGuide.parse(stream)
                    if (remember) {
                        runCatching {
                            ctx.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(URI_KEY, uri.toString()).apply()
                        }
                    }
                    LocalXmlTvGuide.visibleAt(rows, System.currentTimeMillis())
                }
            } catch (e: CancellationException) { throw e }
              catch (_: Exception) { null }
            if (!fragment.isAdded) return@launch
            if (result == null) {
                Toast.makeText(fragment.requireContext(), R.string.vision_guide_error, Toast.LENGTH_LONG).show()
                return@launch
            }
            val dialog = AlertDialog.Builder(fragment.requireContext()).setTitle(R.string.vision_guide_title)
            if (result.isEmpty()) dialog.setMessage(R.string.vision_guide_empty)
            else {
                val format = DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT)
                val display = result.map { row ->
                    "${format.format(java.util.Date(row.start))}  •  ${row.channel}\n${row.title}"
                }.toTypedArray()
                dialog.setItems(display, null)
            }
            dialog.setPositiveButton(android.R.string.ok, null).show()
        }
    }
}
