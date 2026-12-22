package com.streamflixreborn.streamflix.providers

import java.net.URI

internal object Lab212Navigation {
    private fun secure(link:String):URI? = runCatching {
        val u=URI(link)
        require(u.scheme=="https" && u.host!=null && u.rawUserInfo==null && u.port in listOf(-1,443))
        require(!u.rawAuthority.contains('%') && !link.contains('\\'))
        u
    }.getOrNull()

    private fun relay(u:URI)=u.host.lowercase() in setOf("uprot.net","www.uprot.net")

    fun allowed(link:String,start:String,original:String?):Boolean {
        val next=secure(link) ?: return false
        if(Lab211Web.allowed(link,original)) return true
        val first=secure(start) ?: return false
        if(relay(first) && Lab210Page.allowed(start) && relay(next)) return true
        val title=original?.let { secure(it) } ?: return false
        return title.host.equals(next.host,true) &&
            title.rawPath.trimEnd('/')==next.rawPath.trimEnd('/')
    }

    fun browser(start:String):String {
        require(secure(start)!=null && Lab210Page.allowed(start))
        return start
    }

    fun warning(link:String):String {
        val host=secure(link)?.host ?: return "Indirizzo non valido o non HTTPS"
        return "Dominio bloccato · "+host+" · Browser apre il link iniziale"
    }
}
