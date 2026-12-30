package com.streamflixreborn.streamflix.providers

import com.streamflixreborn.streamflix.models.Video
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class StreamingCommunityReadersTest {
    private val movie = Video.Type.Movie("87-title", "Test", "", "", null)
    private val cloud = Video.Server(movie.id, "Vixcloud", "https://player.example/87")
    private val readers = StreamingCommunityReaders()
    private val site = "catalog.example"

    private fun second(type: Video.Type): Video.Server {
        val path = when (type) {
            is Video.Type.Movie -> "movie/${type.id}"
            is Video.Type.Episode -> "tv/${type.tvShow.id}/${type.season.number}/${type.number}"
        }
        return Video.Server("VixSrc", "VixSrc", "https://second.example/$path")
    }

    @Test fun refusedFirstPlayerAdvancesOnceWithoutAnotherCatalogue() = runBlocking {
        readers.remember(site, "87", 203)
        val local = Lab202Scope.collect(false, native = {
            readers.servers(site, movie.id, movie, cloud, { error("detail already available") }, ::second)
        }, others = { error("must wait for explicit search") })
        assertEquals(listOf("Vixcloud", "VixSrc"), local.map { it.name })
        val refused = local.first()
        assertTrue(Lab203Player.diagnostic(Exception("HTTP 403")).contains("403"))
        val next = requireNotNull(Lab200Sources.next(local, refused, setOf(refused)))
        assertEquals("https://second.example/movie/203", next.src)
        assertNull(Lab200Sources.next(local, next, local.toSet()))
        assertEquals("87-title", movie.id)
    }

    @Test fun noIframeAndColdCacheUseSeriesIdWithExactSeasonAndEpisode() = runBlocking {
        val episode = Video.Type.Episode("90?episode_id=441", 4, null, null, null,
            Video.Type.Episode.TvShow("90-series", "Show", null, null, null, null),
            Video.Type.Episode.Season(2, null))
        val local = readers.servers(site, episode.id, episode, null, {
            assertEquals("90", it)
            567
        }, ::second)
        assertEquals("https://second.example/tv/567/2/4", local.single().src)
        assertEquals("90-series", episode.tvShow.id)
    }

    @Test fun failedOrMissingMappingNeverUsesProviderIdAsTmdbId() = runBlocking {
        readers.remember(site, "87", 203)
        assertEquals(listOf(cloud), readers.servers("other.example", movie.id, movie, cloud, { null }, ::second))
        assertEquals(listOf(cloud), readers.servers(site, "92-film", movie, cloud, { 0 }, ::second))
        assertEquals(listOf(cloud), readers.servers(site, "93-film", movie, cloud, { throw java.io.IOException() }, ::second))
        assertTrue(readers.servers(site, "94-film", movie, null, { null }, ::second).isEmpty())
    }

    @Test fun profileResetDiscardsOldMappingAndNoReaderIsRetried() = runBlocking {
        readers.remember(site, "87", 203)
        readers.clear()
        val local = readers.servers(site, movie.id, movie, cloud, { null }, ::second)
        assertEquals(listOf(cloud), local)
        assertNull(Lab200Sources.next(local, cloud, setOf(cloud)))
    }

    @Test fun cancellationIsNotANativeMiss() {
        try {
            runBlocking {
                readers.servers(site, movie.id, movie, cloud, { throw CancellationException() }, ::second)
            }
            fail("cancelled lookup must stop")
        } catch (_: CancellationException) {
            // Expected when leaving the player.
        }
    }

    @Test fun oneIframeBuilderForBothSteps() {
        assertEquals("https://catalog.example/it/iframe/87?language=it",
            StreamingCommunityReaders.iframe(site, "it", "87-title"))
        assertEquals("https://catalog.example/it/iframe/90?episode_id=441&next_episode=1&language=it",
            StreamingCommunityReaders.iframe(site, "it", "90?episode_id=441&other=1"))
    }
}
