package ir.mrsiavash.elagent

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.os.Build
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

/**
 * Explicit, narrow owner-commanded navigation only.
 * This service does not retrieve window content or click arbitrary app controls.
 */
class ELAgentAccessibilityService : AccessibilityService() {
    private companion object {
        const val MAX_READ_DEPTH = 24
        const val MAX_READ_NODES = 500
        const val MAX_READ_CHARS = 6_000
    }
    override fun onServiceConnected() {
        super.onServiceConnected()
        AccessibilityRuntime.attach(this)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit


    /**
     * Reads visible accessibility text only after an explicit owner command.
     * Password and editable nodes are excluded; output is bounded and stays on-device.
     */
    internal fun readActivePage(): String {
        val root = runCatching { rootInActiveWindow }.getOrNull() ?: return ""
        val lines = LinkedHashSet<String>()
        var visited = 0
        var totalChars = 0

        fun visit(node: AccessibilityNodeInfo?, depth: Int) {
            if (node == null || depth > MAX_READ_DEPTH ||
                visited >= MAX_READ_NODES || totalChars >= MAX_READ_CHARS
            ) return
            visited++
            if (node.isVisibleToUser && !node.isPassword && !node.isEditable) {
                val candidates = listOf(
                    node.text?.toString().orEmpty(),
                    node.contentDescription?.toString().orEmpty()
                )
                for (candidate in candidates) {
                    val clean = candidate.replace(Regex("\\s+"), " ").trim()
                    if (clean.length >= 2 && clean !in lines && totalChars < MAX_READ_CHARS) {
                        val bounded = clean.take(MAX_READ_CHARS - totalChars)
                        lines.add(bounded)
                        totalChars += bounded.length
                    }
                }
            }
            for (index in 0 until node.childCount) {
                if (visited >= MAX_READ_NODES || totalChars >= MAX_READ_CHARS) break
                val child = runCatching { node.getChild(index) }.getOrNull()
                try {
                    visit(child, depth + 1)
                } finally {
                    runCatching { child?.recycle() }
                }
            }
        }

        try {
            visit(root, 0)
        } finally {
            runCatching { root.recycle() }
        }
        return lines.joinToString("\n").take(MAX_READ_CHARS)
    }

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

    fun readActivePage(): String = activeService?.readActivePage().orEmpty()
}
