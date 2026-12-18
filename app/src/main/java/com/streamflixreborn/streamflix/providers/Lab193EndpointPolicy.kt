package com.streamflixreborn.streamflix.providers

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeoutOrNull

internal object Lab193EndpointPolicy {
    fun hasAltadefinizioneCards(page: org.jsoup.nodes.Document): Boolean =
        page.select(Lab195Catalogue.CARDS).any { it.attr("href").isNotBlank() && it.attr("data-title").isNotBlank() } ||
        page.select("#dle-content .boxgrid.caption").any { el ->
            val anchor = el.selectFirst(".cover.boxcaption h2 a, h3 a, .boxcaption h2 a")
            anchor != null && anchor.text().isNotBlank() && anchor.attr("href").isNotBlank()
        }

    fun candidates(remote: List<String>, current: String?, previous: String?, original: String): List<String> =
        (remote + listOfNotNull(current, previous, original))
            .map { it.trim().trimEnd('/') }.filter { it.isNotBlank() }.distinct()

    suspend fun firstWorking(urls: List<String>, check: suspend (String) -> String?): String? {
        for (url in urls) {
            val result = try {
                withTimeoutOrNull(9_000L) { check(url) }
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Exception) {
                null
            }
            if (!result.isNullOrBlank()) return result
        }
        return null
    }

    fun canRestore(verified: String?, expectedManual: String?, actualManual: String?,
                   expectedSelection: String?, actualSelection: String?): Boolean =
        !verified.isNullOrBlank() && expectedManual == actualManual && expectedSelection == actualSelection
}
