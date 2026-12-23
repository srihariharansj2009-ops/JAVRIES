package com.example.control

import android.accessibilityservice.AccessibilityService
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import android.text.TextUtils
import android.util.Log
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

/**
 * Android AccessibilityService powering real hands-free OS and cross-app voice control
 * (Home, Back, Recents, Notifications, Quick Settings, Screenshot, Lock, Scroll, Click by text,
 * and active screen reading). Requires explicit user opt-in in Android Accessibility Settings.
 */
class JavriesAccessibilityService : AccessibilityService() {

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        Log.i(TAG, "JAVRIES Accessibility Voice Control connected")
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val pkg = event?.packageName?.toString()
        if (!pkg.isNullOrBlank()) {
            lastPackageName = pkg
        }
    }

    override fun onInterrupt() = Unit

    override fun onUnbind(intent: Intent?): Boolean {
        instance = null
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        instance = null
        super.onDestroy()
    }

    fun goHome(): Boolean = performGlobalAction(GLOBAL_ACTION_HOME)

    fun goBack(): Boolean = performGlobalAction(GLOBAL_ACTION_BACK)

    fun openRecents(): Boolean = performGlobalAction(GLOBAL_ACTION_RECENTS)

    fun openNotifications(): Boolean = performGlobalAction(GLOBAL_ACTION_NOTIFICATIONS)

    fun openQuickSettings(): Boolean = performGlobalAction(GLOBAL_ACTION_QUICK_SETTINGS)

    fun openPowerDialog(): Boolean = performGlobalAction(GLOBAL_ACTION_POWER_DIALOG)

    fun lockScreen(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            performGlobalAction(GLOBAL_ACTION_LOCK_SCREEN)
        } else {
            false
        }
    }

    fun takeScreenshot(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            performGlobalAction(GLOBAL_ACTION_TAKE_SCREENSHOT)
        } else {
            false
        }
    }

    fun scrollScreen(forward: Boolean): Boolean {
        val root = rootInActiveWindow ?: return false
        val action = if (forward) {
            AccessibilityNodeInfo.ACTION_SCROLL_FORWARD
        } else {
            AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
        }
        val scrollable = findFirstScrollable(root, action) ?: return false
        return scrollable.performAction(action)
    }

    fun clickByText(query: String): Result<String> {
        val target = query.trim().lowercase()
        if (target.isEmpty()) return Result.failure(IllegalArgumentException("No button label given."))
        val root = rootInActiveWindow
            ?: return Result.failure(IllegalStateException("Unable to inspect active app window."))

        val match = findClickableMatch(root, target)
            ?: return Result.failure(IllegalStateException("Could not find \"$query\" on screen."))

        val clicked = match.performAction(AccessibilityNodeInfo.ACTION_CLICK)
        return if (clicked) {
            Result.success("Tapped \"$query\".")
        } else {
            Result.failure(IllegalStateException("Found \"$query\" but could not tap it."))
        }
    }

    fun readScreenSummary(maxChars: Int = 360): String {
        val root = rootInActiveWindow ?: return "No active screen content available."
        val pieces = LinkedHashSet<String>()
        collectVisibleLabels(root, pieces, limit = 24)
        if (pieces.isEmpty()) return "Screen appears empty or uses custom graphics."
        val joined = pieces.joinToString(". ")
        return if (joined.length > maxChars) joined.substring(0, maxChars).trimEnd() + "." else joined
    }

    private fun findFirstScrollable(node: AccessibilityNodeInfo?, action: Int): AccessibilityNodeInfo? {
        if (node == null) return null
        val supports = node.actionList.any { it.id == action }
        if (supports && node.isScrollable) return node
        for (i in 0 until node.childCount) {
            val found = findFirstScrollable(node.getChild(i), action)
            if (found != null) return found
        }
        return null
    }

    private fun findClickableMatch(node: AccessibilityNodeInfo?, target: String): AccessibilityNodeInfo? {
        if (node == null) return null
        val label = node.text?.toString()?.lowercase().orEmpty()
        val desc = node.contentDescription?.toString()?.lowercase().orEmpty()
        if ((label.contains(target) || desc.contains(target)) && (label.isNotBlank() || desc.isNotBlank())) {
            var current: AccessibilityNodeInfo? = node
            var depth = 0
            while (current != null && depth < 5) {
                if (current.isClickable) return current
                current = current.parent
                depth++
            }
        }
        for (i in 0 until node.childCount) {
            val found = findClickableMatch(node.getChild(i), target)
            if (found != null) return found
        }
        return null
    }

    private fun collectVisibleLabels(node: AccessibilityNodeInfo?, out: MutableSet<String>, limit: Int) {
        if (node == null || out.size >= limit) return
        val text = node.text?.toString()?.trim().orEmpty()
        if (text.length in 2..80) {
            out.add(text)
        } else {
            val desc = node.contentDescription?.toString()?.trim().orEmpty()
            if (desc.length in 2..80) out.add(desc)
        }
        for (i in 0 until node.childCount) {
            if (out.size >= limit) break
            collectVisibleLabels(node.getChild(i), out, limit)
        }
    }

    companion object {
        private const val TAG = "JavriesAccessibility"

        @Volatile
        var instance: JavriesAccessibilityService? = null
            private set

        @Volatile
        var lastPackageName: String = ""
            private set

        fun isEnabled(context: Context): Boolean {
            if (instance != null) return true
            val expected = ComponentName(context, JavriesAccessibilityService::class.java).flattenToString()
            val enabledServices = Settings.Secure.getString(
                context.contentResolver,
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
            ) ?: return false
            val splitter = TextUtils.SimpleStringSplitter(':')
            splitter.setString(enabledServices)
            while (splitter.hasNext()) {
                val component = splitter.next()
                if (component.equals(expected, ignoreCase = true)) return true
            }
            return false
        }

        fun openAccessibilitySettings(context: Context): String {
            return try {
                val intent = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(intent)
                "Opening Accessibility settings. Enable JAVRIES for full hands-free Android control."
            } catch (e: Exception) {
                Log.e(TAG, "Unable to open accessibility settings", e)
                "Unable to open Accessibility settings on this device."
            }
        }
    }
}
