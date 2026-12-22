package com.streamflixreborn.streamflix.providers

import java.net.URI

internal object Lab211Web {
    fun original(id:String?,address:String?):String? = runCatching {
        val link=requireNotNull(id).substringBefore('#')
        val u=URI(link)
        val root=URI(requireNotNull(address))
        require(u.scheme=="https" && root.scheme=="https" && u.host!=null && u.host.equals(root.host,true))
        require(u.userInfo==null && u.port in listOf(-1,443) && root.port in listOf(-1,443))
        require(u.path.length>1)
        link
    }.getOrNull()

    fun allowed(link:String,original:String?)=Lab210Page.allowed(link) || (original!=null && link==original)

    fun message(state:String?)=when(state) {
        "empty" -> "Pagina vuota · prova Scheda o Browser"
        "media" -> "Lettore presente · seleziona Play"
        "page" -> "Pagina aperta · nessun video rilevato"
        else -> "Caricamento lento · prova Browser"
    }
}
