package com.streamflixreborn.streamflix.providers

import android.content.Context
import com.streamflixreborn.streamflix.BuildConfig
import com.streamflixreborn.streamflix.StreamFlixApp
import com.streamflixreborn.streamflix.models.Movie
import com.streamflixreborn.streamflix.models.Video
import com.streamflixreborn.streamflix.utils.SourcePreferences
import java.net.URI
import java.util.Calendar
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asContextElement
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject

object ProviderEndpointRegistry {
    data class RemoteEntry(
        val displayName: String,
        val engineName: String,
        val url: String,
        val logo: String? = null,
        val language: String = "it",
        val enabled: Boolean = true,
        val healthy: Boolean = false,
    )

    private const val PREFS_SUFFIX = ".provider_endpoint_registry"
    private const val KEY_REMOTE = "remote_entries"
    private const val KEY_REFRESH_AT = "refresh_at"
    private const val REFRESH_TTL_MS = 10 * 60 * 1000L

    private val aliases = linkedMapOf(
        "streamingunity" to "StreamingCommunity",
        "streamingcommunity" to "StreamingCommunity",
        "cb01" to "CB01",
        "altadefinizione" to "Altadefinizione01",
        "guardaserie" to "GuardaSerie",
        "guardaplay" to "GuardaFlix",
        "guardaflix" to "GuardaFlix",
        "animeworld" to "AnimeWorld",
        "animeunity" to "AnimeUnity",
        "animesaturn" to "AnimeSaturn",
    )

