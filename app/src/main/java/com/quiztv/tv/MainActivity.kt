package com.quiztv.tv

import android.app.Activity
import android.app.AlertDialog
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.graphics.Color
import android.media.AudioAttributes
import android.net.Uri
import android.os.Build
import android.net.http.SslError
import android.os.Bundle
import android.provider.Settings
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import android.webkit.SslErrorHandler
import android.webkit.JavascriptInterface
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
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import kotlin.concurrent.thread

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
    private var updateCheckStarted = false
    private var updateDownloading = false
    private var pendingUpdateUrl: String? = null

    // Synthese vocale native : la WebView Android n'a pas la voix de Chrome,
    // donc l'option "Voix Google" du jeu passe par ce pont (QuizTVNative).
    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var ttsFallbackTried = false
    private var ttsEngineLabel = ""
    private var pendingSpeechText: String? = null
    private var pendingSpeechToken = 0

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
        initTts()
        setupWebView()
        loadGame()
        checkForApkUpdate()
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
        settings.cacheMode = WebSettings.LOAD_NO_CACHE
        settings.allowFileAccess = false
        settings.allowContentAccess = false
        settings.javaScriptCanOpenWindowsAutomatically = false
        settings.setSupportMultipleWindows(false)
        settings.userAgentString = settings.userAgentString + " QuizTVAndroidTV/1.3.1"

        // Pont voix pour la page : window.QuizTVNative.speak(texte, jeton).
        webView.addJavascriptInterface(QuizTtsBridge(), "QuizTVNative")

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
        webView.clearCache(true)
        webView.loadUrl(GAME_URL + "?tv=1&v=" + System.currentTimeMillis())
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
        try { tts?.stop() } catch (e: Exception) { }
        webView.onPause()
        super.onPause()
    }

    override fun onResume() {
        super.onResume()
        webView.onResume()
        hideSystemBars()
        val url = pendingUpdateUrl
        if (url != null && !updateDownloading &&
            packageManager.canRequestPackageInstalls()
        ) {
            pendingUpdateUrl = null
            downloadAndInstallUpdate(url)
        }
    }

    override fun onDestroy() {
        try { tts?.stop() } catch (e: Exception) { }
        try { tts?.shutdown() } catch (e: Exception) { }
        tts = null
        webView.stopLoading()
        webView.destroy()
        super.onDestroy()
    }


    // ------------------------------------------------------------------
    // Voix des questions (option "Voix Google" du jeu).
    //
    // La WebView d'Android TV ne fournit pas speechSynthesis comme Chrome :
    // sans ce pont, l'option restait muette dans l'APK. On utilise donc le
    // TextToSpeech natif d'Android, moteur Google en priorite quand il est
    // installe sur la tele, voix francaise locale en priorite, repli sur le
    // moteur par defaut de la tele sinon.
    // ------------------------------------------------------------------

    private fun initTts() {
        try {
            tts = TextToSpeech(this, { status -> onTtsInit(status, true) },
                "com.google.android.tts")
        } catch (e: Exception) {
            ttsFallbackTried = true
            try {
                tts = TextToSpeech(this) { status -> onTtsInit(status, false) }
            } catch (e2: Exception) {
                tts = null
            }
        }
    }

    private fun onTtsInit(status: Int, googleEngine: Boolean) {
        if (status != TextToSpeech.SUCCESS) {
            if (googleEngine && !ttsFallbackTried) {
                // Moteur Google absent ou en echec : moteur par defaut.
                ttsFallbackTried = true
                try { tts?.shutdown() } catch (e: Exception) { }
                try {
                    tts = TextToSpeech(this) { s2 -> onTtsInit(s2, false) }
                } catch (e: Exception) {
                    tts = null
                    notifyTtsDone(pendingSpeechToken)
                    pendingSpeechText = null
                }
            } else {
                notifyTtsDone(pendingSpeechToken)
                pendingSpeechText = null
            }
            return
        }
        val engine = tts ?: return
        try {
            engine.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            val french = Locale("fr", "FR")
            val langResult = engine.setLanguage(french)
            if (langResult == TextToSpeech.LANG_MISSING_DATA ||
                langResult == TextToSpeech.LANG_NOT_SUPPORTED
            ) {
                // Pas de voix francaise dans ce moteur : on tente l'autre
                // moteur une fois, sinon on parle quand meme (la tele peut
                // proposer le telechargement de la voix dans ses reglages).
                if (googleEngine && !ttsFallbackTried) {
                    ttsFallbackTried = true
                    try { engine.shutdown() } catch (e: Exception) { }
                    tts = TextToSpeech(this) { s2 -> onTtsInit(s2, false) }
                    return
                }
            }
            // Voix francaise locale en priorite (pas de reseau, demarrage net).
            val voices = try { engine.voices } catch (e: Exception) { null }
            val frenchVoices = voices?.filter {
                it.locale?.language == "fr"
            } ?: emptyList()
            val chosen = frenchVoices.sortedWith(
                compareBy(
                    { if (it.isNetworkConnectionRequired) 1 else 0 },
                    { if (it.locale?.country == "FR") 0 else 1 },
                    { -it.quality }
                )
            ).firstOrNull()
            if (chosen != null) {
                try { engine.voice = chosen } catch (e: Exception) { }
            }
            engine.setSpeechRate(0.96f)
            engine.setPitch(1.0f)
            engine.setOnUtteranceProgressListener(object :
                UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) {
                    // Synchro v1.3.1 : la page demarre le chrono de la
                    // question au vrai debut de la lecture, pas avant.
                    notifyTtsStarted(tokenFromUtterance(utteranceId))
                }
                override fun onDone(utteranceId: String?) {
                    notifyTtsDone(tokenFromUtterance(utteranceId))
                }
                @Deprecated("Deprecated in Java")
                override fun onError(utteranceId: String?) {
                    notifyTtsDone(tokenFromUtterance(utteranceId))
                }
                override fun onError(utteranceId: String?, errorCode: Int) {
                    notifyTtsDone(tokenFromUtterance(utteranceId))
                }
            })
        } catch (e: Exception) {
            // Reglages voix impossibles : on parle quand meme avec les defauts.
        }
        ttsEngineLabel = if (googleEngine) {
            "moteur Google, voix francaise"
        } else {
            "voix francaise de la tele"
        }
        ttsReady = true
        val pending = pendingSpeechText
        if (!pending.isNullOrBlank()) {
            pendingSpeechText = null
            speakNative(pending, pendingSpeechToken)
        } else {
            // Prechauffage silencieux : la premiere question ne paie pas
            // le temps de demarrage du moteur et de la voix.
            warmUpTts()
        }
    }

    private fun tokenFromUtterance(utteranceId: String?): Int {
        return utteranceId?.removePrefix("quiz-")?.toIntOrNull() ?: 0
    }

    private fun warmUpTts() {
        val engine = tts ?: return
        if (!ttsReady) return
        try {
            if (!engine.isSpeaking) {
                engine.playSilentUtterance(250L, TextToSpeech.QUEUE_ADD, "quiz-warmup")
            }
        } catch (e: Exception) { }
    }

    private fun notifyTtsStarted(token: Int) {
        if (token <= 0) return
        runOnUiThread {
            try {
                webView.evaluateJavascript(
                    "window.__quizTvTtsStarted && window.__quizTvTtsStarted($token)",
                    null
                )
            } catch (e: Exception) { }
        }
    }

    private fun notifyTtsDone(token: Int) {
        if (token <= 0) return
        runOnUiThread {
            try {
                webView.evaluateJavascript(
                    "window.__quizTvTtsDone && window.__quizTvTtsDone($token)",
                    null
                )
            } catch (e: Exception) { }
        }
    }

    private fun speakNative(text: String, token: Int): Boolean {
        val clean = text.trim()
        if (clean.isEmpty()) return false
        val engine = tts
        if (engine == null) return false
        if (!ttsReady) {
            // Moteur encore en cours d'initialisation : on garde la question
            // en attente, elle sera lue des que la voix est prete.
            pendingSpeechText = clean
            pendingSpeechToken = token
            return true
        }
        return try {
            engine.speak(clean, TextToSpeech.QUEUE_FLUSH, null, "quiz-$token") ==
                TextToSpeech.SUCCESS
        } catch (e: Exception) {
            false
        }
    }

    /** Pont expose a la page du jeu sous le nom window.QuizTVNative. */
    private inner class QuizTtsBridge {
        @JavascriptInterface
        fun speak(text: String, token: Int): Boolean = speakNative(text, token)

        @JavascriptInterface
        fun stop() {
            pendingSpeechText = null
            try { tts?.stop() } catch (e: Exception) { }
        }

        @JavascriptInterface
        fun isReady(): Boolean = ttsReady

        @JavascriptInterface
        fun hasStartCallback(): Boolean = true

        @JavascriptInterface
        fun prepare() {
            // Appele par la page dans le salon, avant la premiere question.
            warmUpTts()
        }

        @JavascriptInterface
        fun engineName(): String = ttsEngineLabel
    }


    // ------------------------------------------------------------------
    // Mise a jour de l'APK lui-meme.
    //
    // Le jeu (questions, ecrans, musique) vit sur GitHub Pages : il se met
    // a jour tout seul a chaque lancement, sans reinstaller l'APK.
    // L'APK, lui, ne change que rarement. Quand une nouvelle version est
    // publiee sur la page du jeu (quiztv-androidtv-update.json + APK, par
    // le workflow GitHub Actions si le secret PAGES_DEPLOY_TOKEN existe),
    // l'application la propose au lancement, la telecharge, verifie le
    // paquet et la version, puis Android demande toujours une confirmation
    // a la telecommande : une application installee hors Play Store ne peut
    // pas se mettre a jour en silence, c'est une protection d'Android.
    // ------------------------------------------------------------------

    @Suppress("DEPRECATION")
    private fun currentVersionCode(): Int {
        return try {
            val info = packageManager.getPackageInfo(packageName, 0)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                info.longVersionCode.toInt()
            } else {
                info.versionCode
            }
        } catch (e: Exception) {
            0
        }
    }

    private fun checkForApkUpdate() {
        if (updateCheckStarted) return
        updateCheckStarted = true
        thread(name = "quiztv-update-check") {
            try {
                val connection = URL(UPDATE_JSON_URL).openConnection()
                    as HttpURLConnection
                connection.connectTimeout = 8000
                connection.readTimeout = 8000
                connection.useCaches = false
                connection.setRequestProperty("Cache-Control", "no-cache")
                if (connection.responseCode != HttpURLConnection.HTTP_OK) {
                    connection.disconnect()
                    return@thread
                }
                val text = connection.inputStream.bufferedReader()
                    .use { it.readText() }
                connection.disconnect()
                val json = JSONObject(text)
                val remoteCode = json.optInt("versionCode", 0)
                val remoteName = json.optString("versionName", "")
                val apkUrl = json.optString("apkUrl", "")
                // On ne telecharge que depuis la page officielle du jeu.
                val hostOk = try {
                    val parsed = URL(apkUrl)
                    parsed.protocol == "https" && parsed.host == GAME_HOST
                } catch (e: Exception) {
                    false
                }
                if (remoteCode > currentVersionCode() && hostOk) {
                    runOnUiThread {
                        if (!isFinishing && !isDestroyed) {
                            showUpdateDialog(remoteName, apkUrl)
                        }
                    }
                }
            } catch (e: Exception) {
                // Pas de reseau ou pas encore de mise a jour publiee :
                // le jeu continue normalement, sans message d'erreur.
            }
        }
    }

    private fun showUpdateDialog(remoteName: String, apkUrl: String) {
        val label = if (remoteName.isNotBlank()) " $remoteName" else ""
        AlertDialog.Builder(this)
            .setTitle("Mise à jour Quiz TV")
            .setMessage(
                "Une nouvelle version$label de l'application télé " +
                    "est disponible. La télécharger et l'installer ? " +
                    "Android demandera une confirmation, puis relance " +
                    "Quiz TV."
            )
            .setPositiveButton("Mettre à jour") { _, _ ->
                if (packageManager.canRequestPackageInstalls()) {
                    downloadAndInstallUpdate(apkUrl)
                } else {
                    // Autorisation unique a accorder dans les reglages,
                    // ensuite la mise a jour reprend toute seule au retour.
                    pendingUpdateUrl = apkUrl
                    Toast.makeText(
                        this,
                        "Autorise Quiz TV à installer des applications, " +
                            "puis reviens dans Quiz TV",
                        Toast.LENGTH_LONG
                    ).show()
                    try {
                        startActivity(
                            Intent(
                                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                                Uri.parse("package:$packageName")
                            )
                        )
                    } catch (e: Exception) {
                        pendingUpdateUrl = null
                    }
                }
            }
            .setNegativeButton("Plus tard", null)
            .show()
    }

    @Suppress("DEPRECATION")
    private fun downloadAndInstallUpdate(apkUrl: String) {
        if (updateDownloading) return
        updateDownloading = true
        Toast.makeText(
            this,
            "Téléchargement de la mise à jour…",
            Toast.LENGTH_LONG
        ).show()
        thread(name = "quiztv-update-download") {
            try {
                val dir = File(cacheDir, "updates")
                if (!dir.exists()) dir.mkdirs()
                val tmp = File(dir, "quiztv-update.apk.tmp")
                val apk = File(dir, "quiztv-update.apk")
                val connection = URL(apkUrl).openConnection()
                    as HttpURLConnection
                connection.connectTimeout = 15000
                connection.readTimeout = 30000
                connection.useCaches = false
                connection.setRequestProperty("Cache-Control", "no-cache")
                if (connection.responseCode != HttpURLConnection.HTTP_OK) {
                    connection.disconnect()
                    throw IllegalStateException("HTTP " + connection.responseCode)
                }
                connection.inputStream.use { input ->
                    tmp.outputStream().use { output -> input.copyTo(output) }
                }
                connection.disconnect()
                if (apk.exists()) apk.delete()
                if (!tmp.renameTo(apk)) {
                    tmp.copyTo(apk, overwrite = true)
                    tmp.delete()
                }
                // Verification avant installation : bon paquet, version
                // plus recente. La signature stable est verifiee par
                // Android lui-meme pendant l'installation.
                val archive = packageManager.getPackageArchiveInfo(apk.path, 0)
                val archiveCode = when {
                    archive == null -> 0
                    Build.VERSION.SDK_INT >= Build.VERSION_CODES.P ->
                        archive.longVersionCode.toInt()
                    else -> archive.versionCode
                }
                if (archive == null || archive.packageName != packageName ||
                    archiveCode <= currentVersionCode()
                ) {
                    throw IllegalStateException("APK de mise a jour invalide")
                }
                installUpdate(apk)
            } catch (e: Exception) {
                runOnUiThread {
                    if (!isFinishing && !isDestroyed) {
                        Toast.makeText(
                            this,
                            "Mise à jour impossible pour le moment, " +
                                "le jeu continue normalement",
                            Toast.LENGTH_LONG
                        ).show()
                    }
                }
            } finally {
                updateDownloading = false
            }
        }
    }

    private fun installUpdate(apk: File) {
        val installer = packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(
            PackageInstaller.SessionParams.MODE_FULL_INSTALL
        )
        params.setAppPackageName(packageName)
        val sessionId = installer.createSession(params)
        val session = installer.openSession(sessionId)
        try {
            val out = session.openWrite("quiztv.apk", 0, apk.length())
            try {
                FileInputStream(apk).use { input -> input.copyTo(out) }
                session.fsync(out)
            } finally {
                out.close()
            }
            val intent = Intent(this, UpdateInstallReceiver::class.java)
                .setAction(ACTION_INSTALL_RESULT)
            val pending = PendingIntent.getBroadcast(
                this,
                sessionId,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or
                    PendingIntent.FLAG_MUTABLE
            )
            session.commit(pending.intentSender)
        } finally {
            session.close()
        }
    }

    companion object {
        private const val GAME_HOST = "mathieujallois-oss.github.io"
        private const val GAME_URL = "https://mathieujallois-oss.github.io/Quiz-TV/"
        private const val UPDATE_JSON_URL =
            "https://mathieujallois-oss.github.io/Quiz-TV/" +
                "quiztv-androidtv-update.json"
        const val ACTION_INSTALL_RESULT = "com.quiztv.tv.INSTALL_RESULT"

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
              style.textContent = 'html,body{height:100%;overflow:hidden !important;}' +
                ':focus{outline:4px solid #FFD60A !important;' +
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
                      list[j].focus({preventScroll:true}); window.scrollTo(0,0);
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
                  list[0].focus({preventScroll:true}); window.scrollTo(0,0);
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
                  best.focus({preventScroll:true}); window.scrollTo(0,0);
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

/**
 * Recoit le resultat de l'installation de la mise a jour. Quand Android
 * demande la confirmation de l'utilisateur, on ouvre son ecran officiel :
 * c'est l'etape impossible a supprimer pour une application hors Play Store.
 */
class UpdateInstallReceiver : BroadcastReceiver() {
    @Suppress("DEPRECATION")
    override fun onReceive(context: Context, intent: Intent) {
        val status = intent.getIntExtra(
            PackageInstaller.EXTRA_STATUS,
            PackageInstaller.STATUS_FAILURE
        )
        when (status) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                val confirm: Intent? =
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        intent.getParcelableExtra(
                            Intent.EXTRA_INTENT,
                            Intent::class.java
                        )
                    } else {
                        intent.getParcelableExtra(Intent.EXTRA_INTENT)
                    }
                if (confirm != null) {
                    confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    context.startActivity(confirm)
                }
            }
            PackageInstaller.STATUS_SUCCESS -> {
                Toast.makeText(
                    context,
                    "Quiz TV mis à jour, relance l'application",
                    Toast.LENGTH_LONG
                ).show()
            }
            else -> {
                val message = intent.getStringExtra(
                    PackageInstaller.EXTRA_STATUS_MESSAGE
                )
                Toast.makeText(
                    context,
                    "Mise à jour non installée" +
                        if (message.isNullOrBlank()) "" else " : $message",
                    Toast.LENGTH_LONG
                ).show()
            }
        }
    }
}
