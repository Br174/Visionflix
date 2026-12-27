package com.streamflixreborn.streamflix.fragments.search

import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.CancellationException
import org.junit.Assert.*
import org.junit.Test

class AuthorizedItalianMovieRouteTest {
    private val sources = listOf(
        AuthorizedItalianMovieRoute.Catalogue("licensed-it-a", "it", true, true),
        AuthorizedItalianMovieRoute.Catalogue("licensed-it-b", "it", true, true),
        AuthorizedItalianMovieRoute.Catalogue("foreign", "fr", true, true),
        AuthorizedItalianMovieRoute.Catalogue("unverified-it", "it", true, false),
        AuthorizedItalianMovieRoute.Catalogue("live-it", "it", false, true),
        AuthorizedItalianMovieRoute.Catalogue("metadata-it", "it", true, true, metadataOnly = true),
        AuthorizedItalianMovieRoute.Catalogue("other-category", "it-IT", true, true),
    )
    @Test fun tmdbItalyOnlySearchesAuthorizedOnDemandEntriesInTheItalianCategory() = runBlocking {
        val searched = mutableListOf<String>()
        val r = AuthorizedItalianMovieRoute.find(sources, AuthorizedItalianMovieRoute.Scope.TMDB_ITALY,
            "metadata-it", "it") { s ->
            searched += s.id
            if (s.id == "licensed-it-b") "authorized-film-fixture" else null
        }
        assertEquals(listOf("licensed-it-a", "licensed-it-b"), searched)
        assertEquals(AuthorizedItalianMovieRoute.ResultKind.MATCH, r.kind)
        assertEquals("licensed-it-b", r.sourceId)
        assertEquals("authorized-film-fixture", r.item)
    }
    @Test fun selectedOnlyDoesNotSearchOtherCataloguesAutomatically() = runBlocking {
        val searched = mutableListOf<String>()
        val r = AuthorizedItalianMovieRoute.find<String>(sources, AuthorizedItalianMovieRoute.Scope.SELECTED_ONLY,
            "licensed-it-a", "it") { s -> searched += s.id; null }
        assertEquals(listOf("licensed-it-a"), searched)
        assertEquals(AuthorizedItalianMovieRoute.ResultKind.NO_MATCH, r.kind)
    }
    @Test fun explicitFallbackSearchesOtherAuthorizedItalianCataloguesOnly() = runBlocking {
        val searched = mutableListOf<String>()
        val r = AuthorizedItalianMovieRoute.find<String>(sources, AuthorizedItalianMovieRoute.Scope.OTHER_ITALIAN_EXPLICIT,
            "licensed-it-a", "it") { s -> searched += s.id; null }
        assertEquals(listOf("licensed-it-b"), searched)
        assertEquals(AuthorizedItalianMovieRoute.ResultKind.NO_MATCH, r.kind)
    }
    @Test fun nonItalianOriginDoesNotSearchAnything() = runBlocking {
        val r = AuthorizedItalianMovieRoute.find<String>(sources, AuthorizedItalianMovieRoute.Scope.TMDB_ITALY,
            "tmdb-fr", "fr") { fail("Unexpected catalogue request for a foreign origin"); null }
        assertEquals(AuthorizedItalianMovieRoute.ResultKind.NO_AUTHORIZED_CATALOGUE, r.kind)
    }
    @Test fun noEligibleCatalogueDoesNotImplyTheFilmIsAbsent() = runBlocking {
        val r = AuthorizedItalianMovieRoute.find<String>(sources.filterNot { it.id.startsWith("licensed-it") },
            AuthorizedItalianMovieRoute.Scope.TMDB_ITALY, "metadata-it", "it") {
            fail("A noneligible catalogue must never be called"); null
        }
        assertEquals(AuthorizedItalianMovieRoute.ResultKind.NO_AUTHORIZED_CATALOGUE, r.kind)
    }
    @Test fun catalogueErrorIsNotReportedAsNoMatch() = runBlocking {
        val tried = mutableListOf<String>()
        val r = AuthorizedItalianMovieRoute.find<String>(sources, AuthorizedItalianMovieRoute.Scope.TMDB_ITALY,
            "metadata-it", "it") {
            tried += it.id
            if (it.id == "licensed-it-a") throw IllegalStateException("Temporary failure")
            null
        }
        assertEquals(listOf("licensed-it-a", "licensed-it-b"), tried)
        assertEquals(AuthorizedItalianMovieRoute.ResultKind.INCOMPLETE, r.kind)
    }
    @Test fun cancellationIsNeverConvertedIntoNoMatch() = runBlocking {
        try {
            AuthorizedItalianMovieRoute.find<String>(sources, AuthorizedItalianMovieRoute.Scope.TMDB_ITALY,
                "metadata-it", "it") { throw CancellationException("stop") }
            fail("Cancellation must propagate")
        } catch (_: CancellationException) {}
    }
}
