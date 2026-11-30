package com.tarkeex.app.service

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import com.tarkeex.app.data.FocusStore
import com.tarkeex.app.domain.formatRemaining
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class FocusAccessibilityService : AccessibilityService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val handler = Handler(Looper.getMainLooper())
    private var overlay: LinearLayout? = null
    private var timer: TextView? = null
    private var currentEnd = 0L

    override fun onServiceConnected() { super.onServiceConnected() }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        if (event.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED &&
            event.eventType != AccessibilityEvent.TYPE_WINDOWS_CHANGED) return
        val packageName = event.packageName?.toString() ?: return
        if (packageName == this.packageName) return
        scope.launch {
            val state = FocusStore(this@FocusAccessibilityService).settings.first()
            val now = System.currentTimeMillis()
            if (state.sessionEndTime <= now) {
                hideOverlay()
                if (state.sessionEndTime != 0L) FocusStore(this@FocusAccessibilityService).endSession()
                return@launch
            }
            if (packageName in state.blockedPackages && Settings.canDrawOverlays(this@FocusAccessibilityService)) {
                currentEnd = state.sessionEndTime
                showOverlay()
            } else hideOverlay()
        }
    }

    private fun showOverlay() {
        if (overlay != null) { updateTimer(); return }
        if (!Settings.canDrawOverlays(this)) return
        val wm = getSystemService(WINDOW_SERVICE) as WindowManager
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(40, 48, 40, 48)
            setBackgroundColor(Color.rgb(20, 43, 74))
        }
        val lock = TextView(this).apply { text = "🔒"; textSize = 52f; gravity = Gravity.CENTER }
        val title = TextView(this).apply {
            text = "أنت في جلسة تركيز"; textSize = 27f; setTextColor(Color.WHITE)
            typeface = Typeface.DEFAULT_BOLD; gravity = Gravity.CENTER
        }
        val subtitle = TextView(this).apply {
            text = "ابقَ مع هدفك، سيعود التطبيق متاحاً عند انتهاء الوقت."; textSize = 15f
            setTextColor(Color.LTGRAY); gravity = Gravity.CENTER; setPadding(0, 20, 0, 24)
        }
        timer = TextView(this).apply { textSize = 34f; setTextColor(Color.rgb(53,184,160)); gravity = Gravity.CENTER; typeface = Typeface.DEFAULT_BOLD }
        val home = Button(this).apply {
            text = "العودة للشاشة الرئيسية"
            setOnClickListener {
                val i = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                startActivity(i)
            }
        }
        root.addView(lock); root.addView(title); root.addView(subtitle); root.addView(timer)
        root.addView(home, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = 36 })
        val type = if (Build.VERSION.SDK_INT >= 26) WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY else WindowManager.LayoutParams.TYPE_PHONE
        val params = WindowManager.LayoutParams(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT, type,
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT).apply { gravity = Gravity.CENTER }
        try {
            wm.addView(root, params); overlay = root; updateTimer()
        } catch (_: Exception) { overlay = null; timer = null }
    }

    private fun updateTimer() {
        timer?.text = formatRemaining(currentEnd)
        if (currentEnd > System.currentTimeMillis() && overlay != null) handler.postDelayed({ updateTimer() }, 1000L)
        else hideOverlay()
    }

    private fun hideOverlay() {
        handler.removeCallbacksAndMessages(null)
        overlay?.let { view -> try { (getSystemService(WINDOW_SERVICE) as WindowManager).removeView(view) } catch (_: Exception) {} }
        overlay = null; timer = null
    }

    override fun onInterrupt() { hideOverlay() }
    override fun onDestroy() { hideOverlay(); scope.cancel(); super.onDestroy() }
}
