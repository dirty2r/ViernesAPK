package com.viernes.app

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.webkit.*
import android.widget.Button
import android.widget.LinearLayout
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import java.util.Locale

class MainActivity : AppCompatActivity() {
    companion object {
        var autoListenOnResume = false
        var isAppOpen = false
    }

    private lateinit var webView: WebView
    private var tts: TextToSpeech? = null
    private var ttsReady = false

    inner class AndroidBridge {
        @JavascriptInterface
        fun speak(text: String) {
            runOnUiThread {
                if (ttsReady) tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "v_utt")
            }
        }
        @JavascriptInterface
        fun stopSpeak() {
            runOnUiThread { tts?.stop() }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        tts = TextToSpeech(this) { st ->
            if (st == TextToSpeech.SUCCESS) {
                tts?.language = Locale("es", "ES")
                tts?.setSpeechRate(1.02f)
                try {
                    val best = tts?.voices?.filter { it.locale.language == "es" }?.maxByOrNull { it.quality }
                    if (best != null) tts?.voice = best
                } catch (_: Exception) {}
                tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(id: String?) { webView.post { webView.evaluateJavascript("if(window.VoiceEngine) VoiceEngine.onNativeState(true);", null) } }
                    override fun onDone(id: String?) { webView.post { webView.evaluateJavascript("if(window.VoiceEngine) VoiceEngine.onNativeState(false);", null) } }
                    override fun onError(id: String?) { webView.post { webView.evaluateJavascript("if(window.VoiceEngine) VoiceEngine.onNativeState(false);", null) } }
                })
                ttsReady = true
            }
        }

        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(Color.parseColor("#02050c")) }
        val bar = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(16, 12, 16, 12); setBackgroundColor(Color.parseColor("#071020")) }
        val btnBubble = Button(this).apply { text = "Burbuja Flotante"; textSize = 12f; setTextColor(Color.parseColor("#22d3ee")); setBackgroundColor(Color.parseColor("#0f1e36")); setOnClickListener { toggleOverlay("TOGGLE_BUBBLE") } }
        val btnWake = Button(this).apply { text = "Modo Hey Viernes"; textSize = 12f; setTextColor(Color.parseColor("#f59e0b")); setBackgroundColor(Color.parseColor("#0f1e36")); setOnClickListener { toggleOverlay("TOGGLE_WAKE") } }
        val lp = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { setMargins(6, 0, 6, 0) }
        bar.addView(btnBubble, lp); bar.addView(btnWake, lp)

        webView = WebView(this).apply {
            settings.javaScriptEnabled = true; settings.domStorageEnabled = true
            settings.mediaPlaybackRequiresUserGesture = false; settings.allowFileAccess = true
            addJavascriptInterface(AndroidBridge(), "AndroidTTS")
            webViewClient = WebViewClient()
            webChromeClient = object : WebChromeClient() {
                override fun onPermissionRequest(request: PermissionRequest) { runOnUiThread { request.grant(request.resources) } }
            }
            loadUrl("file:///android_asset/viernes.html")
        }

        root.addView(bar); root.addView(webView, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
        setContentView(root)
        requestAudioPerms()
    }

    override fun onResume() {
        super.onResume(); isAppOpen = true
        if (autoListenOnResume) {
            autoListenOnResume = false
            webView.postDelayed({ webView.evaluateJavascript("if(typeof SpeechInput!=='undefined' && !SpeechInput.isActive()){ SpeechInput.toggle(); }", null) }, 450)
        }
    }
    override fun onPause() { super.onPause(); isAppOpen = false }
    override fun onDestroy() { super.onDestroy(); tts?.stop(); tts?.shutdown() }

    private fun requestAudioPerms() {
        val perms = mutableListOf(Manifest.permission.RECORD_AUDIO)
        if (Build.VERSION.SDK_INT >= 33) perms.add(Manifest.permission.POST_NOTIFICATIONS)
        val missing = perms.filter { ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED }
        if (missing.isNotEmpty()) ActivityCompat.requestPermissions(this, missing.toTypedArray(), 101)
    }

    private fun toggleOverlay(actionName: String) {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) { requestAudioPerms(); return }
        if (!Settings.canDrawOverlays(this)) {
            Toast.makeText(this, "Active el permiso 'Mostrar sobre otras apps'", Toast.LENGTH_LONG).show()
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
            return
        }
        ContextCompat.startForegroundService(this, Intent(this, FloatingOrbService::class.java).apply { action = actionName })
    }
}