    private val client = OkHttpClient.Builder()
        .callTimeout(7, TimeUnit.SECONDS)
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(6, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    private val trial = ThreadLocal<Pair<String, String>?>()
    private val refreshMutex = Mutex()

    private fun prefs() = StreamFlixApp.instance.getSharedPreferences(
        BuildConfig.APPLICATION_ID + PREFS_SUFFIX,
        Context.MODE_PRIVATE,
    )

    private fun key(prefix: String, providerName: String) =
        prefix + "_" + providerName.lowercase().replace(Regex("[^a-z0-9]+"), "_")

    fun effectiveBaseUrl(providerName: String, builtInBaseUrl: String): String =
        runCatching {
            val p = prefs()
            trial.get()?.takeIf { it.first == providerName }?.second
                ?: p.getString(key("selected", providerName), null)
                ?.takeIf { it.isNotBlank() }
                ?: p.getString(key("manual", providerName), null)
                    ?.takeIf { it.isNotBlank() }
                ?: p.getString(key("auto", providerName), null)
                    ?.takeIf { it.isNotBlank() }
                ?: p.getString(key("lastgood", providerName), null)
                    ?.takeIf { it.isNotBlank() }
                ?: builtInBaseUrl
        }.getOrDefault(builtInBaseUrl).trimEnd('/')

    /** A user-approved URL is independent of automatic mirror updates. */
    fun manualEndpoint(providerName: String): String? =
        runCatching { prefs().getString(key("manual", providerName), null) }.getOrNull()

    fun clearManualEndpoint(providerName: String) {
        runCatching { prefs().edit().remove(key("manual", providerName)).apply() }
    }

    fun saveManualEndpoint(providerName: String, rawUrl: String): Boolean {
        val url = normalizeUrl(rawUrl) ?: return false
        return runCatching {
            prefs().edit().remove(key("selected", providerName)).putString(key("manual", providerName), url).commit()
        }.getOrDefault(false)
    }

    fun selectOriginal(providerName: String) {
        runCatching { prefs().edit().remove(key("selected", providerName)).apply() }
    }

    fun selectedOverride(providerName: String): String? =
        runCatching { prefs().getString(key("selected", providerName), null) }.getOrNull()

    fun restoreSelection(providerName: String, endpoint: String?) {
        if (endpoint.isNullOrBlank()) selectOriginal(providerName) else selectRemote(providerName, endpoint)
    }

    fun selectRemote(providerName: String, url: String) {
        val normalized = normalizeUrl(url) ?: return
        runCatching {
            prefs().edit().putString(key("selected", providerName), normalized).apply()
        }
    }

    fun invalidateRemoteCache() {
        runCatching {
            prefs().edit().putLong(KEY_REFRESH_AT, 0L).apply()
        }
    }

    fun cachedRemoteEntries(language: String? = null): List<RemoteEntry> {
        val raw = runCatching { prefs().getString(KEY_REMOTE, null) }.getOrNull() ?: return emptyList()
        return runCatching {
            val array = JSONArray(raw)
            buildList {
                for (i in 0 until array.length()) {
                    val o = array.optJSONObject(i) ?: continue
                    val entry = RemoteEntry(
                        displayName = o.optString("displayName"),
                        engineName = o.optString("engineName"),
                        url = o.optString("url"),
                        logo = o.optString("logo").takeIf { it.isNotBlank() },
                        language = o.optString("language", "it"),
                        enabled = o.optBoolean("enabled", true),
                        healthy = o.optBoolean("healthy", false),
                    )
                    if (entry.enabled && (language == null || entry.language == language)) add(entry)
                }
            }
        }.getOrDefault(emptyList())
    }

    suspend fun refreshIfNeeded(
        providers: Collection<Provider>,
        force: Boolean = false,
    ): List<RemoteEntry> = refreshInternal(providers, force, mutableMapOf())

    private suspend fun refreshInternal(
        providers: Collection<Provider>, force: Boolean, verified: MutableMap<String, String>,
    ): List<RemoteEntry> = refreshMutex.withLock {
        withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        val lastRefresh = runCatching { prefs().getLong(KEY_REFRESH_AT, 0L) }.getOrDefault(0L)
        if (!force && now - lastRefresh < REFRESH_TTL_MS) {
            val cached = cachedRemoteEntries()
            if (cached.isNotEmpty() || providers.size > 1) return@withContext cached
        }

        val sourceUrls = SourcePreferences.get(StreamFlixApp.instance, SourcePreferences.SourceType.WEB)
        val lists = sourceUrls.map { source -> runCatching { readRemoteSource(source) }.getOrNull() }
        val rawEntries = lists.filterNotNull().flatten()

        val providerByName = providers.associateBy { it.name }
        val parsed = rawEntries
            .mapNotNull(::parseEntry)
            .mapNotNull { entry ->
                val engine = providerByName[entry.engineName] ?: return@mapNotNull null
                if (!engine.language.lowercase().startsWith(entry.language.lowercase())) return@mapNotNull null
                entry
            }
            .distinctBy { it.engineName.lowercase() + "|" + it.url.lowercase() }

        val checked = if (lists.isNotEmpty() && lists.all { it == null })
            cachedRemoteEntries().filter { it.engineName in providerByName }.map { it.copy(healthy = false) }
        else coroutineScope {
            val checks = Semaphore(3)
            parsed.map { entry ->
                async { checks.withPermit {
                    val probe = probe(entry.url)
                    // Unknown sites must expose a recognizable public catalogue,
                    // not just an HTTP 200 landing page.
                    val compatible = if (probe.first && entry.engineName == AdaptiveCinemaProvider.name) {
                        withTimeoutOrNull(6_000L) {
                            AdaptiveCinemaProvider.recognizesSite(probe.second ?: entry.url)
                        } == true
                    } else probe.first
                    val address = probe.second?.let(::normalizeUrl) ?: return@withPermit entry.copy(healthy = false)
                    val good = if (compatible && entry.engineName == Altadefinizione01Provider.name)
                        Altadefinizione01Provider.hasCatalogueAt(address)
                    else compatible
                    entry.copy(url = if (good) address else entry.url, healthy = good)
                } }
            }.awaitAll()
        }

        // One-provider updates must not discard every other remote source entry.
        val retained = if (providers.size == 1) {
            cachedRemoteEntries().filterNot { existing ->
                providers.any { it.name == existing.engineName }
            }
        } else emptyList()
        persistRemoteEntries(retained + checked)
        if (providers.size > 1 && lists.none { it == null })
            runCatching { prefs().edit().putLong(KEY_REFRESH_AT, now).apply() }
        verified.putAll(refreshManagedEndpoints(providers, checked))
        checked.filter { it.enabled }
        }
    }

