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
    private const val KEY_REFRESH_AT = "refresh_at_lab200"
    private const val KEY_MANUAL_HANDOFF_V3 = "manual_handoff_v3_done"
    private const val REFRESH_TTL_MS = 10 * 60 * 1000L

    private val client = OkHttpClient.Builder()
        .dns(com.streamflixreborn.streamflix.utils.DnsResolver.doh)
        .callTimeout(7, TimeUnit.SECONDS)
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(6, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    private val trial = ThreadLocal<Pair<String, String>?>()
    private val profileScope = ThreadLocal<TvEngineGroupPolicy.Mode?>()
    private fun mode() = profileScope.get() ?: TvProviderProfile.current()
    internal fun currentRegistryMode(): TvEngineGroupPolicy.Mode = mode()
    private val usesProfiles get() = com.streamflixreborn.streamflix.providers.TvProviderProfile.supported
    private const val CINE_FEED = "https://raw.githubusercontent.com/CineSearch/CineSearch/main/App/Providers/providers.json"
    private fun tvFeedPriority(name: String): Boolean = usesProfiles &&
        (mode() == TvEngineGroupPolicy.Mode.CINESEARCH ||
        name in setOf(Altadefinizione01Provider.name, AnimeUnityProvider.name, GuardaSerieProvider.name,
            EuroSeriesProvider.name, EuroArchiveProvider.name, EuroStreamingProvider.name))
    internal fun diagnosticAddress(name: String): String? = trial.get()?.takeIf { it.first == name }?.second

    private data class SearchRoot(val address: String, val checked: Long)
    private val searchRoots = java.util.concurrent.ConcurrentHashMap<Pair<String,String>, SearchRoot>()
    private val searchLocks = java.util.concurrent.ConcurrentHashMap<String, Mutex>()

    // Keep the address scoped to this request. Never rewrite a saved endpoint or switch providers.
    internal suspend fun <T> withSearchRoot(provider: Provider, request: suspend () -> T): T {
        if (provider !is EndpointManagedProvider || provider is StreamingCommunityProvider ||
            trial.get() != null || !provider.language.equals("it", true)) return request()
        val start = normalizeUrl(provider.baseUrl) ?: return request()
        val key = provider.name to start
        val root = searchLocks.computeIfAbsent(provider.name) { Mutex() }.withLock {
            val now = android.os.SystemClock.elapsedRealtime()
            val cached = searchRoots[key]
            if (cached != null && now - cached.checked < 600000L) cached.address else {
                val (alive, target) = withContext(Dispatchers.IO) { probe(start, quick = true) }
                val address = if (alive && target != null && target != start) {
                    val trusted = cachedRemoteEntries("it").filter {
                        it.engineName == provider.name && it.enabled && it.healthy
                    }.mapNotNull { normalizeUrl(it.url) }.toSet()
                    SearchAddressPolicy.choose(start, normalizeUrl(target), trusted)
                } else start
                searchRoots[key] = SearchRoot(address, now)
                address
            }
        }
        if (root == start || provider.baseUrl.trimEnd('/') != start) return request()
        return withContext(trial.asContextElement(provider.name to root)) { request() }
    }

    internal suspend fun <T> forAudioCheck(provider: Provider, endpoint: String?, check: suspend () -> T): T {
        if (endpoint.isNullOrBlank() || provider !is EndpointManagedProvider) return check()
        val address = requireNotNull(normalizeUrl(endpoint))
        return withContext(trial.asContextElement(provider.name to address)) { check() }
    }

    internal suspend fun inspectCatalogue(provider: Provider, endpoint: String?): String {
        if (endpoint.isNullOrBlank()) return forAudioCheck(provider,(provider as? EndpointManagedProvider)?.baseUrl) { Lab195ProviderCheck.report(provider) }
        val address = normalizeUrl(endpoint) ?: return "Indirizzo non valido"
        return withContext(trial.asContextElement(provider.name to address)) {
            Lab195ProviderCheck.report(provider)
        }
    }

    private val refreshMutex = Mutex()

    /**
     * One-time migration: the manual URL remains in history, but the currently
     * active manual override is handed back to the automatic verified endpoint.
     * The preference namespace is already scoped by ORIGINAL/CINESEARCH mode.
     */
    private fun handoffManualEndpointsToAutomatic(providers: Collection<Provider>) {
        runCatching {
            val p = prefs()
            if (p.getBoolean(KEY_MANUAL_HANDOFF_V3, false)) return
            val edit = p.edit()
            providers.forEach { provider ->
                val manual = manualEndpoint(provider.name)?.trimEnd('/')
                val selected = selectedOverride(provider.name)?.trimEnd('/')
                if (unifiedCommunity(provider.name)) return@forEach
                edit.remove(key("manual_active", provider.name))
                if (!manual.isNullOrBlank() && selected == manual) {
                    edit.remove(key("selected", provider.name))
                }
            }
            edit.putBoolean(KEY_MANUAL_HANDOFF_V3, true).apply()
        }
    }

    private fun prefs() = StreamFlixApp.instance.getSharedPreferences(
        BuildConfig.APPLICATION_ID + PREFS_SUFFIX + TvEngineGroupPolicy.registrySuffix(mode()),
        Context.MODE_PRIVATE,
    )

    private fun key(prefix: String, providerName: String) =
        prefix + "_" + providerName.lowercase().replace(Regex("[^a-z0-9]+"), "_")

    private fun unifiedCommunity(name: String) = usesProfiles && name == "StreamingCommunity"

    // Import the previously separate domain setting once per profile. Never revive history.
    @Synchronized
    internal fun communityAddress(name: String, builtIn: String): String {
        if (unifiedCommunity(name) && trial.get() == null) {
            val p = prefs()
            val marker = key("unified_v1", name)
            if (!p.getBoolean(marker, false)) {
                val legacy = com.streamflixreborn.streamflix.utils.UserPreferences.streamingcommunityDomain
                if (legacy == "streamingunity.fun" && activeManualEndpoint(name) == null &&
                    manualEndpoint(name) == null) {
                    if (!saveManualEndpoint(name, "https://$legacy")) return effectiveBaseUrl(name, builtIn)
                }
                p.edit().putBoolean(marker, true).apply()
            }
        }
        return effectiveBaseUrl(name, builtIn)
    }

    internal fun resetCommunity(provider: StreamingCommunityProvider): Boolean {
        val name = provider.name
        if (!unifiedCommunity(name)) return false
        val edit = prefs().edit()
        for (prefix in listOf("manual_active", "selected", "tvfeed", "auto", "lastgood"))
            edit.remove(key(prefix, name))
        if (!edit.putBoolean(key("unified_v1", name), true).commit()) return false
        provider.onEndpointSelectionChanged()
        return true
    }

    fun effectiveBaseUrl(providerName: String, builtInBaseUrl: String): String {
        val value = rawAddress(providerName, builtInBaseUrl)
        val other = CbAddresses.other(providerName) ?: return value
        if (!usesProfiles) return value
        val peer = rawAddress(other, if (other == "CB01") CbAddresses.ONE else CbAddresses.UNO)
        return CbAddresses.resolve(providerName, value, peer)
    }

    private fun rawAddress(providerName: String, builtInBaseUrl: String): String =
        runCatching {
            val p = prefs()
            val candidate = trial.get()?.takeIf { it.first == providerName }?.second
                ?: activeManualEndpoint(providerName)?.takeIf { it.isNotBlank() }
                ?: p.getString(key("tvfeed", providerName), null)
                    ?.takeIf { tvFeedPriority(providerName) && activeManualEndpoint(providerName)==null && it.isNotBlank() }
                ?: Lab204Guarda.migrate(providerName, p.getString(key("selected", providerName), null))
                ?.takeIf { it.isNotBlank() }
                ?: Lab204Guarda.migrate(providerName, p.getString(key("auto", providerName), null))
                    ?.takeIf { it.isNotBlank() }
                ?: Lab204Guarda.migrate(providerName, p.getString(key("lastgood", providerName), null))
                    ?.takeIf { it.isNotBlank() }
                ?: builtInBaseUrl
            val manual = activeManualEndpoint(providerName)
            if (manual.isNullOrBlank() && providerName.startsWith("StreamingCommunity", ignoreCase = true) &&
                hostOf(candidate) in setOf("streamingunity.day", "streamingunity.dog", "streamingunity.club", "streamingunity.bike")) {
                // These automatic mirrors pass a homepage probe but return 403 from Vixcloud.
                builtInBaseUrl
            } else candidate
        }.getOrDefault(builtInBaseUrl).trimEnd('/')

    /** The latest manual URL, retained as the head of a three-entry history. */
    fun manualEndpoint(providerName: String): String? =
        runCatching {
            prefs().getString(key("manual", providerName), null)
                ?: manualHistory(providerName).firstOrNull()
        }.getOrNull()

    private fun manualHistory(providerName: String): List<String> {
        val raw = runCatching { prefs().getString(key("manual_history", providerName), null) }.getOrNull()
        if (raw.isNullOrBlank()) {
            return manualEndpointLegacy(providerName)?.let { listOf(it) }.orEmpty()
        }
        return runCatching {
            val array = JSONArray(raw)
            List(array.length()) { index -> array.optString(index) }
                .filter { it.isNotBlank() }
                .distinct()
                .take(3)
        }.getOrDefault(emptyList())
    }

    private fun manualEndpointLegacy(providerName: String): String? =
        runCatching { prefs().getString(key("manual", providerName), null) }.getOrNull()

    private fun activeManualEndpoint(providerName: String): String? =
        runCatching { prefs().getString(key("manual_active", providerName), null) }.getOrNull()

    fun clearManualEndpoint(providerName: String) {
        runCatching {
            prefs().edit()
                .remove(key("manual", providerName))
                .remove(key("manual_active", providerName))
                .remove(key("manual_history", providerName))
                .apply()
        }
    }

    fun saveManualEndpoint(providerName: String, rawUrl: String): Boolean {
        val url = normalizeUrl(rawUrl) ?: return false
        if (usesProfiles) CbAddresses.other(providerName)?.let { peer ->
            val current = rawAddress(peer, if (peer == "CB01") CbAddresses.ONE else CbAddresses.UNO)
            if (CbAddresses.resolve(providerName, url, current) != url || CbAddresses.host(current) == CbAddresses.host(url)) return false
        }
        return runCatching {
            val history = (listOf(url) + manualHistory(providerName))
                .map { it.trimEnd('/') }
                .distinct()
                .take(3)
            prefs().edit()
                .remove(key("selected", providerName))
                .remove(key("tvfeed", providerName))
                .putString(key("manual", providerName), url)
                .putString(key("manual_history", providerName), JSONArray(history).toString())
                .putString(key("manual_active", providerName), url)
                .commit()
        }.getOrDefault(false)
    }

    fun selectOriginal(providerName: String) {
        if (unifiedCommunity(providerName) && activeManualEndpoint(providerName) != null) return
        runCatching {
            prefs().edit()
                .remove(key("selected", providerName))
                .remove(key("manual_active", providerName))
                .apply()
        }
    }

    fun selectedOverride(providerName: String): String? =
        runCatching { prefs().getString(key("selected", providerName), null) }.getOrNull()

    fun restoreSelection(providerName: String, endpoint: String?) {
        if (endpoint.isNullOrBlank()) selectOriginal(providerName) else selectRemote(providerName, endpoint)
    }

    internal fun rememberToonItalia(before:String, address:String) {
        val provider=ToonItaliaProvider
        if(!ToonItaliaCatalog.valid(address) || activeManualEndpoint(provider.name)!=null || provider.baseUrl.trimEnd('/')!=before) return
        val edit=prefs().edit().putString(key("auto",provider.name),address).putString(key("lastgood",provider.name),address)
        if(selectedOverride(provider.name)?.trimEnd('/')==before) edit.remove(key("selected",provider.name))
        edit.apply()
    }

    fun selectRemote(providerName: String, url: String) {
        val normalized = normalizeUrl(url) ?: return
        runCatching {
            prefs().edit()
                .putString(key("selected", providerName), normalized)
                .remove(key("manual_active", providerName))
                .apply()
        }
    }

    fun invalidateRemoteCache() {
        runCatching {
            prefs().edit().putLong(KEY_REFRESH_AT, 0L).apply()
        }
    }

    internal fun hasVerifiedCatalogue(name: String): Boolean =
        cachedRemoteEntries("it").any { it.engineName == name && it.healthy }

    fun cachedRemoteEntries(language: String? = null): List<RemoteEntry> {
        if (usesProfiles && mode() == TvEngineGroupPolicy.Mode.ORIGINAL) return emptyList()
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
                    if (entry.enabled && !Lab200Sources.nonHtml(entry.url) && (language == null || entry.language == language)) add(entry)
                }
            }
        }.getOrDefault(emptyList())
    }

    internal suspend fun watchWhileVisible() {
        while (true) {
            val engines = Provider.registryProviders.keys.filterIsInstance<EndpointManagedProvider>()
                .filter { it.language.startsWith("it", true) }
            if (engines.isEmpty()) return
            try {
                refreshIfNeeded(engines)
            } catch (cancel: kotlinx.coroutines.CancellationException) {
                throw cancel
            } catch (_: Exception) {
                // A failed read must not stop later foreground checks.
            }
            kotlinx.coroutines.delay(60_000L)
        }
    }

    suspend fun refreshIfNeeded(
        providers: Collection<Provider>,
        force: Boolean = false,
    ): List<RemoteEntry> = refreshInternal(providers, force, mutableMapOf())

    private suspend fun refreshInternal(
        providers: Collection<Provider>, force: Boolean, verified: MutableMap<String, String>,
    ): List<RemoteEntry> = refreshMutex.withLock {
        withContext(Dispatchers.IO + profileScope.asContextElement(TvProviderProfile.current())) {
        handoffManualEndpointsToAutomatic(providers)
        val now = System.currentTimeMillis()
        if(providers.singleOrNull() === ToonItaliaProvider) {
            val root=try { ToonItaliaProvider.verifiedRoot() }
                catch(e:kotlinx.coroutines.CancellationException) { throw e }
                catch(_:Exception) { null }
            if(root!=null) verified[ToonItaliaProvider.name]=root
            return@withContext cachedRemoteEntries()
        }
        val lastRefresh = runCatching { prefs().getLong(KEY_REFRESH_AT, 0L) }.getOrDefault(0L)
        val managed = providers.filterIsInstance<EndpointManagedProvider>()
        val full = managed.isNotEmpty() && Provider.registryProviders.keys.filterIsInstance<EndpointManagedProvider>()
            .filter { it.language.startsWith("it", true) }.all { it in managed }
        if (!force && now - lastRefresh in 0L until REFRESH_TTL_MS) {
            val cached = cachedRemoteEntries()
            if (full && (cached.isNotEmpty() || (usesProfiles && mode() == TvEngineGroupPolicy.Mode.ORIGINAL))) return@withContext cached
            if (managed.isNotEmpty() && managed.all { item ->
                    cached.any { it.healthy && it.engineName==item.name && it.url.trimEnd('/')==item.baseUrl.trimEnd('/') }
                }) return@withContext cached
        }

        val cineMode = usesProfiles && mode() == TvEngineGroupPolicy.Mode.CINESEARCH
        // CineSearch is the sole remote registry; legacy Pastebin/web lists are disabled.
        val sourceUrls = emptyList<String>()
        val cineEntries = if (cineMode) runCatching { readCineFeed() }.getOrNull() else emptyList()
        if (full) activeManualEndpoint(AdaptiveCinemaProvider.name)?.let { AdaptiveCinemaProvider.recognizesSite(it) }
        val previous = cachedRemoteEntries()
        val beforeUrls = managed.associateWith { effectiveBaseUrl(it.name, it.builtInBaseUrl) }
        val previousSelection = (providers.toList() + listOf(EuroSeriesProvider, EuroArchiveProvider)).associate { it.name to selectedOverride(it.name) }
        val lists = coroutineScope {
            val readers = Semaphore(3)
            sourceUrls.map { source -> async {
                readers.withPermit { runCatching { readRemoteSource(source) }.getOrNull() }
            } }.awaitAll()
        }
        val rawEntries = lists.filterNotNull().flatten()
        if (!usesProfiles && full && lists.none { it == null }) Lab200Sources.refresh(rawEntries)

        val providerByName = providers.associateBy { it.name }.toMutableMap()
        if (providers.any { it === EuroStreamingProvider }) {
            providerByName["Eurostreaming Serie"] = EuroSeriesProvider
            providerByName["Eurostreaming Archivio"] = EuroArchiveProvider
        }
        val primaryEntries = if (cineMode) cineEntries.orEmpty() else lists.firstOrNull().orEmpty().mapNotNull(::parseEntry)
            .filter { it.engineName != AdaptiveCinemaProvider.name }
        val initialTvCandidates = listOf(
            Triple(Altadefinizione01Provider.name, "altadefinizionex.ink", "https://altadefinizionex.press"),
            Triple(AnimeUnityProvider.name, "animeunity.so", "https://animeunity.cv"),
            Triple(GuardaSerieProvider.name, "guardaseriex.lol", "https://guardaseriex.my"),
            Triple(EuroSeriesProvider.name, "eurostreamings.digital", "https://eurostreamings.cc"),
        ).mapNotNull { (name, oldHost, newUrl) ->
            if (cineMode || !tvFeedPriority(name)) return@mapNotNull null
            val entries = primaryEntries.filter { it.engineName == name }
            val previous = entries.singleOrNull()
                ?.takeIf { hostOf(it.url).removePrefix("www.") == oldHost }
                ?: return@mapNotNull null
            previous.copy(url = newUrl, displayName = "$name · ${hostOf(newUrl)}")
        }
        // A newer primary-feed entry takes precedence over these one-time migration candidates.
        val preferred = (initialTvCandidates + primaryEntries)
            .map { it.engineName to it.url }.toSet()
        val parsed = (initialTvCandidates + if(cineMode) cineEntries.orEmpty() else rawEntries.mapNotNull(::parseEntry))
            .mapNotNull { entry ->
                val engine = providerByName[entry.engineName] ?: return@mapNotNull null
                if (!engine.language.lowercase().startsWith(entry.language.lowercase())) return@mapNotNull null
                entry
            }
            .distinctBy { it.engineName.lowercase() + "|" + it.url.lowercase() }

        val retainedWorking = java.util.concurrent.ConcurrentHashMap<String, String>()
        val checks = Semaphore(3)
        val checked = coroutineScope {
            parsed.groupBy { it.engineName }.values.map { group ->
                async {
                    val result = group.map { entry ->
                        checks.withPermit {
                            val engine = providerByName[entry.engineName] as? EndpointManagedProvider
                            val address = Lab193EndpointPolicy.firstWorking(listOf(entry.url)) { url ->
                                if (engine is EuroBase) return@firstWorking url.takeIf { engine.availableAt(it) }
                                val response = probe(url, quick = true)
                                if (engine == null) return@firstWorking null
                                if (!response.first && engine === AdaptiveCinemaProvider) return@firstWorking null
                                // A native client may succeed even if a generic homepage check fails.
                                val target = normalizeUrl(response.second?.takeIf { response.first } ?: url) ?: return@firstWorking null
                                when {
                                    hasCatalogue(engine, target) -> target
                                    target != url && engine !== AdaptiveCinemaProvider && hasCatalogue(engine, url) -> url
                                    else -> null
                                }
                            }
                            entry.copy(url = address ?: entry.url, healthy = address != null)
                        }
                    }
                    val name = group.first().engineName
                    val engine = providerByName[name] as? EndpointManagedProvider
                    val current = engine?.let { beforeUrls[it] }?.takeIf {
                        activeManualEndpoint(name) == null && engine !== AdaptiveCinemaProvider
                    }
                    val healthy = result.filter { it.healthy }.map { it.url }
                    val fromFeed = group.zip(result).filter { (original, tested) ->
                        tested.healthy && (name to original.url) in preferred
                    }.map { it.second.url }
                    if (tvFeedPriority(name) && engine != null) {
                        val p = prefs()
                        val hasFeedEntry = group.any { (name to it.url) in preferred }
                        if (hasFeedEntry) {
                            val feedKey = key("tvfeed", name)
                            val previous = p.getString(feedKey, null)
                            val next = Lab205TvEndpointPriority.next(previous, hasFeedEntry, fromFeed)
                            val edits = p.edit()
                            if (next == null) edits.remove(feedKey) else edits.putString(feedKey, next)
                            val newAddress = next != null && next != previous &&
                                hostOf(next) !in setOf("streamingunity.day", "streamingunity.dog", "streamingunity.club", "streamingunity.bike")
                            if (fromFeed.isNotEmpty() && (!unifiedCommunity(name) || newAddress))
                                edits.remove(key("manual_active", name))
                            edits.apply()
                            // Preserve the manual URL in history while activating the verified feed.
                            return@async result
                        }
                    }
                    val candidate = Lab204Catalog.preferred(current, fromFeed, healthy)
                    if (current != null && candidate == current) retainedWorking[name] = current
                    if (candidate != null) {
                        val p = prefs()
                        p.edit().putString(key("auto", name), candidate)
                            .putString(key("lastgood", name), candidate)
                            .remove(key("manual_active", name))
                            .apply()
                    }
                    result
                }
            }.awaitAll().flatten()
        }
        val retained = previous.filter { old ->
            old.engineName !in providerByName ||
                ((lists.any { it == null } || (cineMode && cineEntries == null)) && checked.none { it.engineName == old.engineName })
        }
        val updated = (checked + retained).filterNot { Lab200Sources.nonHtml(it.url) }.distinctBy { it.engineName to it.url }
        checked.filter { it.healthy }.groupBy { it.engineName }.forEach { (name, matches) ->
            verified[name] = matches.first().url
        }
        verified.putAll(retainedWorking)
        verified.putAll(refreshManagedEndpoints(providers.filter { it.name !in verified && it !== EuroStreamingProvider }))
        for (name in verified.keys) {
            val before = previousSelection[name] ?: continue
            if (tvFeedPriority(name) && preferred.any { it.first == name }) continue
            if (retainedWorking[name] == before) continue
            val replacement = if (name != AdaptiveCinemaProvider.name && checked.any { it.engineName == name && it.healthy }) verified[name] else Lab194WebFeed.successor(name, before,
                checked.filter { it.engineName == name && it.healthy }.map { it.url })
            if (replacement != null && selectedOverride(name) == before) {
                selectRemote(name, replacement)
            }
        }
        persistRemoteEntries(updated)
        beforeUrls.forEach { (engine, old) ->
            if (mode() == TvProviderProfile.current() && old != effectiveBaseUrl(engine.name, engine.builtInBaseUrl)) {
                runCatching { engine.onEndpointSelectionChanged() }
            }
        }
        if (full && lists.none { it == null } && (!cineMode || cineEntries != null) && (checked.any { it.healthy } || (!cineMode && usesProfiles)))
            runCatching { prefs().edit().putLong(KEY_REFRESH_AT, now).apply() }
        updated.filter { it.enabled && it.engineName in providerByName }
        }
    }

    private suspend fun hasCatalogue(provider: EndpointManagedProvider, address: String): Boolean {
        if (provider === ToonItaliaProvider) return ToonItaliaProvider.indexAt(address)!=null
        if (provider is EuroBase) return provider.availableAt(address)
        if (provider is AltadefinizioneEngine) return provider.hasCatalogueAt(address)
        if (provider === AdaptiveCinemaProvider) return AdaptiveCinemaProvider.recognizesSite(address)
        return withContext(trial.asContextElement(provider.name to address)) {
            if (provider.baseUrl.trimEnd('/') != address.trimEnd('/')) return@withContext false
            suspend fun test(load: suspend () -> Boolean): Boolean = try {
                withTimeoutOrNull(7_000L) { load() } == true
            } catch (cancel: kotlinx.coroutines.CancellationException) {
                throw cancel
            } catch (_: Exception) { false }
            test { provider.getMovies(1).isNotEmpty() } ||
                test { provider.getTvShows(1).isNotEmpty() } ||
                test { provider.search("Roma", 1).any { it is Movie || it is com.streamflixreborn.streamflix.models.TvShow } }
        }
    }

    private suspend fun refreshManagedEndpoints(
        providers: Collection<Provider>,
    ): Map<String, String> = coroutineScope {
        val gate = Semaphore(3)
        providers.filterIsInstance<EndpointManagedProvider>().map { provider ->
            async(Dispatchers.IO) {
                gate.withPermit {
                    val p = prefs()
                    val auto = key("auto", provider.name)
                    val good = key("lastgood", provider.name)
                    if(provider === ToonItaliaProvider) {
                            val found=try { ToonItaliaProvider.verifiedRoot() }
                            catch(e:kotlinx.coroutines.CancellationException) { throw e }
                            catch(_:Exception) { null } ?: return@withPermit null
                        return@withPermit provider.name to found
                    }
                    val urls = Lab193EndpointPolicy.candidates(emptyList(), p.getString(auto, null),
                        p.getString(good, null), provider.builtInBaseUrl).mapNotNull(::normalizeUrl)
                    val chosen = Lab193EndpointPolicy.firstWorking(urls) { url ->
                        val address = run {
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
        val manual = activeManualEndpoint(provider.name)
        val selected = selectedOverride(provider.name)
        val verified = mutableMapOf<String, String>()
        refreshInternal(listOf(provider), true, verified)
        val address = verified[provider.name]
        if (!Lab193EndpointPolicy.canRestore(address, manual, activeManualEndpoint(provider.name),
                selected, selectedOverride(provider.name)) || address == null ||
            prefs().getString(key("auto", provider.name), null) != address)
            return@withContext RefreshResult(provider.name, false,
                "Nessun cambio applicato. Catalogo non verificato o selezione modificata.")
        if (!prefs().edit().remove(key("manual_active", provider.name)).remove(key("selected", provider.name)).commit())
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
        if (managed != null && refreshRegistry) refreshIfNeeded(listOf(provider), force = true)
        val originalSelection = selectedOverride(provider.name)
        try {
        // Check the exact remote source the user requested, not a different engine homepage.
        val mode = when {
            !requestedEndpoint.isNullOrBlank() -> "Fonte selezionata"
            activeManualEndpoint(provider.name) != null -> "Link manuale attivo. L’aggiornamento automatico lo sostituirà mantenendolo nello storico"
            selectedOverride(provider.name) != null -> "Fonte selezionata"
            cachedRemoteEntries().any { it.healthy && it.engineName == provider.name && it.url == provider.baseUrl } ->
                "Indirizzo automatico da lista web"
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

    /** Saving is independent of reachability. Diagnostics are an explicit action. */
    suspend fun verifyAndSaveManual(provider: Provider, url: String): RefreshResult = withContext(Dispatchers.IO) {
        if(provider !is EndpointManagedProvider) return@withContext RefreshResult(provider.name,false,"Indirizzo non configurabile per questo motore")
        val normalized=Lab209Compatibility.manual(url) ?: return@withContext RefreshResult(provider.name,false,"Inserisci un indirizzo web pubblico senza parametri, credenziali o frammenti")
        if(!saveManualEndpoint(provider.name,normalized)) return@withContext RefreshResult(provider.name,false,"Salvataggio non riuscito")
        provider.onEndpointSelectionChanged()
        val applied=provider.baseUrl.trimEnd('/')==normalized
        RefreshResult(provider.name,applied,if(applied) "Indirizzo attivo: "+normalized+"\nPuoi cambiarlo o ripristinare la modalità automatica." else "Il motore non ha applicato l’indirizzo salvato")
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
                    withTimeoutOrNull(45_000) {
                            // Automatic health requires catalogue + server + playable URL evidence.
                            refreshOne(provider, refreshRegistry = false, verifyServer = true)
                        }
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

    private fun readCineFeed(): List<RemoteEntry> {
        val request = Request.Builder().url(CINE_FEED).header("Cache-Control", "no-cache").build()
        return client.newCall(request).execute().use { response ->
            if (!response.isSuccessful || response.request.url.host != "raw.githubusercontent.com")
                throw java.io.IOException("Registro CineSearch non disponibile")
            val body = response.body ?: throw java.io.IOException("Registro vuoto")
            val data = body.source()
            if (data.request(512L * 1024L + 1L)) throw java.io.IOException("Registro troppo grande")
            TvEngineGroupPolicy.parseFeed(data.readUtf8()).mapNotNull {
                val language = TvEngineGroupPolicy.feedLanguage(it.engine) ?: return@mapNotNull null
                RemoteEntry(it.engine, it.engine, it.url, it.logo, language = language)
            }.ifEmpty { throw java.io.IOException("Registro non valido") }
        }
    }

    private fun readRemoteSource(source: String): List<String> =
        readRawSource(source)

    private fun readRawSource(source: String): List<String> {
        val fetchSource = normalizeSourceUrl(source)
        val request = Request.Builder()
            .url(fetchSource)
            .header("Cache-Control", "no-cache")
            .header("User-Agent", "Mozilla/5.0 (Android) VerlezzaVision/1.0")
            .build()

        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw java.io.IOException("Lista provider non disponibile")
            val body = response.body?.string().orEmpty().trim()
            if (body.isBlank() || body.startsWith("<")) throw java.io.IOException("Lista vuota o non valida")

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

            return Lab194WebFeed.lines(body)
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

    private fun resolveEngine(url: String, explicitEngine: String): String? =
        if (Lab200Sources.nonHtml(url)) null else Lab194WebFeed.engine(url, explicitEngine)

    private val shortProbe by lazy { client.newBuilder().callTimeout(2, TimeUnit.SECONDS).build() }
    private fun probe(url: String, quick: Boolean = false): Pair<Boolean, String?> {
        val normalized = normalizeUrl(url) ?: return false to null
        return runCatching {
            val request = Request.Builder()
                .url(normalized)
                .header("User-Agent", "Mozilla/5.0 (Android) VerlezzaVision/1.0")
                .get()
                .build()
            (if(quick) shortProbe else client).newCall(request).execute().use { response ->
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
