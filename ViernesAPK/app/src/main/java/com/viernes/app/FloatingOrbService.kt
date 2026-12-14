package com.viernes.app

import android.app.*
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.*
import android.os.*
import android.speech.*
import android.view.*
import android.widget.Toast
import androidx.core.app.NotificationCompat
import java.util.Locale
import kotlin.math.abs
import kotlin.math.sin

class FloatingOrbService : Service() {
    private lateinit var wm: WindowManager
    private var orbView: OrbOverlayView? = null
    private var params: WindowManager.LayoutParams? = null
    private var recognizer: SpeechRecognizer? = null
    private val handler = Handler(Looper.getMainLooper())
    private var wakeEnabled = false
    private var bubbleVisible = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        wm = getSystemService(WINDOW_SERVICE) as WindowManager
        createNotificationChannel()
        val notif = buildNotif("VIERNES listo en segundo plano")
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(1, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
        } else {
            startForeground(1, notif)
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            "TOGGLE_BUBBLE" -> { if (bubbleVisible) removeBubble() else showBubble() }
            "TOGGLE_WAKE" -> {
                if (!bubbleVisible) showBubble()
                wakeEnabled = !wakeEnabled
                if (wakeEnabled) {
                    Toast.makeText(this, "Escuchando 'Hey Viernes'...", Toast.LENGTH_SHORT).show()
                    updateNotif("Escuchando 'Hey Viernes'...")
                    scheduleListen(300)
                } else {
                    Toast.makeText(this, "Modo Hey Viernes desactivado", Toast.LENGTH_SHORT).show()
                    updateNotif("Burbuja VIERNES activa")
                    stopRecognizer()
                }
            }
        }
        return START_STICKY
    }

    private fun showBubble() {
        if (orbView != null) return
        val sizePx = (66 * resources.displayMetrics.density).toInt()
        params = WindowManager.LayoutParams(
            sizePx, sizePx, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE, PixelFormat.TRANSLUCENT
        ).apply { gravity = Gravity.TOP or Gravity.START; x = 40; y = 300 }

        orbView = OrbOverlayView(this).apply {
            var sx = 0; var sy = 0; var tx = 0f; var ty = 0f; var moved = false
            setOnTouchListener { _, e ->
                val p = params ?: return@setOnTouchListener false
                when (e.action) {
                    MotionEvent.ACTION_DOWN -> { sx = p.x; sy = p.y; tx = e.rawX; ty = e.rawY; moved = false; true }
                    MotionEvent.ACTION_MOVE -> {
                        val dx = (e.rawX - tx).toInt(); val dy = (e.rawY - ty).toInt()
                        if (abs(dx) > 10 || abs(dy) > 10) moved = true
                        p.x = sx + dx; p.y = sy + dy; wm.updateViewLayout(this, p); true
                    }
                    MotionEvent.ACTION_UP -> { if (!moved) openViernes(true); true }
                    else -> false
                }
            }
        }
        wm.addView(orbView, params)
        bubbleVisible = true
    }

    private fun removeBubble() {
        orbView?.let { wm.removeView(it) }
        orbView = null; bubbleVisible = false
        if (!wakeEnabled) stopSelf()
    }

    private fun openViernes(autoListen: Boolean) {
        MainActivity.autoListenOnResume = autoListen
        startActivity(Intent(this, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        })
    }

    private fun scheduleListen(delayMs: Long) {
        handler.removeCallbacksAndMessages(null)
        handler.postDelayed({
            if (!wakeEnabled) return@postDelayed
            if (MainActivity.isAppOpen) scheduleListen(1500) else startWakeListening()
        }, delayMs)
    }

    private fun startWakeListening() {
        if (!SpeechRecognizer.isRecognitionAvailable(this)) return
        stopRecognizer()
        recognizer = SpeechRecognizer.createSpeechRecognizer(this).apply {
            setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(p0: Bundle?) {}
                override fun onBeginningOfSpeech() {}
                override fun onRmsChanged(v: Float) { orbView?.setEnergy((v / 10f).coerceIn(0f, 1f)) }
                override fun onBufferReceived(p0: ByteArray?) {}
                override fun onEndOfSpeech() {}
                override fun onError(err: Int) { if (wakeEnabled) scheduleListen(900) }
                override fun onPartialResults(b: Bundle?) { checkWake(b) }
                override fun onResults(b: Bundle?) { checkWake(b); if (wakeEnabled) scheduleListen(800) }
                override fun onEvent(p0: Int, p1: Bundle?) {}
            })
        }
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "es-ES")
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
        }
        try { recognizer?.startListening(intent) } catch (_: Exception) { scheduleListen(1500) }
    }

    private fun checkWake(b: Bundle?) {
        val list = b?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION) ?: return
        if (list.joinToString(" ").lowercase(Locale.getDefault()).contains("viernes")) {
            stopRecognizer(); orbView?.flashWake(); openViernes(true); scheduleListen(3500)
        }
    }

    private fun stopRecognizer() { try { recognizer?.destroy() } catch (_: Exception) {}; recognizer = null }

    private fun createNotificationChannel() {
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel("viernes_ch", "VIERNES Asistente", NotificationManager.IMPORTANCE_LOW)
        )
    }

    private fun buildNotif(text: String): Notification =
        NotificationCompat.Builder(this, "viernes_ch")
            .setContentTitle("V.I.E.R.N.E.S.").setContentText(text)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now).setOngoing(true).build()

    private fun updateNotif(text: String) { getSystemService(NotificationManager::class.java).notify(1, buildNotif(text)) }

    override fun onDestroy() { super.onDestroy(); handler.removeCallbacksAndMessages(null); stopRecognizer(); orbView?.let { wm.removeView(it) } }

    inner class OrbOverlayView(ctx: android.content.Context) : View(ctx) {
        private val p = Paint(Paint.ANTI_ALIAS_FLAG)
        private var t = 0f; private var energy = 0f; private var wakeFlash = 0f
        private val ticker = object : Runnable {
            override fun run() { t += 0.08f; energy *= 0.9f; wakeFlash *= 0.92f; invalidate(); postDelayed(this, 32) }
        }
        init { post(ticker) }
        fun setEnergy(e: Float) { energy = maxOf(energy, e) }
        fun flashWake() { wakeFlash = 1f }
        override fun onDraw(c: Canvas) {
            val cx = width / 2f; val cy = height / 2f
            val r = (width * 0.34f) + sin(t) * 2.5f + energy * 6f
            val col = if (wakeFlash > 0.2f) Color.rgb(245, 158, 11) else Color.rgb(34, 211, 238)
            p.style = Paint.Style.FILL; p.color = Color.argb(70, Color.red(col), Color.green(col), Color.blue(col)); c.drawCircle(cx, cy, r * 1.35f, p)
            p.color = Color.argb(220, 7, 18, 36); c.drawCircle(cx, cy, r, p)
            p.style = Paint.Style.STROKE; p.strokeWidth = 4f; p.color = col; c.drawCircle(cx, cy, r, p)
            p.style = Paint.Style.FILL; p.color = Color.argb(190, 255, 255, 255); c.drawCircle(cx, cy, r * 0.28f, p)
        }
    }
}