    private suspend fun hasCatalogue(provider: EndpointManagedProvider, address: String): Boolean {
        if (provider === Altadefinizione01Provider) return Altadefinizione01Provider.hasCatalogueAt(address)
        if (provider === AdaptiveCinemaProvider) return AdaptiveCinemaProvider.recognizesSite(address)
        return withContext(trial.asContextElement(provider.name to address)) {
            if (provider.baseUrl.trimEnd('/') != address.trimEnd('/')) return@withContext false
            suspend fun test(load: suspend () -> Boolean): Boolean = try {
                withTimeoutOrNull(3_500L) { load() } == true
            } catch (cancel: kotlinx.coroutines.CancellationException) {
                throw cancel
            } catch (_: Exception) { false }
            test { provider.getMovies(1).isNotEmpty() } ||
                test { provider.getTvShows(1).isNotEmpty() } ||
                test { provider.search("Roma", 1).any { it is Movie || it is com.streamflixreborn.streamflix.models.TvShow } }
        }
    }

    private suspend fun refreshManagedEndpoints(
        providers: Collection<Provider>, remoteEntries: List<RemoteEntry>,
    ): Map<String, String> = coroutineScope {
        val gate = Semaphore(3)
        providers.filterIsInstance<EndpointManagedProvider>().map { provider ->
            async(Dispatchers.IO) {
                gate.withPermit {
                    val p = prefs()
                    val auto = key("auto", provider.name)
                    val good = key("lastgood", provider.name)
                    val remote = remoteEntries.filter { it.engineName == provider.name && it.enabled && it.healthy }
                        .map { it.url }
                    val urls = Lab193EndpointPolicy.candidates(remote, p.getString(auto, null),
                        p.getString(good, null), provider.builtInBaseUrl).mapNotNull(::normalizeUrl)
                    val chosen = Lab193EndpointPolicy.firstWorking(urls) { url ->
                        if (url in remote && (provider === Altadefinizione01Provider || provider === AdaptiveCinemaProvider))
                            return@firstWorking url
                        val address = if (url in remote) url else {
                            val result = probe(url)
                            if (!result.first) return@firstWorking null
                            normalizeUrl(result.second ?: url) ?: return@firstWorking null
                        }
                        address.takeIf { hasCatalogue(provider, it) }
                    } ?: return@withPermit null
                    if (!p.edit().putString(auto, chosen).putString(good, chosen).commit()) return@withPermit null
                    provider.name to chosen
                }
            }
        }.awaitAll().filterNotNull().toMap()
    }

    suspend fun restoreAutomatic(provider: Provider): RefreshResult = withContext(Dispatchers.IO) {
        if (provider !is EndpointManagedProvider) return@withContext RefreshResult(
            provider.name, false, "Questo provider non gestisce indirizzi automatici")
        val manual = manualEndpoint(provider.name)
        val selected = selectedOverride(provider.name)
        val verified = mutableMapOf<String, String>()
        refreshInternal(listOf(provider), true, verified)
        val address = verified[provider.name]
        if (!Lab193EndpointPolicy.canRestore(address, manual, manualEndpoint(provider.name),
                selected, selectedOverride(provider.name)) || address == null ||
            prefs().getString(key("auto", provider.name), null) != address)
            return@withContext RefreshResult(provider.name, false,
                "Nessun cambio applicato. Catalogo non verificato o selezione modificata.")
        if (!prefs().edit().remove(key("manual", provider.name)).remove(key("selected", provider.name)).commit())
            return@withContext RefreshResult(provider.name, false, "Salvataggio non riuscito")
        provider.onEndpointSelectionChanged()
        RefreshResult(provider.name, true, "Indirizzo automatico verificato: " + hostOf(address))
    }

    data class RefreshResult(
        val providerName: String,
        val success: Boolean,
        val message: String,
    )

