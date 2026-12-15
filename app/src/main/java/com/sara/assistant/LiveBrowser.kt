package com.sara.assistant

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.webkit.CookieManager
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * v9.21: SARA ka apna chhota browser.
 * Ek hi WebView jo app chalte waqt zinda rehta hai (naya nahi banta, login/cookies yaad rehte hain).
 * Dashboard ke "Live Workspace" card mein yahi dikhta hai, aur "Poori screen" par bhi wahi.
 * Sab kuch UI thread par. JavaScript ON, cookies ON. Koi nayi permission nahi (INTERNET pehle se hai).
 */
object LiveBrowser {
    private val hd = Handler(Looper.getMainLooper())
    private var wv: WebView? = null

    @Volatile private var curUrl = ""
    @Volatile private var curTitle = ""
    @Volatile private var pendingUrl = ""
    @Volatile private var requested = ""
    @Volatile private var loading = false
    /** page / title badalne par barhta hai (UI refresh ke liye) */
    @Volatile var rev = 0
    /** aakhri baar browser khola gaya (jab "Abhi: ..." line dikhani ho) */
    @Volatile var openedAt = 0L

    /** adhoora address bhi theek: "youtube.com" -> https://youtube.com, plain lafz -> Google search */
    fun fixed(u: String): String {
        val t = u.trim()
        if (t.isEmpty()) return ""
        return when {
            t.startsWith("http://") || t.startsWith("https://") || t.startsWith("file://") || t.startsWith("about:") -> t
            t.startsWith("localhost") || t.startsWith("127.0.0.1") -> "http://$t"
            t.contains(" ") || !t.contains(".") -> "https://www.google.com/search?q=" + android.net.Uri.encode(t)
            else -> "https://$t"
        }
    }

    /** WebView ek hi baar banta hai. UI thread par call karo (MainActivity se). */
    @SuppressLint("SetJavaScriptEnabled")
    fun view(ctx: Context): WebView {
        wv?.let { return it }
        val w = WebView(ctx.applicationContext)
        try {
            val s = w.settings
            s.javaScriptEnabled = true
            s.domStorageEnabled = true
            s.databaseEnabled = true
            s.loadsImagesAutomatically = true
            s.useWideViewPort = true
            s.loadWithOverviewMode = true
            s.javaScriptCanOpenWindowsAutomatically = false
            s.mediaPlaybackRequiresUserGesture = true
            s.mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
        } catch (_: Throwable) { }
        try {
            val cm = CookieManager.getInstance()
            cm.setAcceptCookie(true)
            cm.setAcceptThirdPartyCookies(w, true)
        } catch (_: Throwable) { }
        w.webViewClient = object : WebViewClient() {
            override fun onPageStarted(v: WebView?, u: String?, fav: Bitmap?) {
                super.onPageStarted(v, u, fav)
                if (u != null) curUrl = u
                loading = true
                rev++
            }

            override fun onPageFinished(v: WebView?, u: String?) {
                super.onPageFinished(v, u)
                if (u != null) curUrl = u
                curTitle = try { v?.title?.toString() ?: "" } catch (_: Throwable) { "" }
                loading = false
                rev++
            }

            override fun onRenderProcessGone(v: WebView?, d: RenderProcessGoneDetail?): Boolean {
                try { (v?.parent as? android.view.ViewGroup)?.removeView(v) } catch (_: Throwable) { }
                if (wv === v) wv = null
                return true
            }
        }
        w.webChromeClient = object : WebChromeClient() {
            override fun onReceivedTitle(v: WebView?, t: String?) {
                if (!t.isNullOrBlank()) { curTitle = t; rev++ }
            }
        }
        w.setBackgroundColor(0xFF0A0820.toInt())
        wv = w
        val p = pendingUrl
        if (p.isNotBlank()) { pendingUrl = ""; try { w.loadUrl(p) } catch (_: Throwable) { } }
        return w
    }

    /** pehle se bana WebView (agar bana hai) */
    fun existing(): WebView? = wv

    /** koi bhi site kholo (background thread se bhi theek) */
    fun open(u: String) {
        val a = fixed(u)
        if (a.isEmpty()) return
        openedAt = System.currentTimeMillis()
        requested = a
        pendingUrl = a
        hd.post {
            val w = wv
            if (w == null) { pendingUrl = a; return@post }
            pendingUrl = ""
            try { w.loadUrl(a) } catch (_: Throwable) { }
            rev++
        }
    }

    fun currentUrl(): String = curUrl
    fun title(): String = curTitle
    fun isLoading(): Boolean = loading

    /** saaf naam: page ka title, warna domain ("youtube.com/watch" -> youtube.com) */
    fun label(): String {
        val t = curTitle.trim()
        if (t.isNotEmpty()) return if (t.length > 46) t.take(46) + "..." else t
        val u = curUrl.ifBlank { requested }
        if (u.isBlank()) return ""
        val host = try { android.net.Uri.parse(u).host ?: "" } catch (_: Throwable) { "" }
        return if (host.isNotBlank()) host.removePrefix("www.") else u.take(46)
    }

    fun hasPage(): Boolean = curUrl.isNotBlank() || pendingUrl.isNotBlank() || requested.isNotBlank()

    /** page ka text (evaluateJavascript). BACKGROUND thread se call karo; ~1 s ki had. */
    fun readText(): String {
        if (Looper.myLooper() == Looper.getMainLooper()) return ""
        val w = wv ?: return ""
        val latch = CountDownLatch(1)
        val out = java.util.concurrent.atomic.AtomicReference("")
        hd.post {
            try {
                w.evaluateJavascript("(function(){try{return (document.body&&document.body.innerText)||''}catch(e){return ''}})()") { v ->
                    out.set(unquote(v)); latch.countDown()
                }
            } catch (_: Throwable) { latch.countDown() }
        }
        try { latch.await(900, TimeUnit.MILLISECONDS) } catch (_: Throwable) { }
        return out.get().take(4000)
    }

    /** page ka text, natija UI thread par (callback) */
    fun readTextAsync(cb: (String) -> Unit) {
        val w = wv
        if (w == null) { cb(""); return }
        hd.post {
            try {
                w.evaluateJavascript("(function(){try{return (document.body&&document.body.innerText)||''}catch(e){return ''}})()") { v ->
                    cb(unquote(v).take(4000))
                }
            } catch (_: Throwable) { cb("") }
        }
    }

    /** evaluateJavascript JSON string ("...\n...") ko asli text banao */
    private fun unquote(v: String?): String {
        if (v == null || v == "null" || v == "undefined") return ""
        return try { org.json.JSONArray("[$v]").optString(0) } catch (_: Throwable) { v }
    }
}
