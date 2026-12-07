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
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.app.NotificationCompat
import kotlin.math.abs

class FloatingOverlayService : Service() {

    // =========================================================================
    // BAGIAN GAMPANG: Pengaturan awal (otomatis menyesuaikan ukuran layar HP)
    // =========================================================================
    private val AI_UTAMA = "GEMINI"         // Pilihan: "GEMINI" atau "CHATGPT"
    private val TRANSPARANSI = 0.90f        // 0.30f (sangat tembus) s/d 1.0f (pekat)
    private val LEBAR_AWAL_PERSEN = 0.88f   // 0.88f = 88% dari lebar layar HP
    private val TINGGI_AWAL_PERSEN = 0.45f  // 0.45f = 45% dari tinggi layar HP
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
    private var currentWidth = 0
    private var currentHeight = 0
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

        val screenWidth = resources.displayMetrics.widthPixels
        val screenHeight = resources.displayMetrics.heightPixels

        currentWidth = (screenWidth * LEBAR_AWAL_PERSEN).toInt()
        currentHeight = (screenHeight * TINGGI_AWAL_PERSEN).toInt()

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
            x = (screenWidth - currentWidth) / 2
            y = (screenHeight * 0.12f).toInt()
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
            setPadding(18, 14, 18, 12)
            layoutParams = LinearLayout.LayoutParams(
                currentWidth,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }

        // --- BARIS ATAS: PEGANGAN GESER + DERETAN TOMBOL ---
        val headerRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, 10)
        }

        val dragHandle = TextView(this).apply {
            text = "⠿ Geser"
            setTextColor(Color.parseColor("#CCCCCC"))
            textSize = 13f
            setPadding(6, 8, 12, 8)
        }

        val buttonScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            layoutParams = LinearLayout.LayoutParams(
                0,
                LinearLayout.LayoutParams.WRAP_CONTENT,
                1f
            )
        }

        val buttonRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val geminiBtn = createMiniButton("Gemini") { webView.loadUrl(urlGemini) }
        val gptBtn = createMiniButton("GPT") { webView.loadUrl(urlChatGpt) }

        val widthBtn = createMiniButton("Lebar") {
            val w = resources.displayMetrics.widthPixels
            val ratio = currentWidth.toFloat() / w.toFloat()
            val targetWidth = when {
                ratio > 0.90f -> (w * 0.65f).toInt()
                ratio > 0.75f -> (w * 0.96f).toInt()
                else -> (w * 0.85f).toInt()
            }
            updateBoxSize(targetWidth, currentHeight)
        }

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

        buttonRow.addView(geminiBtn)
        buttonRow.addView(gptBtn)
        buttonRow.addView(widthBtn)
        buttonRow.addView(alphaBtn)
        buttonRow.addView(minBtn)
        buttonRow.addView(hideBtn)

        buttonScroll.addView(buttonRow)
        headerRow.addView(dragHandle)
        headerRow.addView(buttonScroll)

        // --- BROWSER AI (WEBVIEW RESPONSIF) ---
        val startUrl = if (AI_UTAMA.equals("CHATGPT", ignoreCase = true)) urlChatGpt else urlGemini

        webView = WebView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                currentHeight
            )
            settings.apply {
                javaScriptEnabled = true
                domStorageEnabled = true
                databaseEnabled = true
                useWideViewPort = true
                loadWithOverviewMode = true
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

        // --- BARIS BAWAH: PEGANGAN TARIK UKURAN (LEBAR & TINGGI) ---
        val bottomBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END or Gravity.CENTER_VERTICAL
            setPadding(0, 6, 0, 0)
        }

        val resizeHandle = TextView(this).apply {
            text = "◢ Tarik ukuran"
            setTextColor(Color.parseColor("#AAAAAA"))
            textSize = 11f
            setPadding(16, 4, 4, 4)
        }
        bottomBar.addView(resizeHandle)

        fullPanel.addView(headerRow)
        fullPanel.addView(webView)
        fullPanel.addView(bottomBar)

        // --- MODE BULATAN KECIL ---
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
        attachResizeListener(resizeHandle)

        windowManager.addView(overlayRoot, layoutParams)
    }

    private fun updateBoxSize(newWidth: Int, newHeight: Int) {
        val screenWidth = resources.displayMetrics.widthPixels
        val screenHeight = resources.displayMetrics.heightPixels

        val minWidth = (screenWidth * 0.50f).toInt()
        val maxWidth = (screenWidth * 0.98f).toInt()
        val minHeight = (screenHeight * 0.22f).toInt()
        val maxHeight = (screenHeight * 0.82f).toInt()

        currentWidth = newWidth.coerceIn(minWidth, maxWidth)
        currentHeight = newHeight.coerceIn(minHeight, maxHeight)

        fullPanel.layoutParams = LinearLayout.LayoutParams(
            currentWidth,
            LinearLayout.LayoutParams.WRAP_CONTENT
        )

        webView.layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            currentHeight
        )

        if (layoutParams.x + currentWidth > screenWidth) {
            layoutParams.x = (screenWidth - currentWidth).coerceAtLeast(0)
        }

        windowManager.updateViewLayout(overlayRoot, layoutParams)
    }

    private fun createMiniButton(label: String, onClick: () -> Unit): Button {
        return Button(this).apply {
            text = label
            textSize = 11f
            setPadding(12, 4, 12, 4)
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

    @SuppressLint("ClickableViewAccessibility")
    private fun attachResizeListener(targetView: View) {
        var startWidth = 0
        var startHeight = 0
        var startTouchX = 0f
        var startTouchY = 0f

        targetView.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    startWidth = currentWidth
                    startHeight = currentHeight
                    startTouchX = event.rawX
                    startTouchY = event.rawY
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - startTouchX).toInt()
                    val dy = (event.rawY - startTouchY).toInt()
                    updateBoxSize(startWidth + dx, startHeight + dy)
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
