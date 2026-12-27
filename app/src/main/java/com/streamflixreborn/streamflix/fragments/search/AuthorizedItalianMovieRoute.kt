package com.streamflixreborn.streamflix.fragments.search

import kotlinx.coroutines.CancellationException

/** Internal routing contract for already integrated, rights-approved on-demand catalogues.
 * Authorization is supplied by the approved catalogue integration, never inferred from language. */
internal object AuthorizedItalianMovieRoute {
    data class Catalogue(val id: String, val category: String, val onDemand: Boolean, val playbackAuthorized: Boolean, val metadataOnly: Boolean = false)
    enum class Scope { TMDB_ITALY, SELECTED_ONLY, OTHER_ITALIAN_EXPLICIT }
    enum class ResultKind { MATCH, NO_MATCH, INCOMPLETE, NO_AUTHORIZED_CATALOGUE }
    data class Result<T>(val kind: ResultKind, val item: T? = null, val sourceId: String? = null)
    suspend fun <T> find(catalogues: List<Catalogue>, scope: Scope, originId: String?, originCategory: String,
        searchAuthorized: suspend (Catalogue) -> T?): Result<T> {
        if (originCategory != "it" || (scope != Scope.TMDB_ITALY && originId.isNullOrBlank())) {
            return Result(ResultKind.NO_AUTHORIZED_CATALOGUE)
        }
        val eligible = catalogues.filter {
            it.category == "it" && it.onDemand && it.playbackAuthorized && !it.metadataOnly
        }.distinctBy { it.id }.filter {
            when (scope) {
                Scope.TMDB_ITALY -> true
                Scope.SELECTED_ONLY -> it.id == originId
                Scope.OTHER_ITALIAN_EXPLICIT -> it.id != originId
            }
        }
        if (eligible.isEmpty()) return Result(ResultKind.NO_AUTHORIZED_CATALOGUE)
        var incomplete = false
        for (catalogue in eligible) {
            val item = try {
                searchAuthorized(catalogue)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                incomplete = true
                null
            }
            if (item != null) return Result(ResultKind.MATCH, item, catalogue.id)
        }
        return Result(if (incomplete) ResultKind.INCOMPLETE else ResultKind.NO_MATCH)
    }
}