    /** Manual refresh is scoped to a single provider; a reachable homepage is not proof. */
    suspend fun refreshOne(
        provider: Provider,
        refreshRegistry: Boolean = true,
        requestedEndpoint: String? = null,
        verifyServer: Boolean = false,
    ): RefreshResult = withContext(Dispatchers.IO) {
        val managed = provider as? EndpointManagedProvider
        val originalSelection = selectedOverride(provider.name)
        try {
        // Check the exact remote source the user requested, not a different engine homepage.
        if (managed != null && refreshRegistry) refreshIfNeeded(listOf(provider), force = true)
        val mode = when {
            !requestedEndpoint.isNullOrBlank() -> "Fonte selezionata"
            manualEndpoint(provider.name) != null -> "Link manuale protetto. Per cambiarlo usa Ripristina indirizzo automatico"
            selectedOverride(provider.name) != null -> "Fonte selezionata"
            else -> "Indirizzo automatico"
        }
        if (!requestedEndpoint.isNullOrBlank()) {
            if (!probe(requestedEndpoint).first) return@withContext RefreshResult(
                provider.name, false, "Fonte selezionata non raggiungibile"
            )
        }
        val configured = selectedOverride(provider.name)
        if (configured != null && !probe(configured).first) {
            selectOriginal(provider.name)
            managed?.onEndpointSelectionChanged()
        }
        if (!requestedEndpoint.isNullOrBlank()) {
            selectRemote(provider.name, requestedEndpoint)
            managed?.onEndpointSelectionChanged()
        }
        if (requestedEndpoint.isNullOrBlank() && provider is ProviderConfigUrl) {
            runCatching { provider.onChangeUrl(forceRefresh = true) }
        }
        val url = provider.baseUrl
        if (!probe(url).first) {
            return@withContext RefreshResult(provider.name, false, "$mode. Indirizzo non raggiungibile")
        }
        val functional = runCatching {
            // A real search tests the provider engine, not just its HTTP homepage.
            withTimeoutOrNull(15_000) {
                // A single arbitrary word can return zero results on a healthy catalog.
                runCatching { provider.search("Roma", 1).isNotEmpty() }.getOrDefault(false) ||
                    runCatching { provider.search("Amore", 1).isNotEmpty() }.getOrDefault(false) ||
                    runCatching { provider.getMovies(1).isNotEmpty() }.getOrDefault(false) ||
                    runCatching { provider.getTvShows(1).isNotEmpty() }.getOrDefault(false)
            } == true
        }.getOrDefault(false)
        if (functional && verifyServer) {
            inspectOneFilmServer(provider)
        } else if (functional) {
            RefreshResult(provider.name, true, "$mode · ${hostOf(url)}. Catalogo OK, server non verificati")
        } else {
            RefreshResult(provider.name, false, "$mode. Sito raggiungibile, catalogo non verificato")
        }
        } finally {
            if (!requestedEndpoint.isNullOrBlank()) {
                restoreSelection(provider.name, originalSelection)
                managed?.onEndpointSelectionChanged()
            }
        }
    }

    /** Keep a manual address only after a genuine engine check, without replacing prior settings on failure. */
    suspend fun verifyAndSaveManual(provider: Provider, url: String): RefreshResult {
        if (provider !is EndpointManagedProvider) return RefreshResult(
            provider.name, false, "Questo provider non supporta ancora il cambio di indirizzo: serve adattare il motore"
        )
        val normalized = normalizeUrl(url) ?: return RefreshResult(
            provider.name, false, "Inserisci un indirizzo http/https valido"
        )
        val checked = refreshOne(provider, refreshRegistry = false, requestedEndpoint = normalized, verifyServer = true)
        if (!checked.success) return checked
        if (!saveManualEndpoint(provider.name, normalized)) return RefreshResult(
            provider.name, false, "Impossibile salvare il link manuale"
        )
        provider.onEndpointSelectionChanged()
        return RefreshResult(provider.name, true, "Link manuale verificato e salvato; protetto dagli aggiornamenti automatici")
    }

