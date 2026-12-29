package com.quiztv.tv

import android.app.Activity
import android.graphics.Color
import android.net.http.SslError
import android.os.Bundle
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import android.webkit.SslErrorHandler
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast

/**
 * Quiz TV pour Android TV : lance directement le jeu heberge sur GitHub Pages
 * en plein ecran. Les joueurs rejoignent la partie depuis leur telephone en
 * scannant le QR code affiche par la page sur la television.
 */
class MainActivity : Activity() {

    private lateinit var webView: WebView
    private lateinit var overlay: LinearLayout
    private lateinit var statusText: TextView
    private lateinit var retryButton: Button
    private var pageLoaded = false
    private var lastBackPress = 0L

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        hideSystemBars()

        val root = FrameLayout(this)
        root.setBackgroundColor(Color.parseColor("#12082E"))

        webView = WebView(this)
        webView.setBackgroundColor(Color.parseColor("#12082E"))
        webView.isFocusable = true
        webView.isFocusableInTouchMode = true
        root.addView(
            webView,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )

        overlay = LinearLayout(this)
        overlay.orientation = LinearLayout.VERTICAL
        overlay.gravity = Gravity.CENTER
        overlay.setBackgroundColor(Color.parseColor("#12082E"))
        overlay.setPadding(64, 48, 64, 48)

        val title = TextView(this)
        title.text = "🎉 Quiz TV"
        title.textSize = 44f
        title.setTextColor(Color.WHITE)
        title.gravity = Gravity.CENTER
        overlay.addView(title)

