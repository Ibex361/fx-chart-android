package io.github.ibex361.zigzag

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.webkit.WebResourceRequest
import android.webkit.WebResourceError
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread

/** Hosts the chart page. The page is the web app's own, served by the engine at http://127.0.0.1:PORT, so nothing in it changes. */
class MainActivity : Activity() {
    private lateinit var web: WebView
    private lateinit var waiting: LinearLayout
    private lateinit var message: TextView
    private val generation = AtomicInteger()
    private var port = Schema.DEFAULT_PORT
    private var shown = false
    private var expiredMode = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Trial.expired(this)) { showExpired(); return }
        if (intent?.action == ACTION_OPEN_SETTINGS) {
            startActivity(Intent(this, SettingsActivity::class.java))
        }
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        }
        buildUi()
        EngineGuard.reset(this) // opening the app is a fresh start after any crash loop
        waitForEngine()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (expiredMode) return
        setIntent(intent)
        if (intent.action == ACTION_OPEN_SETTINGS) startActivity(Intent(this, SettingsActivity::class.java))
        else waitForEngine() // e.g. back from settings: the port may have changed
    }

    override fun onStart() {
        super.onStart()
        if (expiredMode) return
        if (Trial.expired(this)) { stopService(Intent(this, EngineService::class.java)); recreate(); return }
        startEngine() // idempotent; also revives the engine if Android ended it
    }

    private fun startEngine() {
        try {
            EngineService.start(this)
        } catch (t: Throwable) {
            message.text = "Could not start the engine: ${t.message}"
        }
    }

    /** Trial build past its date: nothing runs, the person is told why. */
    private fun showExpired() {
        expiredMode = true
        stopService(Intent(this, EngineService::class.java))
        val text = TextView(this).apply {
            setTextColor(Color.parseColor("#d1d4dc")); textSize = 18f; gravity = Gravity.CENTER
            text = "This trial version ended on ${Trial.endsText(this@MainActivity)}.\n\nAsk for a newer version to keep using FX Chart."
            setPadding(48, 48, 48, 48)
        }
        setContentView(FrameLayout(this).apply {
            setBackgroundColor(BG)
            addView(text, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        })
    }

    private fun buildUi() {
        val root = FrameLayout(this).apply { setBackgroundColor(BG) }
        web = WebView(this).apply {
            setBackgroundColor(BG)
            overScrollMode = View.OVER_SCROLL_NEVER
            settings.apply {
                javaScriptEnabled = true
                domStorageEnabled = true // localStorage and IndexedDB: the page's caches
                allowFileAccess = false
                allowContentAccess = false
                setSupportZoom(false)
                builtInZoomControls = false
                cacheMode = WebSettings.LOAD_DEFAULT
                mediaPlaybackRequiresUserGesture = true
            }
            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                    val u = request.url
                    if (u.host == "127.0.0.1" && u.port == port) return false
                    try { startActivity(Intent(Intent.ACTION_VIEW, u)) } catch (_: Exception) {}
                    return true
                }

                override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                    if (request.isForMainFrame) {
                        shown = false
                        web.visibility = View.INVISIBLE
                        waiting.visibility = View.VISIBLE
                        message.text = "Lost the engine (${error.description}). Trying again…"
                        waitForEngine()
                    }
                }
            }
            visibility = View.INVISIBLE
        }
        message = TextView(this).apply {
            setTextColor(Color.parseColor("#d1d4dc")); textSize = 16f; gravity = Gravity.CENTER
            text = "Starting the chart engine…"
        }
        val settingsBtn = Button(this).apply {
            text = "Settings"
            setOnClickListener { startActivity(Intent(this@MainActivity, SettingsActivity::class.java)) }
        }
        waiting = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(48, 48, 48, 48)
            addView(message)
            addView(settingsBtn)
        }
        root.addView(web, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        root.addView(waiting, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        setContentView(root)
    }

    /** Polls the engine's port in the background and loads the page once it answers. */
    private fun waitForEngine() {
        val mine = generation.incrementAndGet()
        port = SecretStore(this).port()
        val url = "http://127.0.0.1:$port/"
        thread(name = "engine-wait", isDaemon = true) {
            val until = System.currentTimeMillis() + 90_000
            while (generation.get() == mine && System.currentTimeMillis() < until) {
                if (Trial.expired(this)) { runOnUiThread { if (!isDestroyed) recreate() }; return@thread }
                if (answers(url)) {
                    runOnUiThread {
                        if (generation.get() != mine || isDestroyed) return@runOnUiThread
                        if (!shown) {
                            shown = true
                            web.loadUrl(url)
                            web.visibility = View.VISIBLE
                            waiting.visibility = View.GONE
                        }
                    }
                    return@thread
                }
                Thread.sleep(500)
            }
            if (generation.get() == mine) runOnUiThread {
                message.text = "The engine did not start. Check Settings, or look at the Chart engine notification."
            }
        }
    }

    private fun answers(url: String): Boolean = try {
        (URL(url).openConnection() as HttpURLConnection).run {
            connectTimeout = 500; readTimeout = 1500
            try { responseCode == 200 } finally { disconnect() }
        }
    } catch (_: Exception) {
        false
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (shown && web.canGoBack()) web.goBack() else moveTaskToBack(true)
    }

    override fun onDestroy() {
        generation.incrementAndGet()
        if (::web.isInitialized) web.destroy()
        super.onDestroy()
    }

    companion object {
        const val ACTION_OPEN_SETTINGS = "io.github.ibex361.zigzag.OPEN_SETTINGS"
        private val BG = Color.parseColor("#131722")
    }
}
