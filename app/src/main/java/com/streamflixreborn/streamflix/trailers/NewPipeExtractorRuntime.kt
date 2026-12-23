package com.streamflixreborn.streamflix.trailers

import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.downloader.Downloader
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Single integration boundary for NewPipe Extractor.
 *
 * LAB214 only installs and exposes the extractor runtime. Source selection and
 * stream extraction are deliberately added later, after each source is checked
 * for authorization and playback compatibility with Media3/ExoPlayer.
 */
internal object NewPipeExtractorRuntime {
    private val initialized = AtomicBoolean(false)

    val isBundled: Boolean
        get() = NewPipe::class.java.name == "org.schabi.newpipe.extractor.NewPipe"

    @Synchronized
    fun initialize(downloader: Downloader) {
        if (!initialized.get()) {
            NewPipe.init(downloader)
            initialized.set(true)
        }
    }

    val isInitialized: Boolean
        get() = initialized.get()
}