        statusText = TextView(this)
        statusText.text = "Chargement du jeu…"
        statusText.textSize = 20f
        statusText.setTextColor(Color.parseColor("#D9D2FF"))
        statusText.gravity = Gravity.CENTER
        val statusParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        )
        statusParams.topMargin = 24
        overlay.addView(statusText, statusParams)

        retryButton = Button(this)
        retryButton.text = "Réessayer"
        retryButton.textSize = 20f
        retryButton.visibility = View.GONE
        retryButton.setOnClickListener { loadGame() }
        val retryParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        )
        retryParams.topMargin = 32
        overlay.addView(retryButton, retryParams)

        root.addView(
            overlay,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )

        setContentView(root)
        setupWebView()
        loadGame()
    }

    private fun setupWebView() {
        val settings = webView.settings
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true
        settings.databaseEnabled = true
        // Musique et sons du jeu des l'ouverture, sans geste prealable.
        settings.mediaPlaybackRequiresUserGesture = false
        settings.loadWithOverviewMode = true
        settings.useWideViewPort = true
        settings.setSupportZoom(false)
        settings.builtInZoomControls = false
        settings.displayZoomControls = false
        settings.cacheMode = WebSettings.LOAD_DEFAULT
        settings.allowFileAccess = false
        settings.allowContentAccess = false
        settings.javaScriptCanOpenWindowsAutomatically = false
        settings.setSupportMultipleWindows(false)
        settings.userAgentString = settings.userAgentString + " QuizTVAndroidTV/1.0"

        webView.webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                if (!pageLoaded) {
                    statusText.text = "Chargement du jeu… " + newProgress + " %"
                }
            }
        }

        webView.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(
                view: WebView?,
                request: WebResourceRequest?
            ): Boolean {
                val url = request?.url ?: return true
                // On reste dans le jeu : seule la page GitHub Pages est ouverte.
                return url.host != GAME_HOST
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                pageLoaded = true
                overlay.visibility = View.GONE
                view?.evaluateJavascript(REMOTE_NAV_JS, null)
                view?.requestFocus()
            }

            override fun onReceivedError(
                view: WebView?,
                request: WebResourceRequest?,
                error: WebResourceError?
            ) {
                if (request?.isForMainFrame == true) {
                    showError()
                }
            }

            override fun onReceivedHttpError(
                view: WebView?,
                request: WebResourceRequest?,
                errorResponse: WebResourceResponse?
            ) {
                if (request?.isForMainFrame == true &&
                    (errorResponse?.statusCode ?: 0) >= 400
                ) {
                    showError()
                }
            }

            override fun onReceivedSslError(
                view: WebView?,
                handler: SslErrorHandler?,
                error: SslError?
            ) {
                handler?.cancel()
                showError()
            }
        }
    }

    private fun loadGame() {
        pageLoaded = false
        overlay.visibility = View.VISIBLE
        retryButton.visibility = View.GONE
        statusText.text = "Chargement du jeu…"
        webView.loadUrl(GAME_URL)
    }

    private fun showError() {
        pageLoaded = false
        overlay.visibility = View.VISIBLE
        statusText.text = "Impossible de charger Quiz TV.\n" +
            "Verifie que la television est connectee a Internet, puis reessaie."
        retryButton.visibility = View.VISIBLE
        retryButton.requestFocus()
    }

    private fun hideSystemBars() {
        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility =
            View.SYSTEM_UI_FLAG_FULLSCREEN or
                View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
                View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or
                View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
                View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION or
                View.SYSTEM_UI_FLAG_LAYOUT_STABLE
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) hideSystemBars()
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (keyCode == KeyEvent.KEYCODE_MENU) {
            Toast.makeText(this, "Rechargement de Quiz TV…", Toast.LENGTH_SHORT).show()
            loadGame()
            return true
        }
        if (keyCode == KeyEvent.KEYCODE_BACK) {
            val now = System.currentTimeMillis()
            if (now - lastBackPress < 2000L) {
                finish()
            } else {
                lastBackPress = now
                Toast.makeText(
                    this,
                    "Appuie encore sur Retour pour quitter Quiz TV",
                    Toast.LENGTH_SHORT
                ).show()
            }
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    override fun onPause() {
        webView.onPause()
        super.onPause()
    }

    override fun onResume() {
        super.onResume()
        webView.onResume()
        hideSystemBars()
    }

    override fun onDestroy() {
        webView.stopLoading()
        webView.destroy()
        super.onDestroy()
    }

    companion object {
        private const val GAME_HOST = "mathieujallois-oss.github.io"
        private const val GAME_URL = "https://mathieujallois-oss.github.io/Quiz-TV/"

        /**
         * Navigation a la telecommande : les fleches deplacent un cadre jaune
         * bien visible de bouton en bouton, OK valide. La page a ete pensee
         * pour le tactile, ce script la rend pilotable au D-pad.
         */
        private val REMOTE_NAV_JS = """
            (function(){
              if(window.__quizTvRemote) return;
              window.__quizTvRemote = true;
              var style = document.createElement('style');
              style.textContent = ':focus{outline:4px solid #FFD60A !important;' +
                'outline-offset:2px;' +
                'box-shadow:0 0 0 7px rgba(255,214,10,.40) !important;}';
              document.head.appendChild(style);
              function items(){
                var els = [].slice.call(document.querySelectorAll(
                  'button,input,select,textarea,a[href],[onclick],[role=button]'));
                return els.filter(function(e){
                  var r = e.getBoundingClientRect();
                  var s = getComputedStyle(e);
                  return r.width > 8 && r.height > 8 &&
                    s.display !== 'none' && s.visibility !== 'hidden' &&
                    !e.disabled;
                });
              }
              function prepare(){
                items().forEach(function(e){
                  if(!e.hasAttribute('tabindex')) e.setAttribute('tabindex','0');
                });
              }
              function autoFocus(){
                var cur = document.activeElement;
                if(cur && cur !== document.body &&
                   items().indexOf(cur) >= 0) return;
                var wanted = ['creer la partie','lancer la partie',
                  'demarrer','commencer','question suivante','rejouer'];
                var list = items();
                for(var i = 0; i < wanted.length; i++){
                  for(var j = 0; j < list.length; j++){
                    var label = (list[j].textContent || '')
                      .toLowerCase().normalize('NFD')
                      .replace(/[\u0300-\u036f]/g, '');
                    if(label.indexOf(wanted[i]) >= 0){
                      list[j].focus();
                      return;
                    }
                  }
                }
              }
              prepare();
              autoFocus();
              new MutationObserver(function(){
                prepare();
                autoFocus();
              }).observe(document.body, {childList:true, subtree:true});
              document.addEventListener('keydown', function(ev){
                var k = ev.key;
                if(['ArrowUp','ArrowDown','ArrowLeft','ArrowRight'].indexOf(k) < 0) return;
                var list = items();
                if(!list.length) return;
                var cur = document.activeElement;
                if(list.indexOf(cur) < 0){
                  list[0].focus();
                  ev.preventDefault();
                  return;
                }
                var r = cur.getBoundingClientRect();
                var cx = r.left + r.width / 2;
                var cy = r.top + r.height / 2;
                var best = null;
                var bestScore = 1e18;
                list.forEach(function(e){
                  if(e === cur) return;
                  var q = e.getBoundingClientRect();
                  var dx = (q.left + q.width / 2) - cx;
                  var dy = (q.top + q.height / 2) - cy;
                  var ok = false;
                  var primary = 0;
                  var secondary = 0;
                  if(k === 'ArrowRight' && dx > 8){ ok = true; primary = dx; secondary = Math.abs(dy); }
                  if(k === 'ArrowLeft' && dx < -8){ ok = true; primary = -dx; secondary = Math.abs(dy); }
                  if(k === 'ArrowDown' && dy > 8){ ok = true; primary = dy; secondary = Math.abs(dx); }
                  if(k === 'ArrowUp' && dy < -8){ ok = true; primary = -dy; secondary = Math.abs(dx); }
                  if(ok){
                    var score = primary + secondary * 2.2;
                    if(score < bestScore){ bestScore = score; best = e; }
                  }
                });
                if(best){
                  best.focus();
                  ev.preventDefault();
                }
              }, true);
              document.addEventListener('keydown', function(ev){
                if(ev.key === 'Enter' || ev.key === ' '){
                  var e = document.activeElement;
                  if(e && ['BUTTON','INPUT','SELECT','TEXTAREA','A'].indexOf(e.tagName) < 0){
                    e.click();
                    ev.preventDefault();
                  }
                }
              }, true);
            })();
        """.trimIndent()
    }
}
