package ir.mrsiavash.elagent

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.os.Build
import android.view.accessibility.AccessibilityEvent

/**
 * Explicit, narrow owner-commanded navigation only.
 * This service does not retrieve window content or click arbitrary app controls.
 */
class ELAgentAccessibilityService : AccessibilityService() {
    override fun onServiceConnected() {
        super.onServiceConnected()
        AccessibilityRuntime.attach(this)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit

    override fun onInterrupt() {
        // The system can temporarily interrupt a connected service; keep the runtime binding.
    }

    override fun onUnbind(intent: android.content.Intent?): Boolean {
        AccessibilityRuntime.detach(this)
        return super.onUnbind(intent)
    }

    internal fun execute(action: String): Boolean {
        return when (action) {
            "back" -> performGlobalAction(GLOBAL_ACTION_BACK)
            "home" -> performGlobalAction(GLOBAL_ACTION_HOME)
            "recents" -> performGlobalAction(GLOBAL_ACTION_RECENTS)
            "notifications" -> performGlobalAction(GLOBAL_ACTION_NOTIFICATIONS)
            "quick_settings" -> performGlobalAction(GLOBAL_ACTION_QUICK_SETTINGS)
            "scroll_down" -> dispatchVerticalSwipe(down = true)
            "scroll_up" -> dispatchVerticalSwipe(down = false)
            else -> false
        }
    }

    private fun dispatchVerticalSwipe(down: Boolean): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N) return false
        val metrics = resources.displayMetrics
        val x = metrics.widthPixels * 0.5f
        val low = metrics.heightPixels * 0.78f
        val high = metrics.heightPixels * 0.30f
        val path = Path().apply {
            moveTo(x, if (down) low else high)
            lineTo(x, if (down) high else low)
        }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0, 360))
            .build()
        return dispatchGesture(gesture, null, null)
    }
}

object AccessibilityRuntime {
    @Volatile private var activeService: ELAgentAccessibilityService? = null

    internal fun attach(service: ELAgentAccessibilityService) {
        activeService = service
    }

    internal fun detach(service: ELAgentAccessibilityService) {
        if (activeService === service) activeService = null
    }

    fun perform(action: String): Boolean = activeService?.execute(action) == true
}
