package com.streamflixreborn.streamflix.fragments.player

import android.app.Dialog
import android.content.Context
import android.graphics.Color
import android.view.View
import android.view.ViewGroup
import android.webkit.*
import android.widget.*
import com.streamflixreborn.streamflix.providers.Lab210Page

/** User-operated web player. No JS bridge, automatic clicks or media interception. */
internal class Lab210WebPlayer(context:Context):Dialog(context,android.R.style.Theme_Material_NoActionBar_Fullscreen) {
    private val page=WebView(context)
    private val status=TextView(context)
    private val layout=FrameLayout(context)
    private var custom:View?=null
    private var callback:WebChromeClient.CustomViewCallback?=null
    private var disposed=false

    private fun inline() {
        val old=custom ?: return
        layout.removeView(old)
        custom=null
        val cb=callback
        callback=null
        cb?.onCustomViewHidden()
    }

    @android.annotation.SuppressLint("SetJavaScriptEnabled")
    fun open(url:String) {
        require(Lab210Page.allowed(url))
        val bar=LinearLayout(context)
        val close=Button(context).apply {
            text="Torna all’app"
            setOnClickListener { dismiss() }
        }
        status.setTextColor(Color.WHITE)
        status.text="  Lettore web · "+android.net.Uri.parse(url).host
        bar.addView(close)
        bar.addView(status,LinearLayout.LayoutParams(0,-2,1f))
        val panel=LinearLayout(context).apply {
            orientation=LinearLayout.VERTICAL
            setBackgroundColor(Color.BLACK)
            addView(bar)
            addView(page,LinearLayout.LayoutParams(-1,0,1f))
        }
        layout.addView(panel)
        setContentView(layout)
        page.settings.apply {
            allowFileAccess=false
            allowContentAccess=false
            mixedContentMode=WebSettings.MIXED_CONTENT_NEVER_ALLOW
            javaScriptCanOpenWindowsAutomatically=false
            setSupportMultipleWindows(true)
            mediaPlaybackRequiresUserGesture=true
            domStorageEnabled=true
            javaScriptEnabled=true
        }
        CookieManager.getInstance().setAcceptThirdPartyCookies(page,false)
        page.setDownloadListener { _,_,_,_,_ -> status.text="Download non supportato" }
        page.webViewClient=object:WebViewClient() {
            override fun shouldOverrideUrlLoading(view:WebView,request:WebResourceRequest):Boolean {
                if(!request.isForMainFrame) return request.url.scheme!="https"
                return !Lab210Page.allowed(request.url.toString())
            }
            @Deprecated("Android legacy")
            override fun shouldOverrideUrlLoading(view:WebView,url:String)=!Lab210Page.allowed(url)
            override fun onPageStarted(view:WebView,url:String,icon:android.graphics.Bitmap?) {
                if(!Lab210Page.allowed(url)) {
                    view.stopLoading()
                    status.text="Navigazione esterna disattivata"
                } else status.text="  Lettore web · "+android.net.Uri.parse(url).host
            }
            override fun onReceivedHttpError(view:WebView,request:WebResourceRequest,response:WebResourceResponse) {
                if(request.isForMainFrame) status.text="  Risposta del sito · HTTP "+response.statusCode
            }
            override fun onReceivedError(view:WebView,request:WebResourceRequest,error:WebResourceError) {
                if(request.isForMainFrame) status.text="  Impossibile aprire la pagina · "+error.errorCode
            }
        }
        page.webChromeClient=object:WebChromeClient() {
            override fun onShowCustomView(view:View,cb:WebChromeClient.CustomViewCallback) {
                if(custom!=null) { cb.onCustomViewHidden(); return }
                custom=view
                callback=cb
                layout.addView(view,FrameLayout.LayoutParams(-1,-1))
                view.requestFocus()
            }
            override fun onHideCustomView() { inline() }
        }
        show()
        window?.setLayout(ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.MATCH_PARENT)
        page.isFocusable=true
        page.requestFocus()
        page.loadUrl(url)
    }
    @Deprecated("Dialog back")
    override fun onBackPressed() {
        if(custom!=null) inline() else dismiss()
    }
    override fun dismiss() {
        if(!disposed) {
            disposed=true
            inline()
            page.stopLoading()
            (page.parent as? ViewGroup)?.removeView(page)
            page.destroy()
        }
        super.dismiss()
    }
}
