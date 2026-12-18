package ir.mrsiavash.elagent

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import org.json.JSONTokener
import java.net.URLEncoder
import java.nio.charset.StandardCharsets

/**
 * SIA's owner-operated browser. Voice capture is one-shot and begins only after
 * the microphone button is tapped. Page text is extracted from this WebView only
 * after the explicit "read page" command and is never uploaded to a provider.
 */
class BrowserActivity : Activity() {
    private lateinit var browser: WebView
    private lateinit var address: EditText
    private lateinit var status: TextView
    private lateinit var voiceController: LocalVoiceController
    private lateinit var microphoneButton: Button
    private var waitingForMicrophonePermission = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        buildInterface()
        configureBrowser()
        voiceController = LocalVoiceController(
            activity = this,
            onStatus = { message -> runOnUiThread { status.text = message } },
            onTranscript = { transcript -> runOnUiThread { handleVoiceCommand(transcript) } },
            onFinished = { runOnUiThread { microphoneButton.isEnabled = true; microphoneButton.text = "🎙 فرمان صوتی" } },
            onPartialTranscript = { partial -> runOnUiThread { status.text = "در حال شنیدن: $partial" } }
        )

        val initialUrl = intent.getStringExtra(EXTRA_URL)
        if (!initialUrl.isNullOrBlank()) loadWebAddress(initialUrl) else loadGoogle()
    }

    private fun buildInterface() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.rgb(10, 15, 29))
            setPadding(dp(12), dp(12), dp(12), dp(10))
        }
        val header = TextView(this).apply {
            text = "SIA  ·  مرورگر هوشمند"
            textSize = 21f
            setTextColor(Color.rgb(231, 238, 255))
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(4), dp(5), dp(4), dp(12))
        }
        root.addView(header, LinearLayout.LayoutParams(-1, dp(48)))

        val addressRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        address = EditText(this).apply {
            hint = "نشانی سایت یا عبارت جست‌وجو"
            textSize = 14f
            singleLine = true
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
            setTextColor(Color.WHITE)
            setHintTextColor(Color.rgb(145, 158, 181))
            setBackgroundColor(Color.rgb(27, 37, 58))
            setPadding(dp(12), 0, dp(12), 0)
        }
        addressRow.addView(address, LinearLayout.LayoutParams(0, dp(48), 1f))
        val go = actionButton("برو", Color.rgb(32, 180, 177)) { loadWebAddress(address.text.toString()) }
        addressRow.addView(go, LinearLayout.LayoutParams(dp(68), dp(48)).apply { leftMargin = dp(8) })
        root.addView(addressRow)

        browser = WebView(this)
        root.addView(browser, LinearLayout.LayoutParams(-1, 0, 1f).apply {
            topMargin = dp(10)
            bottomMargin = dp(8)
        })

        status = TextView(this).apply {
            text = "برای فرمان صوتی، دکمهٔ میکروفون را لمس کن."
            textSize = 12f
            setTextColor(Color.rgb(170, 190, 215))
            setPadding(dp(4), dp(5), dp(4), dp(7))
        }
        root.addView(status, LinearLayout.LayoutParams(-1, ViewGroup.LayoutParams.WRAP_CONTENT))

        val controls = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        controls.addView(actionButton("‹", Color.rgb(45, 59, 83)) {
            if (browser.canGoBack()) browser.goBack() else status.text = "صفحهٔ قبلی وجود ندارد."
        }, weightedButtonParams())
        controls.addView(actionButton("↻", Color.rgb(45, 59, 83)) {
            browser.reload()
        }, weightedButtonParams())
        microphoneButton = actionButton("🎙 فرمان صوتی", Color.rgb(33, 151, 178)) {
            startVoiceCapture()
        }
        controls.addView(microphoneButton, weightedButtonParams())
        controls.addView(actionButton("خواندن صفحه", Color.rgb(126, 91, 190)) {
            readCurrentPage()
        }, weightedButtonParams())
        root.addView(controls, LinearLayout.LayoutParams(-1, dp(52)))
        setContentView(root)
    }

    private fun configureBrowser() {
        browser.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            allowFileAccess = false
            allowContentAccess = false
            javaScriptCanOpenWindowsAutomatically = false
            setSupportMultipleWindows(false)
            mixedContentMode = android.webkit.WebSettings.MIXED_CONTENT_NEVER_ALLOW
            builtInZoomControls = true
            displayZoomControls = false
            safeBrowsingEnabled = true
        }
        browser.webChromeClient = WebChromeClient()
        browser.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                val scheme = request?.url?.scheme?.lowercase()
                return scheme != "https" && scheme != "http"
            }

            override fun onPageStarted(view: WebView?, url: String?, favicon: android.graphics.Bitmap?) {
                super.onPageStarted(view, url, favicon)
                status.text = "در حال بارگذاری صفحه…"
                if (!url.isNullOrBlank()) address.setText(url)
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                super.onPageFinished(view, url)
                status.text = "صفحه آماده است. برای خواندن، بگو «سیا صفحه رو بخون»."
                if (!url.isNullOrBlank()) address.setText(url)
            }
        }
    }

    private fun startVoiceCapture() {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            waitingForMicrophonePermission = true
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), MICROPHONE_PERMISSION_REQUEST)
            status.text = "برای فرمان صوتی، مجوز میکروفون را در Android تأیید کن."
            return
        }
        microphoneButton.isEnabled = false
        microphoneButton.text = "در حال شنیدن…"
        if (!voiceController.start()) {
            microphoneButton.isEnabled = true
            microphoneButton.text = "🎙 فرمان صوتی"
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == MICROPHONE_PERMISSION_REQUEST && waitingForMicrophonePermission) {
            waitingForMicrophonePermission = false
            if (grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED) startVoiceCapture()
            else status.text = "بدون مجوز میکروفون، فرمان صوتی فعال نمی‌شود."
        }
    }

    private fun handleVoiceCommand(transcript: String) {
        status.text = "شنیده‌شده: $transcript"
        microphoneButton.isEnabled = true
        microphoneButton.text = "🎙 فرمان صوتی"
        when (VoiceIntentResolver.resolve(transcript)) {
            "google_search" -> loadGoogle()
            "read_page" -> readCurrentPage()
            "access_back" -> if (browser.canGoBack()) browser.goBack() else status.text = "صفحهٔ قبلی وجود ندارد."
            else -> {
                val target = VoiceIntentResolver.extractAppLaunchTarget(transcript)
                if (target != null && target.contains("گوگل")) loadGoogle()
                else status.text = "این فرمان در مرورگر پشتیبانی نمی‌شود. از «گوگل رو سرچ کن» یا «صفحه رو بخون» استفاده کن."
            }
        }
    }

    private fun loadGoogle() {
        loadWebAddress("https://www.google.com")
    }

    private fun loadWebAddress(raw: String) {
        val value = raw.trim()
        if (value.isBlank()) return
        val url = when {
            value.startsWith("https://", true) || value.startsWith("http://", true) -> value
            value.contains(".") && !value.contains(" ") -> "https://$value"
            else -> "https://www.google.com/search?q=" +
                URLEncoder.encode(value, StandardCharsets.UTF_8.name())
        }
        val uri = runCatching { android.net.Uri.parse(url) }.getOrNull()
        if (uri == null || (uri.scheme != "https" && uri.scheme != "http")) {
            status.text = "فقط نشانی‌های وب HTTP و HTTPS پذیرفته می‌شوند."
            return
        }
        browser.loadUrl(uri.toString())
    }

    private fun readCurrentPage() {
        status.text = "در حال استخراج متن قابل‌مشاهدهٔ همین صفحه…"
        val script = "(function(){var b=document.body;if(!b)return '';return (b.innerText||'').slice(0,6000);})()"
        browser.evaluateJavascript(script) { raw ->
            val pageText = runCatching { JSONTokener(raw ?: "\"\"").nextValue() as? String }.getOrNull()
                ?.replace(Regex("\\s+"), " ")
                ?.trim()
                .orEmpty()
            if (pageText.isBlank()) {
                status.text = "متن قابل‌خواندنی در این صفحه پیدا نشد."
                voiceController.speak("متن قابل‌خواندنی در این صفحه پیدا نشد.")
            } else {
                status.text = "متن صفحه فقط روی همین گوشی خوانده می‌شود؛ به اینترنت یا هوش مصنوعی ارسال نمی‌شود."
                voiceController.speak(pageText.take(1_100))
            }
        }
    }

    private fun actionButton(label: String, color: Int, action: () -> Unit): Button =
        Button(this).apply {
            text = label
            isAllCaps = false
            textSize = 12f
            setTextColor(Color.WHITE)
            backgroundTintList = android.content.res.ColorStateList.valueOf(color)
            setOnClickListener { action() }
        }

    private fun weightedButtonParams() = LinearLayout.LayoutParams(0, dp(48), 1f).apply {
        marginStart = dp(3)
        marginEnd = dp(3)
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    @Deprecated("Deprecated in Android API; retained for consistent back behavior.")
    override fun onBackPressed() {
        if (::browser.isInitialized && browser.canGoBack()) browser.goBack() else super.onBackPressed()
    }

    override fun onDestroy() {
        if (::voiceController.isInitialized) voiceController.close()
        if (::browser.isInitialized) {
            browser.stopLoading()
            browser.destroy()
        }
        super.onDestroy()
    }

    companion object {
        const val EXTRA_URL = "ir.mrsiavash.elagent.browser.URL"
        private const val MICROPHONE_PERMISSION_REQUEST = 702
    }
}
