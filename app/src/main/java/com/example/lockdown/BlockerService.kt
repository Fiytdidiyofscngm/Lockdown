package com.example.lockdown

import android.accessibilityservice.AccessibilityService
import android.app.ActivityManager
import android.graphics.Color
import android.graphics.PixelFormat
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.inputmethod.InputMethodManager
import android.widget.TextView

class BlockerService : AccessibilityService() {
    private val h = Handler(Looper.getMainLooper())
    private var overlay: TextView? = null

    // Apps that are always blocked during a lock, even if not ticked.
    private val alwaysGuarded = setOf(
        "com.android.settings",
        "com.miui.securitycenter",
        "com.indus.appstore"
    )

    override fun onAccessibilityEvent(e: AccessibilityEvent?) {
        try {
            if (e == null || e.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
            val pkg = e.packageName?.toString() ?: return
            if (pkg == packageName) return

            log(pkg)
            if (overlay != null || !LockStore.active(this)) return
            if (pkg == "com.android.systemui" || pkg in keyboards()) return

            val blocked = pkg in LockStore.blocked(this)
            val guarded = blocked || pkg in alwaysGuarded || pkg.contains("packageinstaller")
            if (!guarded) return

            showOverlay()
            h.postDelayed({ performGlobalAction(GLOBAL_ACTION_HOME) }, 1000)
            h.postDelayed({
                killApp(pkg)
                hideOverlay()
            }, 1500)
        } catch (_: Exception) {
        }
    }

    private fun keyboards(): Set<String> = try {
        val imm = getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager
        imm.enabledInputMethodList.map { it.packageName }.toSet()
    } catch (_: Exception) {
        emptySet()
    }

    private fun log(pkg: String) {
        val p = getSharedPreferences("seen", MODE_PRIVATE)
        val list = (p.getString("list", "") ?: "").split("\n").filter { it.isNotEmpty() }
        if (list.firstOrNull() == pkg) return
        val newList = (listOf(pkg) + list.filter { it != pkg }).take(12)
        p.edit().putString("list", newList.joinToString("\n")).apply()
    }

    private fun showOverlay() {
        val tv = TextView(this).apply {
            text = "🔒 Locked\n\n" + LockScreenActivity.fmt(LockStore.remainingMs(this@BlockerService))
            textSize = 28f
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            setBackgroundColor(Color.parseColor("#111827"))
        }
        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.OPAQUE
        )
        (getSystemService(WINDOW_SERVICE) as WindowManager).addView(tv, lp)
        overlay = tv
    }

    private fun hideOverlay() {
        overlay?.let {
            try { (getSystemService(WINDOW_SERVICE) as WindowManager).removeView(it) } catch (_: Exception) {}
        }
        overlay = null
    }

    private fun killApp(pkg: String) {
        try { (getSystemService(ACTIVITY_SERVICE) as ActivityManager).killBackgroundProcesses(pkg) } catch (_: Exception) {}
    }

    override fun onInterrupt() { hideOverlay() }

    override fun onDestroy() {
        h.removeCallbacksAndMessages(null)
        hideOverlay()
        super.onDestroy()
    }
}
