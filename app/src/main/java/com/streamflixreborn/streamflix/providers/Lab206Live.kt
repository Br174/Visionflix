package com.streamflixreborn.streamflix.providers

import java.io.IOException
import java.util.concurrent.TimeUnit
import okhttp3.*
import okhttp3.HttpUrl.Companion.toHttpUrl
import kotlinx.serialization.json.*

// Live service contract compared against Streamflix Reborn 1.7.261, a942baea.
internal class Lab206Live(client: OkHttpClient, base: String, private val language: String, private val region: String) {
    private val http = client.newBuilder().followRedirects(false).callTimeout(4,TimeUnit.SECONDS).build()
    private val origin = base.toHttpUrl()
    private var expires = 0L
    private var service: HttpUrl? = null

    companion object {
        fun child(root:HttpUrl, path:String):HttpUrl? = root.resolve(path.trimEnd('/')+"/")?.takeIf {
            path.isNotBlank() && it.isHttps && it.host==root.host && it.port==root.port &&
                it.username.isEmpty() && it.password.isEmpty() && it.query==null && it.fragment==null
        }
        fun live(doc: JsonObject):Boolean {
            fun has(key:String,value:String)=(doc[key] as? JsonArray)?.any { (it as? JsonPrimitive)?.content==value }==true
            return (doc["specVersion"]?.jsonPrimitive?.intOrNull ?: 0)>=2 && has("resources","catalog") && has("types","live")
        }
        fun resolved(raw:String):Pair<String,String>? {
            val parsed=Json.parseToJsonElement(raw)
            val top = if(parsed is JsonArray) parsed.firstOrNull() as? JsonObject else parsed as? JsonObject
            if(top==null) return null
            val obj=top["data"] as? JsonObject ?: top["result"] as? JsonObject ?: top
            val url=(obj["url"] as? JsonPrimitive)?.contentOrNull?.takeIf(AdaptiveSourceRules::isPublicHttpUrl) ?: return null
            return (obj["name"] as? JsonPrimitive)?.contentOrNull.orEmpty() to url
        }
        fun <T> page(number:Int,fetch:(Int?)->Pair<List<T>,Int?>):List<T> {
            if(number<1) return emptyList()
            var cursor:Int?=null
            val seen=hashSetOf<Int>()
            for(i in 1..number) {
                val (items,next)=fetch(cursor)
                if(i==number) return items
                if(next==null || next<=0 || !seen.add(next)) break
                cursor=next
            }
            return emptyList()
        }
    }

    private fun read(url:HttpUrl):String? {
        val req=Request.Builder().url(url).header("Accept","application/json").build()
        return try {
            http.newCall(req).execute().use { r ->
                if(r.code in listOf(401,403,451,429)) throw IOException("Vavoo HTTP "+r.code)
                if(r.isSuccessful) r.body?.string() else null
            }
        } catch(e: IOException) {
            if(e.message?.startsWith("Vavoo HTTP")==true) throw e
            null
        }
    }
    private fun manifest(dir:HttpUrl):JsonObject? {
        val raw=read(dir.resolve("mhub-addon.json")!!) ?: return null
        return runCatching { Json.parseToJsonElement(raw).jsonObject }.getOrNull()
    }
    @Synchronized private fun discover():HttpUrl? {
        if(System.nanoTime()<expires && expires!=0L) return service
        val started=System.nanoTime()
        val root=manifest(origin)
        service=when {
            root==null -> null
            live(root) -> origin
            else -> (root["addons"] as? JsonArray)?.take(8)?.firstNotNullOfOrNull { entry ->
                if(System.nanoTime()-started>TimeUnit.SECONDS.toNanos(4)) return@firstNotNullOfOrNull null
                val item=entry as? JsonObject ?: return@firstNotNullOfOrNull null
                if(item["enabled"]?.jsonPrimitive?.booleanOrNull==false) return@firstNotNullOfOrNull null
                val dir=child(origin,item["url"]?.jsonPrimitive?.contentOrNull.orEmpty()) ?: return@firstNotNullOfOrNull null
                dir.takeIf { manifest(dir)?.let(::live)==true }
            }
        }
        expires=System.nanoTime()+TimeUnit.SECONDS.toNanos(if(service==null) 30L else 600L)
        return service
    }
    private fun endpoint(dir:HttpUrl,path:String)=dir.resolve(path)!!.newBuilder()
        .addQueryParameter("language",language).addQueryParameter("region",region)
    fun catalog(query:String,group:String,cursor:Int?):String? {
        val dir=discover() ?: return null
        val builder=endpoint(dir,"catalog/live/channels.json").addQueryParameter("search",query)
            .addQueryParameter("filter[group]",group).addQueryParameter("sort","name")
        if(cursor!=null) builder.addQueryParameter("cursor",cursor.toString())
        return read(builder.build())
    }
    fun resolve(url:String):Pair<String,String>? {
        val dir=discover() ?: return null
        val id=url.removePrefix(origin.toString()+"vavoo-iptv/play/").trimEnd('/')
        val target=if(id.matches(Regex("[0-9]+"))) dir.resolve("play/"+id).toString() else url
        val raw=read(endpoint(dir,"resolve").addQueryParameter("url",target).build()) ?: return null
        return runCatching { resolved(raw) }.getOrNull()
    }
}
