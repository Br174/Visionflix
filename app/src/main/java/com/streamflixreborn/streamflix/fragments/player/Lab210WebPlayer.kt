package com.streamflixreborn.streamflix.fragments.player

import com.streamflixreborn.streamflix.providers.Lab204Guarda
import com.streamflixreborn.streamflix.providers.Lab211Web
import android.app.Dialog
import com.streamflixreborn.streamflix.providers.Lab212Navigation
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
    fun open(url:String,original:String?,guarda:Boolean=false) {
        if(guarda) require(original==null && Lab204Guarda.titlePage(url)==url)
        else require(Lab210Page.allowed(url))
        val bar=LinearLayout(context)
        val close=Button(context).apply {
            text="Indietro"
            setOnClickListener { dismiss() }
        }
        status.setTextColor(Color.WHITE)
        status.text="  Lettore web · "+android.net.Uri.parse(url).host
        bar.addView(close,LinearLayout.LayoutParams(0,-2,1f))
        var generation=0
        var failed=false
        fun fail(message:String) {
            failed=true
            status.text=message
        }
        fun check(ticket:Int) {
            if(disposed || failed || generation!=ticket || custom!=null) return
            page.evaluateJavascript("""(function(){
              var b=document.body;
              if(!b) return 'empty';
              if(b.querySelector('video, audio')) return 'media';
              if(b.innerText.trim() || b.querySelector('button, a[href], input, img, iframe')) return 'page';
              return 'empty';
            })()""") { result ->
                if(!disposed && !failed && generation==ticket && custom==null)
                    status.text=Lab211Web.message(result?.trim('"'))
            }
        }
        if(original!=null) bar.addView(Button(context).apply {
            text="Scheda"
            setOnClickListener { page.loadUrl(original); page.requestFocus() }
        },LinearLayout.LayoutParams(0,-2,1f))
        if(!guarda) bar.addView(Button(context).apply {
            text="Browser"
            setOnClickListener {
                try {
                    val target=Lab212Navigation.browser(url)
                    context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW,android.net.Uri.parse(target))
                        .addCategory(android.content.Intent.CATEGORY_BROWSABLE))
                    page.onPause()
                    dismiss()
                } catch (_:android.content.ActivityNotFoundException) {
                    fail("Nessun browser disponibile")
                } catch (_:SecurityException) { fail("Browser non accessibile") }
            }
        },LinearLayout.LayoutParams(0,-2,1f))
        status.setPadding(12,2,12,4)
        val panel=LinearLayout(context).apply {
            orientation=LinearLayout.VERTICAL
            setBackgroundColor(Color.BLACK)
            addView(bar,LinearLayout.LayoutParams(-1,-2))
            addView(status,LinearLayout.LayoutParams(-1,-2))
            addView(page,LinearLayout.LayoutParams(-1,0,1f))
        }
        layout.addView(panel)
        setContentView(layout)
        page.settings.apply {
            allowFileAccess=false
            allowContentAccess=false
            mixedContentMode=WebSettings.MIXED_CONTENT_NEVER_ALLOW
            javaScriptCanOpenWindowsAutomatically=false
            setSupportMultipleWindows(false)
            useWideViewPort=true
            loadWithOverviewMode=true
            builtInZoomControls=true
            displayZoomControls=false
            mediaPlaybackRequiresUserGesture=true
            domStorageEnabled=true
            javaScriptEnabled=true
        }
        CookieManager.getInstance().setAcceptThirdPartyCookies(page,false)
        page.setDownloadListener { _,_,_,_,_ -> status.text="Download non supportato" }
        fun block(link:String):Boolean {
            if(guarda) {
                if(Lab204Guarda.titlePage(link)==url) return false
            } else if(Lab212Navigation.allowed(link,url,original)) return false
            fail(Lab212Navigation.warning(link))
            return true
        }
        page.webViewClient=object:WebViewClient() {
            override fun shouldOverrideUrlLoading(view:WebView,request:WebResourceRequest):Boolean {
                if(!request.isForMainFrame) return request.url.scheme!="https"
                return block(request.url.toString())
            }
            @Deprecated("Android legacy")
            override fun shouldOverrideUrlLoading(view:WebView,url:String)=block(url)
            override fun onPageStarted(view:WebView,url:String,icon:android.graphics.Bitmap?) {
                generation++
                failed=false
                if(block(url)) {
                    view.stopLoading()

                } else {
                    val ticket=generation
                    status.text="Caricamento · "+android.net.Uri.parse(url).host
                    page.postDelayed({
                        if(!disposed && generation==ticket && !failed && page.progress<100) status.text=Lab211Web.message(null)
                        else check(ticket)
                    },12000)
                }
            }
            override fun onPageFinished(view:WebView,url:String) {
                val ticket=generation
                if(view.url==url && !failed) page.postDelayed({ check(ticket) },1800)
            }
            override fun onReceivedHttpError(view:WebView,request:WebResourceRequest,response:WebResourceResponse) {
                if(request.isForMainFrame) fail("Risposta del sito · HTTP "+response.statusCode)
            }
            override fun onReceivedError(view:WebView,request:WebResourceRequest,error:WebResourceError) {
                if(request.isForMainFrame) fail("Errore di rete · "+error.errorCode)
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
