package com.example.floatingsecure

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.IBinder
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.app.NotificationCompat
import kotlin.math.abs

class FloatingOverlayService : Service() {

    // =========================================================================
    // BAGIAN GAMPANG: Cukup ubah 4 pengaturan ini sesuai seleramu
    // =========================================================================
    private val AI_UTAMA = "GEMINI"      // Pilihan: "GEMINI" atau "CHATGPT"
    private val TRANSPARANSI = 0.90f     // 0.30f (sangat tembus) s/d 1.0f (pekat)
    private val LEBAR_KOTAK = 820        // Lebar jendela dalam pixel
    private val TINGGI_KOTAK = 880       // Tinggi jendela dalam pixel
    // =========================================================================

    private val urlGemini = "https://gemini.google.com"
    private val urlChatGpt = "https://chatgpt.com"

    private lateinit var windowManager: WindowManager
    private lateinit var overlayRoot: LinearLayout
    private lateinit var fullPanel: LinearLayout
    private lateinit var miniBubble: TextView
    private lateinit var webView: WebView
    private lateinit var layoutParams: WindowManager.LayoutParams

    private var currentAlpha = TRANSPARANSI
    private var isFocusedMode = false

    companion object {
        const val CHANNEL_ID = "floating_overlay_channel"
        const val NOTIFICATION_ID = 101
        const val ACTION_TOGGLE = "com.example.floatingsecure.ACTION_TOGGLE"
        const val ACTION_STOP = "com.example.floatingsecure.ACTION_STOP"
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        startForeground(NOTIFICATION_ID, buildNotification(isHidden = false))
        setupOverlayWindow()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_TOGGLE -> toggleOverlayVisibility()
            ACTION_STOP -> stopSelf()
        }
        return START_STICKY
    }

    @SuppressLint("SetJavaScriptEnabled", "ClickableViewAccessibility")
    private fun setupOverlayWindow() {
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager

        val overlayType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }

        layoutParams = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            overlayType,
            getWindowFlags(focused = false),
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = 50
            y = 140
            alpha = currentAlpha
        }

        overlayRoot = object : LinearLayout(this) {
            override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
                if (ev.action == MotionEvent.ACTION_DOWN && !isFocusedMode) {
                    setFocusMode(true)
                }
                return super.onInterceptTouchEvent(ev)
            }

            override fun onTouchEvent(event: MotionEvent): Boolean {
                if (event.action == MotionEvent.ACTION_OUTSIDE && isFocusedMode) {
                    setFocusMode(false)
                }
                return super.onTouchEvent(event)
            }
        }.apply {
            orientation = LinearLayout.VERTICAL
        }

        val panelBg = GradientDrawable().apply {
            setColor(Color.parseColor("#181818"))
            cornerRadius = 28f
        }

        fullPanel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = panelBg
            setPadding(20, 16, 20, 20)
            layoutParams = LinearLayout.LayoutParams(
                LEBAR_KOTAK,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }

        val topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, 12)
        }

        val dragHandle = TextView(this).apply {
            text = "⠿ Geser"
            setTextColor(Color.parseColor("#CCCCCC"))
            textSize = 13f
            setPadding(8, 8, 16, 8)
        }

        val geminiBtn = createMiniButton("Gemini") { webView.loadUrl(urlGemini) }
        val gptBtn = createMiniButton("GPT") { webView.loadUrl(urlChatGpt) }

        val alphaBtn = createMiniButton("Samar") {
            currentAlpha = when {
                currentAlpha > 0.75f -> 0.65f
                currentAlpha > 0.45f -> 0.35f
                else -> 0.95f
            }
            layoutParams.alpha = currentAlpha
            windowManager.updateViewLayout(overlayRoot, layoutParams)
        }

        val minBtn = createMiniButton("—") {
            setFocusMode(false)
            setMinimized(true)
        }

        val hideBtn = createMiniButton("X") {
            setFocusMode(false)
            setOverlayVisibility(false)
        }

        topBar.addView(dragHandle)
        topBar.addView(geminiBtn)
        topBar.addView(gptBtn)
        topBar.addView(alphaBtn)
        topBar.addView(minBtn)
        topBar.addView(hideBtn)

        val startUrl = if (AI_UTAMA.equals("CHATGPT", ignoreCase = true)) urlChatGpt else urlGemini

        webView = WebView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                TINGGI_KOTAK
            )
            settings.apply {
                javaScriptEnabled = true
                domStorageEnabled = true
                databaseEnabled = true
                cacheMode = WebSettings.LOAD_DEFAULT
                userAgentString =
                    "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"
            }
            CookieManager.getInstance().setAcceptCookie(true)
            CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
            webViewClient = WebViewClient()
            webChromeClient = WebChromeClient()
            loadUrl(startUrl)
        }

        fullPanel.addView(topBar)
        fullPanel.addView(webView)

        val bubbleBg = GradientDrawable().apply {
            setColor(Color.parseColor("#181818"))
            shape = GradientDrawable.OVAL
        }

        miniBubble = TextView(this).apply {
            text = "•"
            setTextColor(Color.WHITE)
            textSize = 20f
            gravity = Gravity.CENTER
            background = bubbleBg
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(90, 90)
        }

        overlayRoot.addView(fullPanel)
        overlayRoot.addView(miniBubble)

        attachDragListener(dragHandle, isBubble = false)
        attachDragListener(miniBubble, isBubble = true)

        windowManager.addView(overlayRoot, layoutParams)
    }

    private fun createMiniButton(label: String, onClick: () -> Unit): Button {
        return Button(this).apply {
            text = label
            textSize = 11f
            setPadding(14, 4, 14, 4)
            minWidth = 0
            minimumWidth = 0
            minHeight = 0
            minimumHeight = 0
            setOnClickListener { onClick() }
        }
    }

    private fun getWindowFlags(focused: Boolean): Int {
        return if (focused) {
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                    WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH or
                    WindowManager.LayoutParams.FLAG_SECURE
        } else {
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                    WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH or
                    WindowManager.LayoutParams.FLAG_SECURE
        }
    }

    private fun setFocusMode(focused: Boolean) {
        isFocusedMode = focused
        layoutParams.flags = getWindowFlags(focused)
        windowManager.updateViewLayout(overlayRoot, layoutParams)
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun attachDragListener(targetView: View, isBubble: Boolean) {
        var initialX = 0
        var initialY = 0
        var initialTouchX = 0f
        var initialTouchY = 0f
        var moved = false

        targetView.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    initialX = layoutParams.x
                    initialY = layoutParams.y
                    initialTouchX = event.rawX
                    initialTouchY = event.rawY
                    moved = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - initialTouchX).toInt()
                    val dy = (event.rawY - initialTouchY).toInt()
                    if (abs(dx) > 10 || abs(dy) > 10) {
                        moved = true
                        layoutParams.x = initialX + dx
                        layoutParams.y = initialY + dy
                        windowManager.updateViewLayout(overlayRoot, layoutParams)
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (isBubble && !moved) {
                        setMinimized(false)
                    }
                    true
                }
                else -> false
            }
        }
    }

    private fun setMinimized(minimized: Boolean) {
        fullPanel.visibility = if (minimized) View.GONE else View.VISIBLE
        miniBubble.visibility = if (minimized) View.VISIBLE else View.GONE
    }

    private fun toggleOverlayVisibility() {
        val currentlyVisible = overlayRoot.visibility == View.VISIBLE
        setOverlayVisibility(!currentlyVisible)
    }

    private fun setOverlayVisibility(visible: Boolean) {
        overlayRoot.visibility = if (visible) View.VISIBLE else View.GONE
        val manager = getSystemService(NotificationManager::class.java)
        manager.notify(NOTIFICATION_ID, buildNotification(isHidden = !visible))
    }

    private fun buildNotification(isHidden: Boolean): Notification {
        val toggleIntent = Intent(this, FloatingOverlayService::class.java).apply {
            action = ACTION_TOGGLE
        }
        val togglePendingIntent = PendingIntent.getService(
            this, 0, toggleIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val stopIntent = Intent(this, FloatingOverlayService::class.java).apply {
            action = ACTION_STOP
        }
        val stopPendingIntent = PendingIntent.getService(
            this, 1, stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val statusText = if (isHidden) {
            "Disembunyikan. Ketuk untuk memunculkan."
        } else {
            "Aktif. Ketuk untuk menyembunyikan."
        }

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("Overlay")
            .setContentText(statusText)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentIntent(togglePendingIntent)
            .addAction(0, "Matikan", stopPendingIntent)
            .setOngoing(true)
            .build()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Floating Overlay Service",
                NotificationManager.IMPORTANCE_LOW
            )
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        if (::webView.isInitialized) {
            webView.destroy()
        }
        if (::overlayRoot.isInitialized) {
            windowManager.removeView(overlayRoot)
        }
    }
}
