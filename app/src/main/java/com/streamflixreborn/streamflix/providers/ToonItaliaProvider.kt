package com.streamflixreborn.streamflix.providers

import com.streamflixreborn.streamflix.models.*
import com.streamflixreborn.streamflix.adapters.AppAdapter
import com.streamflixreborn.streamflix.utils.DnsResolver
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import okhttp3.*
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import java.net.URI
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

object ToonItaliaProvider:EndpointManagedProvider {
    override val name="ToonItalia"
    override val language="it"
    override val builtInBaseUrl=ToonItaliaCatalog.root
    override val baseUrl get()=ProviderEndpointRegistry.effectiveBaseUrl(name,builtInBaseUrl)
    override val logo get()=baseUrl+"/favicon.ico"
    private val client by lazy { OkHttpClient.Builder().dns(DnsResolver.doh).followRedirects(false)
        .callTimeout(8,TimeUnit.SECONDS).build() }
    private val slots=Semaphore(4)
    private val seriesPages=java.util.concurrent.ConcurrentHashMap<Int,Int>()
    private val cache=java.util.concurrent.ConcurrentHashMap<String,Pair<Long,Document>>()
    override fun onEndpointSelectionChanged() { cache.clear(); seriesPages.clear() }
    private suspend fun document(url:String):Document = withContext(Dispatchers.IO) {
        cache[url]?.takeIf { System.currentTimeMillis()-it.first in 0L..300000L }?.let { return@withContext it.second }
        slots.withPermit {
            var target=url
            repeat(5) {
                require(ToonItaliaCatalog.valid(target)) { "ToonItalia · Indirizzo esterno" }
                val request=Request.Builder().url(target).header("Accept","text/html").build()
                client.newCall(request).execute().use { r ->
                    if(r.isRedirect) {
                        val location=requireNotNull(r.header("Location"))
                        target=URI(target).resolve(location).toString()
                    } else {
                        if(!r.isSuccessful) throw java.io.IOException("ToonItalia HTTP "+r.code)
                        val doc=Jsoup.parse(r.body?.string().orEmpty(),target)
                        if(cache.size>=80) cache.clear()
                        cache[url]=System.currentTimeMillis() to doc
                        return@withPermit doc
                    }
                }
            }
            error("ToonItalia · Troppi reindirizzamenti")
        }
    }
    suspend fun indexAt(address:String):String? {
        if(!ToonItaliaCatalog.valid(address)) return null
        val doc=document(address.trimEnd('/')+"/")
        if(!ToonItaliaCatalog.index(doc)) return null
        val location=URI(doc.location())
        return "https://"+location.host
    }
    private fun show(doc:Document,card:ToonItaliaCatalog.Card):Show? {
        val rows=ToonItaliaCatalog.rows(doc)
        if(rows.isEmpty() && doc.selectFirst("article h1,.entry-title,h1") == null) return null
        val title=doc.selectFirst("h1.entry-title,article h1,h1")?.text()?.takeIf { it.isNotBlank() } ?: card.title
        if(Regex("(?i)sub[ .-]*ita").containsMatchIn(title)) return null
        val poster=card.image ?: doc.selectFirst("meta[property=og:image]")?.absUrl("content")?.takeIf { it.isNotBlank() }
            ?: ToonItaliaCatalog.image(doc.selectFirst(".entry-content,article") ?: doc)
        val overview=doc.selectFirst("meta[name=description]")?.attr("content")
        val seasons=rows.filter { it.season>0 }.map { it.season }.distinct().sorted()
        return if(seasons.isEmpty()) Movie(id=card.id,title=title,poster=poster,overview=overview,providerName=name)
            else TvShow(id=card.id,title=title,poster=poster,overview=overview,
                seasons=seasons.map { Season(id=card.id+"#s"+it,number=it) })
    }
    private val gate=Semaphore(1)
    suspend fun verifiedRoot():String? = gate.withPermit { chooseRoot() }
    private suspend fun chooseRoot():String? {
        val configured=baseUrl.trimEnd('/')
        if(ProviderEndpointRegistry.manualEndpoint(name)!=null) return configured
        for(root in listOf(configured,ToonItaliaCatalog.root,ToonItaliaCatalog.alternate).distinct()) {
            val found=try { indexAt(root) }
                catch(e:CancellationException) { throw e }
                catch(e:Exception) {
                    if(Lab204Catalog.is451(e)) throw e
                    null
                } ?: continue
            if(found!=configured) ProviderEndpointRegistry.rememberToonItalia(configured,found)
            return found
        }
        return null
    }
    private suspend fun listing(page:Int,query:String="",path:String=""):List<Show> = coroutineScope {
        require(page>0)
        val root=(verifiedRoot() ?: throw java.io.IOException("ToonItalia · Nessun catalogo riconosciuto su .xyz o .space"))+"/"
        val suffix=if(page==1) "" else "page/$page/"
        val search=if(query.isBlank()) "" else "?s="+URLEncoder.encode(query.trim(),"UTF-8")
        val doc=document(root+path+suffix+search)
        if(page>1 && !URI(doc.location()).path.contains("/page/$page/")) return@coroutineScope emptyList()
        val cards=ToonItaliaCatalog.cards(doc).ifEmpty {
            if(doc.selectFirst("h1")!=null && ToonItaliaCatalog.rows(doc).isNotEmpty())
                listOf(ToonItaliaCatalog.Card(doc.location(),doc.selectFirst("h1")!!.text(),null)) else emptyList()
        }
        cards.map { card -> async {
            try { show(document(card.id),card) }
            catch(e:CancellationException) { throw e }
            catch(e:java.io.IOException) { if(e.message?.contains("451")==true) throw e else null }
        } }.awaitAll().filterNotNull()
    }
    override suspend fun getHome():List<Category> {
        val all=listing(1)
        if(all.isEmpty()) error("ToonItalia · Nessuna scheda riconosciuta su "+baseUrl)
        return listOf(Category("Ultime uscite",all),Category("Serie",all.filterIsInstance<TvShow>()),
            Category("Film",all.filterIsInstance<Movie>())).filter { it.list.isNotEmpty() }
    }
    override suspend fun search(query:String,page:Int):List<AppAdapter.Item> = listing(page,query)
    override suspend fun getMovies(page:Int):List<Movie> = listing(page,path="film-anime/").filterIsInstance<Movie>()
    override suspend fun getTvShows(page:Int):List<TvShow> {
        require(page>0)
        var batch=seriesPages.keys.filter { it<page }.maxOrNull() ?: 0
        var index=(seriesPages[batch] ?: 0)+1
        val visited=hashSetOf<String>()
        while(true) {
            val current=listing(index++)
            if(current.isEmpty()) return emptyList()
            val series=current.filterIsInstance<TvShow>()
            if(series.isNotEmpty()) {
                if(!visited.add(series.first().id)) return emptyList()
                batch++
                seriesPages[batch]=index-1
                if(batch==page) return series
            } else if(!visited.add((current.first() as Movie).id)) return emptyList()
        }
    }
    private suspend fun details(id:String):Show {
        val url=id.substringBefore('#')
        return requireNotNull(show(document(url),ToonItaliaCatalog.Card(url,"ToonItalia",null))) { "ToonItalia · Scheda non disponibile" }
    }
    override suspend fun getMovie(id:String)=details(id) as Movie
    override suspend fun getTvShow(id:String)=details(id) as TvShow
    override suspend fun getEpisodesBySeason(seasonId:String):List<Episode> {
        val s=seasonId.substringAfterLast("#s").toInt()
        return ToonItaliaCatalog.rows(document(seasonId.substringBefore('#'))).filter { it.season==s }
            .map { it.number }.distinct().sorted().map { Episode(id=seasonId+"e"+it,number=it,title="Episodio "+it) }
    }
    override suspend fun getGenre(id:String,page:Int)=Genre(id=id,name=id,shows=listing(page,id))
    override suspend fun getPeople(id:String,page:Int)=People(id=id,name=id,image=null)
    override suspend fun getServers(id:String,videoType:Video.Type):List<Video.Server> {
        val ep=videoType as? Video.Type.Episode
        val page=id.substringBefore('#')
        cache.remove(page)
        val rows=ToonItaliaCatalog.rows(document(page))
        return ToonItaliaCatalog.select(rows,ep?.season?.number ?: 0,ep?.number ?: 0).map(Lab201Playback::server).ifEmpty { throw java.io.IOException("ToonItalia · Scheda letta, nessun link streaming riconosciuto per questa selezione") }
    }
    override suspend fun getVideo(server:Video.Server)=Lab201Playback.video(server)
}