    /** A deliberate, slow-path diagnostic; never called during normal playback. */
    private suspend fun inspectOneFilmServer(provider: Provider): RefreshResult {
        val film = withTimeoutOrNull(9_000L) {
            runCatching { provider.getMovies(1).firstOrNull() }.getOrNull()
                ?: runCatching { provider.search("Roma", 1).filterIsInstance<Movie>().firstOrNull() }.getOrNull()
        } ?: return RefreshResult(provider.name, false, "Catalogo OK, nessun film disponibile per il test server")

        val type = Video.Type.Movie(
            film.id, film.title,
            film.released?.get(Calendar.YEAR)?.toString().orEmpty(),
            film.poster.orEmpty(), film.imdbId,
        )
        val servers = withTimeoutOrNull(12_000L) {
            runCatching { provider.getServers(film.id, type) }.getOrDefault(emptyList())
        }.orEmpty()
        if (servers.isEmpty()) return RefreshResult(provider.name, false, "Catalogo OK, nessun server del film trovato")

        for (server in servers.take(2)) {
            val media = withTimeoutOrNull(6_000L) {
                runCatching { provider.getVideo(server) }.getOrNull()
            }
            if (media?.source?.startsWith("https://") == true || media?.source?.startsWith("http://") == true) {
                return RefreshResult(provider.name, true, "Catalogo e URL video recuperati; decodifica sul dispositivo non verificata")
            }
        }
        return RefreshResult(provider.name, false, "Catalogo OK; server presenti, nessun URL video recuperabile")
    }

    /** A single registry refresh, then bounded tests to avoid provider floods. */
    suspend fun refreshAll(providers: Collection<Provider>): List<RefreshResult> = coroutineScope {
        refreshIfNeeded(providers, force = true)
        val gate = Semaphore(3)
        providers.map { provider ->
            async(Dispatchers.IO) {
                gate.withPermit {
                    withTimeoutOrNull(15_000) { refreshOne(provider, refreshRegistry = false) }
                        ?: RefreshResult(provider.name, false, "Timeout di verifica (15s)")
                }
            }
        }.awaitAll()
    }

    private fun persistRemoteEntries(entries: List<RemoteEntry>) {
        val array = JSONArray()
        entries.forEach { entry ->
            array.put(JSONObject().apply {
                put("displayName", entry.displayName)
                put("engineName", entry.engineName)
                put("url", entry.url)
                put("logo", entry.logo ?: "")
                put("language", entry.language)
                put("enabled", entry.enabled)
                put("healthy", entry.healthy)
            })
        }
        prefs().edit().putString(KEY_REMOTE, array.toString()).apply()
    }

