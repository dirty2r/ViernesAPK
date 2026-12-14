package com.viernes.app

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.webkit.*
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import org.json.JSONObject
import java.util.Locale

class MainActivity : AppCompatActivity() {
    companion object {
        var autoListenOnResume = false
        var isAppOpen = false
    }

    private lateinit var webView: WebView
    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var stt: SpeechRecognizer? = null
    private var sttActive = false

    inner class AndroidBridge {
        @JavascriptInterface fun speak(text: String) {
            runOnUiThread { if (ttsReady) tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "v_utt") }
        }
        @JavascriptInterface fun stopSpeak() { runOnUiThread { tts?.stop() } }
        @JavascriptInterface fun startListening() { runOnUiThread { sttActive = true; startNativeSTT() } }
        @JavascriptInterface fun stopListening() { runOnUiThread { sttActive = false; stopNativeSTT() } }
        @JavascriptInterface fun toggleBubble() { runOnUiThread { toggleOverlay("TOGGLE_BUBBLE") } }
        @JavascriptInterface fun toggleWake() { runOnUiThread { toggleOverlay("TOGGLE_WAKE") } }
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

        webView = WebView(this).apply {
            setBackgroundColor(Color.parseColor("#02050c"))
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.mediaPlaybackRequiresUserGesture = false
            settings.allowFileAccess = true
            addJavascriptInterface(AndroidBridge(), "AndroidBridge")
            webViewClient = WebViewClient()
            webChromeClient = object : WebChromeClient() {
                override fun onPermissionRequest(request: PermissionRequest) { runOnUiThread { request.grant(request.resources) } }
            }
            loadUrl("file:///android_asset/viernes.html")
        }
        setContentView(webView)
        requestAudioPerms()
    }

    private fun startNativeSTT() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestAudioPerms(); return
        }
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            Toast.makeText(this, "Active los servicios de voz de Google en Ajustes", Toast.LENGTH_LONG).show()
            return
        }
        stopNativeSTT()
        stt = SpeechRecognizer.createSpeechRecognizer(this).apply {
            setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(p0: Bundle?) {}
                override fun onBeginningOfSpeech() {}
                override fun onRmsChanged(v: Float) {
                    val e = ((v + 2f) / 12f).coerceIn(0f, 1f)
                    webView.post { webView.evaluateJavascript("if(window.OrbEngine) OrbEngine.pulse($e);", null) }
                }
                override fun onBufferReceived(p0: ByteArray?) {}
                override fun onEndOfSpeech() {}
                override fun onError(err: Int) {
                    if (sttActive && err != SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS) {
                        webView.postDelayed({ if (sttActive) startNativeSTT() }, 450)
                    }
                }
                override fun onPartialResults(b: Bundle?) {
                    val txt = b?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull() ?: return
                    val q = JSONObject.quote(txt)
                    webView.post { webView.evaluateJavascript("if(window.SpeechInput) SpeechInput.onNativePartial($q);", null) }
                }
                override fun onResults(b: Bundle?) {
                    val txt = b?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull() ?: ""
                    if (txt.isNotBlank()) {
                        val q = JSONObject.quote(txt)
                        webView.post { webView.evaluateJavascript("if(window.SpeechInput) SpeechInput.onNativeFinal($q);", null) }
                    } else if (sttActive) {
                        webView.postDelayed({ if (sttActive) startNativeSTT() }, 300)
                    }
                }
                override fun onEvent(p0: Int, p1: Bundle?) {}
            })
        }
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "es-ES")
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
        }
        try { stt?.startListening(intent) } catch (_: Exception) {}
    }

    private fun stopNativeSTT() {
        try { stt?.destroy() } catch (_: Exception) {}
        stt = null
    }

    override fun onResume() {
        super.onResume(); isAppOpen = true
        if (autoListenOnResume) {
            autoListenOnResume = false
            webView.postDelayed({ webView.evaluateJavascript("if(window.SpeechInput && !SpeechInput.isActive()){ SpeechInput.toggle(); }", null) }, 450)
        }
    }
    override fun onPause() { super.onPause(); isAppOpen = false; sttActive = false; stopNativeSTT() }
    override fun onDestroy() { super.onDestroy(); stopNativeSTT(); tts?.stop(); tts?.shutdown() }

    private fun requestAudioPerms() {
        val perms = mutableListOf(Manifest.permission.RECORD_AUDIO)
        if (Build.VERSION.SDK_INT >= 33) perms.add(Manifest.permission.POST_NOTIFICATIONS)
        val missing = perms.filter { ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED }
        if (missing.isNotEmpty()) ActivityCompat.requestPermissions(this, missing.toTypedArray(), 101)
    }

    private fun toggleOverlay(actionName: String) {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) { requestAudioPerms(); return }
        if (!Settings.canDrawOverlays(this)) {
            Toast.makeText(this, "Active 'Mostrar sobre otras apps' para VIERNES", Toast.LENGTH_LONG).show()
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
            return
        }
        ContextCompat.startForegroundService(this, Intent(this, FloatingOrbService::class.java).apply { action = actionName })
    }
}
