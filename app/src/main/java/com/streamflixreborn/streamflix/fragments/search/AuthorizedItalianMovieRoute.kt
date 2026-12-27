package com.streamflixreborn.streamflix.fragments.search

/** Internal routing contract for already integrated, rights-approved on-demand catalogues.
 * Authorization is supplied by the approved catalogue integration, never inferred from language. */
internal object AuthorizedItalianMovieRoute {
    data class Catalogue(val id: String, val category: String, val onDemand: Boolean, val playbackAuthorized: Boolean, val metadataOnly: Boolean = false)
    enum class Scope { TMDB_ITALY, SELECTED_ONLY, OTHER_ITALIAN_EXPLICIT }
    enum class ResultKind { MATCH, NO_MATCH, INCOMPLETE, NO_AUTHORIZED_CATALOGUE }
    data class Result<T>(val kind: ResultKind, val item: T? = null, val sourceId: String? = null)
    suspend fun <T> find(catalogues: List<Catalogue>, scope: Scope, originId: String?, originCategory: String,
        searchAuthorized: suspend (Catalogue) -> T?): Result<T> =
        Result(ResultKind.NO_AUTHORIZED_CATALOGUE)
}