    private fun readRemoteSource(source: String): List<String> {
        val fetchSource = normalizeSourceUrl(source)
        val request = Request.Builder()
            .url(fetchSource)
            .header("User-Agent", "Mozilla/5.0 (Android) VerlezzaVision/1.0")
            .build()

        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw java.io.IOException("Lista provider non disponibile")
            val body = response.body?.string().orEmpty().trim()
            if (body.isBlank()) return emptyList()

            if (body.startsWith("[")) {
                val array = runCatching { JSONArray(body) }.getOrNull()
                if (array != null) {
                    return buildList {
                        for (i in 0 until array.length()) {
                            when (val value = array.opt(i)) {
                                is JSONObject -> add(value.toString())
                                is String -> add(value)
                            }
                        }
                    }
                }
            }

            return body.lineSequence()
                .map { it.trim() }
                .filter { it.isNotBlank() && !it.startsWith("#") }
                .toList()
        }
    }

    private fun parseEntry(raw: String): RemoteEntry? {
        val trimmed = raw.trim()

        if (trimmed.startsWith("{")) {
            val o = runCatching { JSONObject(trimmed) }.getOrNull() ?: return null
            if (!o.optBoolean("enabled", true)) return null
            val url = normalizeUrl(o.optString("url")) ?: return null
            val language = o.optString("language", "it").ifBlank { "it" }
            val explicitEngine = o.optString("engine").ifBlank { o.optString("provider") }
            val engine = resolveEngine(url, explicitEngine) ?: return null
            return RemoteEntry(
                displayName = o.optString("name").ifBlank { "$engine · ${hostOf(url)}" },
                engineName = engine,
                url = url,
                logo = o.optString("logo").takeIf { it.isNotBlank() },
                language = language,
                enabled = true,
            )
        }

        if ('|' in trimmed) {
            val parts = trimmed.split('|').map { it.trim() }
            val name = parts.getOrNull(0).orEmpty()
            val url = normalizeUrl(parts.getOrNull(1).orEmpty()) ?: return null
            val language = parts.getOrNull(2).orEmpty().ifBlank { "it" }
            val explicitEngine = parts.getOrNull(3).orEmpty()
            val logo = parts.getOrNull(4)?.takeIf { it.startsWith("http") }
            val enabled = parts.getOrNull(5)?.lowercase()?.let { it !in setOf("off", "false", "0") } ?: true
            if (!enabled) return null
            val engine = resolveEngine(url, explicitEngine) ?: return null
            return RemoteEntry(
                displayName = name.ifBlank { "$engine · ${hostOf(url)}" },
                engineName = engine,
                url = url,
                logo = logo,
                language = language,
                enabled = true,
            )
        }

        val url = normalizeUrl(trimmed) ?: return null
        val engine = resolveEngine(url, "") ?: return null
        return RemoteEntry(
            displayName = "$engine · ${hostOf(url)}",
            engineName = engine,
            url = url,
            language = "it",
        )
    }

    private fun resolveEngine(url: String, explicitEngine: String): String? {
        if (explicitEngine.isNotBlank()) {
            return aliases.entries.firstOrNull {
                explicitEngine.contains(it.key, ignoreCase = true) ||
                    explicitEngine.equals(it.value, ignoreCase = true)
            }?.value ?: explicitEngine
        }
        val compact = hostOf(url).replace(".", "").replace("-", "")
        return aliases.entries.firstOrNull { compact.contains(it.key) }?.value
            ?: "Adaptive Cinema"
    }

    private fun probe(url: String): Pair<Boolean, String?> {
        val normalized = normalizeUrl(url) ?: return false to null
        return runCatching {
            val request = Request.Builder()
                .url(normalized)
                .header("User-Agent", "Mozilla/5.0 (Android) VerlezzaVision/1.0")
                .get()
                .build()
            client.newCall(request).execute().use { response ->
                val content = if (response.code in 200..299) {
                    runCatching { response.peekBody(1024).string().lowercase() }.getOrDefault("")
                } else ""
                val blocked = "just a moment" in content || "checking your browser" in content ||
                    "access denied" in content || "captcha" in content
                val alive = response.code in 200..299 && !blocked
                val finalUrl = if (response.priorResponse == null) normalized else response.request.url.let {
                    val defaultPort = when (it.scheme.lowercase()) {
                        "http" -> 80
                        "https" -> 443
                        else -> it.port
                    }
                    "${it.scheme}://${it.host}" + if (it.port != defaultPort) ":${it.port}" else ""
                }
                alive to finalUrl
            }
        }.getOrDefault(false to null)
    }

    private fun normalizeSourceUrl(raw: String): String {
        val value = raw.trim()
        return runCatching {
            val uri = URI(value)
            if (uri.host.equals("pastebin.com", ignoreCase = true) && !uri.path.startsWith("/raw/")) {
                val id = uri.path.trim('/').substringBefore('/')
                if (id.isNotBlank()) "https://pastebin.com/raw/$id" else value
            } else {
                value
            }
        }.getOrDefault(value)
    }

    private fun normalizeUrl(raw: String): String? {
        val value = raw.trim()
        if (!AdaptiveSourceRules.isPublicHttpUrl(value)) return null
        return runCatching {
            val uri = URI(value)
            if (uri.host.isNullOrBlank()) null else value.trimEnd('/')
        }.getOrNull()
    }

    private fun hostOf(raw: String): String =
        runCatching { URI(raw).host.orEmpty().lowercase().removePrefix("www.") }.getOrDefault("")
}
