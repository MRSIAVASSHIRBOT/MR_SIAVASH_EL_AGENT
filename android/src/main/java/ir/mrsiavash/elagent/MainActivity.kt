package ir.mrsiavash.elagent

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.res.ColorStateList
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import android.content.ContentValues
import android.content.ClipData
import android.graphics.BitmapFactory
import android.graphics.Color
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import android.content.pm.PackageManager
import android.provider.ContactsContract
import android.provider.MediaStore
import android.provider.Settings
import android.app.AppOpsManager
import android.app.NotificationManager
import android.app.AlarmManager
import android.content.ComponentName
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import android.os.Build
import android.os.Environment
import android.os.PowerManager
import android.view.ViewGroup
import android.widget.Button
import android.text.InputType
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import java.time.Instant
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class MainActivity : Activity() {
    companion object {
        private const val STATE_PENDING_PHOTO_URI = "pending_photo_uri"
    }

    private val executor = Executors.newSingleThreadExecutor()
    private val plannerExecutor = Executors.newSingleThreadExecutor()
    private lateinit var store: SecureStore
    private lateinit var assistantAnswerRouter: FreeAssistantAnswerRouter
    private val visibleAssistantTurns = mutableListOf<String>()
    private lateinit var status: TextView
    private lateinit var transcriptView: TextView
    private lateinit var commandInput: EditText
    private lateinit var commandButton: Button
    private lateinit var assistantAnswerView: TextView
    private lateinit var aiConversationView: TextView
    private lateinit var aiQuestionInput: EditText
    private lateinit var aiQuestionButton: Button
    private lateinit var hubUrl: EditText
    private lateinit var pairingCode: EditText
    private lateinit var voiceController: LocalVoiceController
    private lateinit var voiceButton: Button
    private lateinit var taskButton: Button
    private var voiceActive = false
    private val recordAudioRequest = 4102
    private val callPhoneRequest = 4106
    private val readContactsRequest = 4107
    private val postNotificationsRequest = 4108
    private val genericPermissionRequest = 4109
    private val reminderPermissionRequest = 4110
    private val cameraStoragePermissionRequest = 4111
    private val cameraCaptureRequest = 4112
    private var pendingPhotoUri: Uri? = null
    private var pendingReminderDraft: ReminderDraft? = null
    private var pendingGenericPermissionLabel: String? = null
    private lateinit var accessStatusView: TextView
    private var pendingContactLookupName: String? = null
    private var pendingCallNumber: String? = null
    private var pendingCallName: String? = null
    private var pendingCallAfterPermission = false
    private val openDocumentRequest = 4103
    private lateinit var documentPreview: TextView
    private lateinit var plannerRequest: EditText
    private lateinit var plannerButton: Button
    private lateinit var plannerOutput: TextView
    private lateinit var executionStatus: TextView
    private lateinit var executionNextButton: Button
    private lateinit var executionVerifyButton: Button
    private var executionSession: AgentPlanExecutionSession? = null
    private var plannerFailureMessage: String? = "هنوز طرحی ساخته نشده است."
    private var pendingDocumentStepId: String? = null
    private var activityInForeground = false
    private val executionDocumentRequest = 4104

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        store = SecureStore(this)
        assistantAnswerRouter = FreeAssistantAnswerRouter(store)
        pendingPhotoUri = savedInstanceState?.getString(STATE_PENDING_PHOTO_URI)?.let(Uri::parse)
        ReminderManager.ensureNotificationChannel(this)
        executionSession = runCatching {
            store.executionSnapshot()?.let { AgentPlanExecutionSession.restore(it) }
        }.onFailure {
            plannerFailureMessage = "بازیابی امن طرح قبلی ناموفق بود؛ برای جلوگیری از اجرای ناخواسته، طرح بازیابی نشد."
        }.getOrNull()
        val shell = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(Color.rgb(10, 16, 29), Color.rgb(20, 24, 44), Color.rgb(12, 24, 35)))
        }
        val pageHost = android.widget.FrameLayout(this)
        fun createPage(): Pair<ScrollView, LinearLayout> {
            val content = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                val density = resources.displayMetrics.density
            setPadding((22 * density).toInt(), (28 * density).toInt(), (22 * density).toInt(), (28 * density).toInt())
                background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(Color.rgb(13, 21, 37), Color.rgb(20, 25, 45)))
            }
            val page = ScrollView(this).apply {
                isFillViewport = true
                addView(content)
            }
            pageHost.addView(page, android.widget.FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
            ))
            return page to content
        }
        val (homePage, homeContent) = createPage()
        val (aiPage, aiContent) = createPage()
        val (toolsPage, toolsContent) = createPage()
        val (settingsPage, settingsContent) = createPage()
        val pages = listOf(homePage, aiPage, toolsPage, settingsPage)
        val navigation = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(8, 8, 8, 12)
            background = GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, intArrayOf(Color.rgb(23, 31, 51), Color.rgb(26, 29, 48)))
        }
        val navigationButtons = mutableListOf<Button>()
        fun selectPage(index: Int) {
            pages.forEachIndexed { pageIndex, page ->
                page.visibility = if (pageIndex == index) ViewGroup.VISIBLE else ViewGroup.GONE
            }
            navigationButtons.forEachIndexed { buttonIndex, button ->
                val selected = buttonIndex == index
                button.background = GradientDrawable(
                    GradientDrawable.Orientation.TOP_BOTTOM,
                    intArrayOf(if (selected) Color.rgb(83, 112, 183) else Color.rgb(26, 34, 49),
                        if (selected) Color.rgb(62, 72, 132) else Color.rgb(20, 27, 40))
                ).apply { cornerRadius = (10 * resources.displayMetrics.density) }
                button.setTextColor(if (selected) Color.rgb(245, 248, 255) else Color.rgb(155, 170, 190))
                button.elevation = (if (selected) 2 else 0) * resources.displayMetrics.density
            }
        }
        listOf("خانه", "هوش مصنوعی", "ابزارها", "تنظیمات").forEachIndexed { index, label ->
            val button = Button(this).apply {
                text = label
                textSize = 12f
                isAllCaps = false
                val density = resources.displayMetrics.density
                setPadding((4 * density).toInt(), (8 * density).toInt(), (4 * density).toInt(), (8 * density).toInt())
                minimumHeight = (48 * density).toInt()
                tag = "navigation"
                setOnClickListener { selectPage(index) }
            }
            navigationButtons += button
            navigation.addView(button, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        }
        shell.addView(pageHost, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f
        ))
        shell.addView(navigation, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ))
        setContentView(shell)
        selectPage(0)
        var root: LinearLayout = homeContent
        val density = resources.displayMetrics.density
        val heroCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding((20 * density).toInt(), (22 * density).toInt(), (20 * density).toInt(), (22 * density).toInt())
            background = GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                intArrayOf(Color.rgb(31, 55, 91), Color.rgb(48, 42, 83), Color.rgb(19, 35, 54))
            ).apply {
                cornerRadius = 24 * density
                setStroke((1 * density).toInt(), Color.rgb(92, 123, 177))
            }
            addView(TextView(this@MainActivity).apply {
                text = "MR SIAVASH  ·  EL AGENT"
                textSize = 12f
                letterSpacing = 0.08f
                setTextColor(Color.rgb(67, 174, 193))
            })
            addView(TextView(this@MainActivity).apply {
                text = "سلام! من سیا هستم"
                textSize = 27f
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                setTextColor(Color.rgb(245, 249, 255))
                setPadding(0, (10 * density).toInt(), 0, (6 * density).toInt())
            })
            addView(TextView(this@MainActivity).apply {
                text = "بگو چه کاری داری؛ یا بنویس. من فرمان را بررسی می‌کنم و نتیجه را همین‌جا نشان می‌دهم."
                textSize = 14f
                setLineSpacing(2 * density, 1f)
                setTextColor(Color.rgb(204, 220, 230))
            })
            addView(TextView(this@MainActivity).apply {
                text = "نسخهٔ ۰٫۹٫۰ · صدای فارسی آفلاین"
                textSize = 11f
                setTextColor(Color.rgb(255, 190, 126))
                setPadding(0, (12 * density).toInt(), 0, 0)
            })
        }
        homeContent.addView(heroCard, fieldParams())
        val quickActions = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, (4 * density).toInt(), 0, (4 * density).toInt())
            val items = listOf(
                "🕒 ساعت" to { processUserCommand("سیا ساعت چنده؟") },
                "🔋 باتری" to { processUserCommand("شارژ باتری چقدره؟") },
                "🔦 چراغ" to { processUserCommand("چراغ‌قوه رو روشن کن") },
                "🧰 ابزارها" to { selectPage(2) }
            )
            items.forEach { (label, action) ->
                addView(Button(this@MainActivity).apply {
                    text = label
                    textSize = 12f
                    isAllCaps = false
                    setOnClickListener { action() }
                }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            }
        }
        homeContent.addView(quickActions, fieldParams())
        root = settingsContent
        root.addView(TextView(this).apply {
            text = "تنظیمات دستیار"
            textSize = 19f
            setTextColor(Color.rgb(126, 190, 255))
        }, fieldParams())
        root.addView(TextView(this).apply {
            text = "صدای دستیار"
            textSize = 18f
            setTextColor(Color.rgb(190, 160, 255))
        }, fieldParams())
        val speechEnabledToggle = Switch(this).apply {
            text = "پاسخ صوتی فارسی · آفلاین"
            textSize = 15f
            setTextColor(Color.rgb(232, 238, 248))
            isChecked = true
            setOnCheckedChangeListener { _, checked ->
                if (::voiceController.isInitialized) voiceController.setSpeechEnabled(checked)
            }
        }
        root.addView(speechEnabledToggle, fieldParams())
        val speechVoiceButton = Button(this).apply {
            text = "انتخاب صدای فارسی"
            isAllCaps = false
            setOnClickListener {
                val selected = voiceController.cyclePersianVoice()
                text = "صدای فارسی: $selected"
                voiceController.speak("صدای فارسی $selected انتخاب شد.")
            }
        }
        root.addView(speechVoiceButton, buttonParams())
        root.addView(TextView(this).apply {
            text = "صدای فارسی و انگلیسی کاملاً آفلاین. Powered by tiny-ava (Mehdi Allahyari / OncillaAI)."
            textSize = 11f
            setTextColor(Color.rgb(165, 177, 201))
        }, fieldParams())
        root.addView(Button(this).apply {
            text = "دربارهٔ صدا و مجوزها"
            isAllCaps = false
            setOnClickListener { showThirdPartyNotices() }
        }, buttonParams())
        root.addView(TextView(this).apply {
            text = "سرعت گفتار"
            textSize = 13f
            setTextColor(Color.rgb(126, 190, 255))
        }, fieldParams())
        val speechSpeed = SeekBar(this).apply {
            max = 50
            progress = 19
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                    if (fromUser && ::voiceController.isInitialized) voiceController.setSpeechSpeed(0.75f + progress / 100f)
                }
                override fun onStartTrackingTouch(seekBar: SeekBar?) = Unit
                override fun onStopTrackingTouch(seekBar: SeekBar?) = Unit
            })
        }
        root.addView(speechSpeed, fieldParams())
        root.addView(TextView(this).apply {
            text = "بلندی صدای دستیار"
            textSize = 13f
            setTextColor(Color.rgb(255, 190, 126))
        }, fieldParams())
        val speechVolume = SeekBar(this).apply {
            max = 100
            progress = 92
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                    if (fromUser && ::voiceController.isInitialized) voiceController.setSpeechVolume(progress / 100f)
                }
                override fun onStartTrackingTouch(seekBar: SeekBar?) = Unit
                override fun onStopTrackingTouch(seekBar: SeekBar?) = Unit
            })
        }
        root.addView(speechVolume, fieldParams())
        val speechActions = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(Button(this@MainActivity).apply { text = "مکث"; isAllCaps = false; setOnClickListener { if (::voiceController.isInitialized) voiceController.pauseSpeaking() } }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(Button(this@MainActivity).apply { text = "ادامه"; isAllCaps = false; setOnClickListener { if (::voiceController.isInitialized) voiceController.resumeSpeaking() } }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(Button(this@MainActivity).apply { text = "توقف"; isAllCaps = false; setOnClickListener { if (::voiceController.isInitialized) voiceController.stopSpeaking() } }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        }
        root.addView(speechActions, fieldParams())
        hubUrl = EditText(this).apply {
            hint = "آدرس امن Hub (https://...)"
            setTextColor(Color.WHITE)
            setHintTextColor(Color.rgb(142, 158, 180))
            setSingleLine(true)
        }
        pairingCode = EditText(this).apply {
            hint = "کد یک‌بارمصرف اتصال"
            setTextColor(Color.WHITE)
            setHintTextColor(Color.rgb(142, 158, 180))
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            setSingleLine(true)
        }
        root.addView(hubUrl, fieldParams())
        root.addView(pairingCode, fieldParams())
        root.addView(Button(this).apply {
            text = "اتصال به Hub"
            backgroundTintList = ColorStateList.valueOf(Color.rgb(89, 166, 230))
            setTextColor(Color.BLACK)
            setOnClickListener {
                val url = hubUrl.text.toString()
                val code = pairingCode.text.toString()
                setBusy("در حال اتصال…")
                executor.execute {
                    runCatching { HubClient(store).pair(url, code) }
                        .onSuccess { message -> runOnUiThread { pairingCode.text.clear(); setStatus(message); scheduleHeartbeat() } }
                        .onFailure { error -> runOnUiThread { setStatus(error.message ?: "Pairing failed.") } }
                }
            }
        }, buttonParams())
        root.addView(Button(this).apply {
            text = "بررسی اتصال"
            backgroundTintList = ColorStateList.valueOf(Color.rgb(74, 145, 210))
            setTextColor(Color.BLACK)
            setOnClickListener {
                setBusy("در حال بررسی ارتباط…")
                executor.execute {
                    runCatching { HubClient(store).heartbeat() }
                        .onSuccess { message -> runOnUiThread { setStatus(message) } }
                        .onFailure { error -> runOnUiThread { setStatus(error.message ?: "Heartbeat failed.") } }
                }
            }
        }, buttonParams())
        taskButton = Button(this).apply {
            text = "بررسی کارهای جدید"
            backgroundTintList = ColorStateList.valueOf(Color.rgb(27, 35, 50))
            setTextColor(Color.rgb(190, 160, 255))
            setOnClickListener {
                val hub = HubClient(store)
                if (!hub.isPaired()) {
                    setStatus("ابتدا دستگاه را با Hub جفت کن.")
                    return@setOnClickListener
                }
                isEnabled = false
                setBusy("Checking for one owner-authorized task…")
                executor.execute {
                    val result = runCatching { hub.claimTask() }
                    runOnUiThread {
                        taskButton.isEnabled = true
                        result.onSuccess { claim ->
                            if (!hub.isPaired()) {
                                setStatus("اتصال دستگاه هنگام بررسی تغییر کرد؛ هیچ اقدامی تأیید یا اجرا نشد.")
                            } else if (claim == null) {
                                setStatus("کار پشتیبانی‌شده‌ای برای اجرا پیدا نشد.")
                            } else {
                                showTaskApproval(claim)
                            }
                        }.onFailure { error ->
                            setStatus(error.message ?: "Could not check Hub tasks.")
                        }
                    }
                }
            }
        }
        root.addView(taskButton, buttonParams())
        root = homeContent
        voiceButton = Button(this).apply {
            text = "🎙  صحبت با سیا"
            textSize = 18f
            isAllCaps = false
            minHeight = 72
            backgroundTintList = ColorStateList.valueOf(Color.rgb(74, 145, 210))
            setTextColor(Color.BLACK)
            setOnClickListener { toggleVoice() }
        }
        root.addView(voiceButton, buttonParams())
        root.addView(TextView(this).apply {
            text = "برای صحبت، دکمه را بزن و بعد از شنیدن صدای آماده‌بودن حرف بزن."
            textSize = 12f
            setTextColor(Color.rgb(164, 184, 198))
        }, fieldParams())
        root.addView(TextView(this).apply {
            text = "یا اینجا بنویس"
            textSize = 14f
            setTextColor(Color.rgb(190, 160, 255))
        }, fieldParams())
        commandInput = EditText(this).apply {
            hint = "مثلاً: سیا، مرورگر رو باز کن"
            setTextColor(Color.WHITE)
            setHintTextColor(Color.rgb(142, 158, 180))
            minLines = 2
            maxLines = 4
            gravity = android.view.Gravity.TOP or android.view.Gravity.START
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            setPadding((16 * resources.displayMetrics.density).toInt(), (14 * resources.displayMetrics.density).toInt(),
                (16 * resources.displayMetrics.density).toInt(), (14 * resources.displayMetrics.density).toInt())
            background = GradientDrawable().apply {
                setColor(Color.rgb(21, 31, 46))
                cornerRadius = 16 * resources.displayMetrics.density
                setStroke((1 * resources.displayMetrics.density).toInt(), Color.rgb(50, 67, 87))
            }
        }
        root.addView(commandInput, fieldParams())
        commandButton = Button(this).apply {
            text = "ارسال"
            textSize = 16f
            isAllCaps = false
            backgroundTintList = ColorStateList.valueOf(Color.rgb(74, 145, 210))
            setTextColor(Color.BLACK)
            setOnClickListener { submitTextCommand() }
        }
        root.addView(commandButton, buttonParams())
        root.addView(TextView(this).apply {
            text = "متن فرمان تو"
            textSize = 13f
            setTextColor(Color.rgb(190, 160, 255))
        }, fieldParams())
        transcriptView = TextView(this).apply {
            text = "هنوز گفتاری ثبت نشده است."
            textSize = 15f
            setTextColor(Color.rgb(232, 238, 248))
            setTextIsSelectable(true)
            setPadding(16, 14, 16, 14)
            background = GradientDrawable().apply {
                setColor(Color.rgb(23, 32, 47))
                cornerRadius = 18f
                setStroke(1, Color.rgb(40, 53, 73))
            }
        }
        root.addView(transcriptView, fieldParams())
        root.addView(TextView(this).apply {
            text = "پاسخ سیا"
            textSize = 13f
            setTextColor(Color.rgb(190, 160, 255))
        }, fieldParams())
        assistantAnswerView = TextView(this).apply {
            text = "گفت‌وگو از اینجا شروع می‌شود. هر بار می‌توانی به پیام قبلی اشاره کنی."
            textSize = 15f
            setTextColor(Color.rgb(232, 238, 248))
            setTextIsSelectable(true)
            setPadding(16, 14, 16, 14)
            background = GradientDrawable().apply {
                setColor(Color.rgb(23, 32, 47))
                cornerRadius = 18f
                setStroke(1, Color.rgb(40, 53, 73))
            }
        }
        root.addView(assistantAnswerView, fieldParams())
        root.addView(Button(this).apply {
            text = "گفت‌وگوی تازه"
            isAllCaps = false
            setOnClickListener {
                assistantAnswerRouter.clearConversation()
                visibleAssistantTurns.clear()
                assistantAnswerView.text = "گفت‌وگوی تازه آماده است."
                setStatus("گفت‌وگوی قبلی از حافظهٔ موقت پاک شد.")
            }
        }, buttonParams())
        root.addView(TextView(this).apply {
            text = "مثلاً بگو: «سیا، ساعت چنده؟»، «چراغ‌قوه رو روشن کن» یا «به علی زنگ بزن»."
            textSize = 12f
            setTextColor(Color.rgb(172, 186, 202))
        }, fieldParams())
        root = toolsContent
        root.addView(TextView(this).apply {
            text = "ابزارهای کاربردی"
            textSize = 21f
            setTextColor(Color.rgb(190, 160, 255))
        }, fieldParams())
        root.addView(TextView(this).apply { text = "دسترسی‌ها و حریم خصوصی"; textSize = 15f; setTextColor(Color.rgb(126, 190, 255)) }, fieldParams())
        addPermissionCenterControls(root)
        root.addView(TextView(this).apply { text = "یادآورها"; textSize = 15f; setTextColor(Color.rgb(92, 185, 138)) }, fieldParams())
        addReminderControls(root)
        root.addView(TextView(this).apply { text = "دوربین و تصویر"; textSize = 15f; setTextColor(Color.rgb(255, 190, 126)) }, fieldParams())
        addCameraControls(root)
        root.addView(TextView(this).apply { text = "پخش و رسانه"; textSize = 15f; setTextColor(Color.rgb(67, 174, 193)) }, fieldParams())
        addMediaControls(root)
        root.addView(Button(this).apply {
            text = "مدل‌های آفلاین · Whisper و مدل‌های زبانی"
            isAllCaps = false
            backgroundTintList = ColorStateList.valueOf(Color.rgb(37, 52, 72))
            setTextColor(Color.rgb(232, 242, 250))
            setOnClickListener {
                startActivity(Intent(this@MainActivity, OfflineModelsActivity::class.java))
            }
        }, buttonParams())
        root.addView(Button(this).apply {
            text = "بازکردن ChatGPT"
            backgroundTintList = ColorStateList.valueOf(Color.rgb(27, 35, 50))
            setTextColor(Color.rgb(104, 196, 218))
            setOnClickListener {
                runCatching { launchAllowlisted("chatgpt") }
                    .onFailure { setStatus(it.message ?: "Could not open ChatGPT.") }
            }
        }, buttonParams())
        root.addView(Button(this).apply {
            text = "بازکردن مرورگر"
            backgroundTintList = ColorStateList.valueOf(Color.rgb(27, 35, 50))
            setTextColor(Color.rgb(104, 196, 218))
            setOnClickListener {
                runCatching { launchAllowlisted("browser") }
                    .onFailure { setStatus(it.message ?: "Could not open browser.") }
            }
        }, buttonParams())
        root.addView(Button(this).apply {
            text = "انتخاب و پیش‌نمایش فایل متنی"
            backgroundTintList = ColorStateList.valueOf(Color.rgb(27, 35, 50))
            setTextColor(Color.rgb(104, 196, 218))
            setOnClickListener {
                runCatching {
                    startActivityForResult(AndroidDocumentAccess.createOpenDocumentIntent(), openDocumentRequest)
                }.onFailure { setStatus(it.message ?: "بازکردن انتخاب‌گر فایل ناموفق بود.") }
            }
        }, buttonParams())
        documentPreview = TextView(this).apply {
            text = "فایل فقط پس از انتخاب تو خوانده می‌شود؛ پیش‌نمایش تا ۶۴ کیلوبایت است و به فضای ابری فرستاده نمی‌شود."
            textSize = 13f
            setTextColor(Color.rgb(214, 225, 238))
            setTextIsSelectable(true)
        }
        root.addView(documentPreview, fieldParams())
        root = aiContent
        root.addView(TextView(this).apply {
            text = "دستیار هوشمند"
            textSize = 21f
            setTextColor(Color.rgb(190, 160, 255))
        }, fieldParams())
        root.addView(TextView(this).apply {
            text = "درخواستت را بگو؛ سیا آن را به یک برنامهٔ قابل بررسی تبدیل می‌کند."
            textSize = 17f
            setTextColor(Color.rgb(104, 196, 218))
        }, fieldParams())
        root.addView(TextView(this).apply {
            text = "گفت‌وگو با سیا"
            textSize = 18f
            setTextColor(Color.rgb(67, 174, 193))
        }, fieldParams())
        aiQuestionInput = EditText(this).apply {
            hint = "سؤالت رو بنویس یا ادامهٔ گفت‌وگو رو بپرس…"
            setTextColor(Color.WHITE)
            setHintTextColor(Color.rgb(142, 158, 180))
            minLines = 2
            maxLines = 4
        }
        root.addView(aiQuestionInput, fieldParams())
        aiQuestionButton = Button(this).apply {
            text = "ارسال پرسش"
            isAllCaps = false
            backgroundTintList = ColorStateList.valueOf(Color.rgb(67, 174, 193))
            setTextColor(Color.rgb(8, 24, 35))
            setOnClickListener { askAssistant(aiQuestionInput.text.toString().trim()) }
        }
        root.addView(aiQuestionButton, buttonParams())
        aiConversationView = TextView(this).apply {
            text = "گفت‌وگو از اینجا شروع می‌شود. می‌توانی به چند پیام اخیر اشاره کنی."
            textSize = 14f
            setTextColor(Color.rgb(232, 238, 248))
            setPadding((16 * density).toInt(), (16 * density).toInt(), (16 * density).toInt(), (16 * density).toInt())
            background = GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                intArrayOf(Color.rgb(28, 37, 61), Color.rgb(38, 35, 67))
            ).apply { cornerRadius = 18 * density }
            setTextIsSelectable(true)
        }
        root.addView(aiConversationView, fieldParams())
        root.addView(Button(this).apply {
            text = "گفت‌وگوی تازه"
            isAllCaps = false
            setOnClickListener {
                assistantAnswerRouter.clearConversation()
                visibleAssistantTurns.clear()
                val emptyMessage = "گفت‌وگوی تازه آماده است."
                assistantAnswerView.text = emptyMessage
                aiConversationView.text = emptyMessage
                setStatus("گفت‌وگوی قبلی از حافظهٔ موقت پاک شد.")
            }
        }, buttonParams())
        root.addView(TextView(this).apply {
            text = "اتصال به مدل‌های هوش مصنوعی"
            textSize = 14f
            setTextColor(Color.rgb(232, 238, 248))
        }, fieldParams())
        root.addView(TextView(this).apply {
            text = "کلیدها در فضای امن همین گوشی نگهداری می‌شوند. اگر سرویس اول پاسخ ندهد، سرویس بعدی امتحان می‌شود. برای کنترل هزینه، طرح و وضعیت صورتحساب حسابت را در پنل همان سرویس ببین."
            textSize = 12f
            setTextColor(Color.rgb(185, 198, 216))
        }, fieldParams())
        addFreeProviderKeyEditor(root, "gemini", "Google Gemini")
        addFreeProviderKeyEditor(root, "openrouter", "OpenRouter")
        root.addView(TextView(this).apply {
            text = "می‌توانی هر سرویس را جداگانه وصل کنی؛ انتخاب مدل و پاسخ‌گویی در پس‌زمینه انجام می‌شود."
            textSize = 12f
            setTextColor(Color.rgb(185, 198, 216))
        }, fieldParams())
        root.addView(TextView(this).apply {
            text = "برای پاسخ آنلاین، فقط متن پرسش یا متن تشخیص‌داده‌شده از گفتار به سرویس فرستاده می‌شود؛ صدای خام میکروفون، فایل‌ها و اطلاعات دستگاه ارسال نمی‌شوند. فرمان‌های دستگاه جداگانه و با قابلیت‌های محدود خود برنامه اجرا می‌شوند."
            textSize = 12f
            setTextColor(Color.rgb(185, 198, 216))
        }, fieldParams())
        plannerRequest = EditText(this).apply {
            hint = "چه کاری می‌خوای انجام بدی؟ درخواستت رو کوتاه و روشن بنویس."
            setTextColor(Color.WHITE)
            setHintTextColor(Color.rgb(142, 158, 180))
            minLines = 3
            maxLines = 5
        }
        root.addView(plannerRequest, fieldParams())
        plannerButton = Button(this).apply {
            text = "بررسی درخواست"
            backgroundTintList = ColorStateList.valueOf(Color.rgb(74, 145, 210))
            setTextColor(Color.BLACK)
            setOnClickListener { generatePlan() }
        }
        root.addView(plannerButton, buttonParams())
        plannerOutput = TextView(this).apply {
            text = "اینجا مراحل پیشنهادی را می‌بینی؛ اجرای هر مرحله فقط پس از تأیید تو انجام می‌شود."
            textSize = 14f
            setTextColor(Color.rgb(232, 238, 248))
            setTextIsSelectable(true)
        }
        root.addView(plannerOutput, fieldParams())
        executionSession?.let { restored ->
            plannerOutput.text = AgentPlanPolicy.render(restored.plan)
            if (restored.records().any { it.state == PlanStepState.UNKNOWN_OUTCOME }) {
                plannerOutput.append("\n\nبازیابی پس از توقف برنامه: نتیجهٔ یک اقدام قبلی نامشخص است. آن اقدام دوباره اجرا نخواهد شد.")
            }
        }
        executionStatus = TextView(this).apply {
            text = "پیش از هر اقدام، از تو تأیید می‌گیرم."
            textSize = 13f
            setTextColor(Color.rgb(185, 198, 216))
            setTextIsSelectable(true)
        }
        root.addView(executionStatus, fieldParams())
        executionNextButton = Button(this).apply {
            text = "تأیید و اجرای مرحلهٔ بعد"
            backgroundTintList = ColorStateList.valueOf(Color.rgb(74, 145, 210))
            setTextColor(Color.BLACK)
            visibility = ViewGroup.GONE
            setOnClickListener { confirmNextPlanStep() }
        }
        root.addView(executionNextButton, buttonParams())
        executionVerifyButton = Button(this).apply {
            text = "مرحله را بررسی کردم"
            backgroundTintList = ColorStateList.valueOf(Color.rgb(27, 35, 50))
            setTextColor(Color.rgb(104, 196, 218))
            visibility = ViewGroup.GONE
            setOnClickListener { confirmDispatchedStepCompletion() }
        }
        root.addView(executionVerifyButton, buttonParams())
        root = settingsContent
        root.addView(TextView(this).apply {
            text = "اتصال به Hub"
            textSize = 19f
            setTextColor(Color.rgb(190, 160, 255))
        }, fieldParams())
        root.addView(Button(this).apply {
            text = "قطع اتصال این دستگاه"
            backgroundTintList = ColorStateList.valueOf(Color.rgb(69, 38, 48))
            setTextColor(Color.rgb(255, 224, 231))
            setOnClickListener { view ->
                HubCredentialLock.requestUnpair()
                val unpairButton = view as Button
                unpairButton.isEnabled = false
                setBusy("در حال قطع اتصال…")
                executor.execute {
                    val result = runCatching { HubClient(store).unpairLocally(requestAlreadyMarked = true) }
                    runOnUiThread {
                        unpairButton.isEnabled = true
                        result.onSuccess {
                            WorkManager.getInstance(this@MainActivity).cancelUniqueWork("el-agent-heartbeat")
                            setStatus("اطلاعات اتصال این دستگاه پاک شد. برای قطع کامل، دستگاه را از Hub نیز لغو کن.")
                        }.onFailure { error ->
                            setStatus(error.message ?: "قطع اتصال ناموفق بود؛ اطلاعات اتصال حفظ شد.")
                        }
                    }
                }
            }
        }, buttonParams())
        root = homeContent
        status = TextView(this).apply {
            text = "آماده‌به‌کار · منتظر فرمان شما"
            textSize = 14f
            setTextColor(Color.rgb(161, 174, 195))
            val density = resources.displayMetrics.density
            setPadding((16 * density).toInt(), (14 * density).toInt(), (16 * density).toInt(), (14 * density).toInt())
            background = GradientDrawable().apply {
                setColor(Color.rgb(23, 32, 47))
                cornerRadius = (18 * density)
                setStroke((1 * density).toInt(), Color.rgb(40, 53, 73))
            }
        }
        root.addView(status, fieldParams())
        voiceController = LocalVoiceController(this, ::setStatus, ::handleVoiceTranscript, ::finishVoiceUi, ::handleVoicePartialTranscript)
        speechEnabledToggle.isChecked = voiceController.isSpeechEnabled()
        speechVoiceButton.text = "صدای فارسی: " + voiceController.currentPersianVoiceLabel()
        speechSpeed.progress = ((voiceController.speechSpeed() - 0.75f) * 100f).toInt().coerceIn(0, 50)
        speechVolume.progress = (voiceController.speechVolume() * 100f).toInt().coerceIn(0, 100)
        if (HubClient(store).isPaired()) {
            setStatus("دستگاه به Hub متصل است؛ بررسی دوره‌ای ارتباط فعال شد.")
            scheduleHeartbeat()
        }
        applyVisualRefresh(shell)
        selectPage(0)
    }

    private fun applyVisualRefresh(root: android.view.ViewGroup) {
        val scale = resources.displayMetrics.density
        fun dp(value: Int) = (value * scale).toInt()
        fun walk(group: android.view.ViewGroup) {
            for (i in 0 until group.childCount) {
                val view = group.getChildAt(i)
                when (view) {
                    is Button -> {
                        if (view.tag == "navigation") continue
                        val label = view.text?.toString().orEmpty()
                        val isPrimary = label.contains("🎙") || label == "ارسال" || label.contains("ارسال پرسش") || label.contains("ساخت برنامه") ||
                            label.contains("تأیید و اجرای") || label.contains("اجرا") ||
                            label.contains("ذخیره امن") || label.contains("اتصال به Hub")
                        val isDanger = label.contains("حذف کلید") || label.contains("قطع اتصال")
                        val accent = when {
                            label.contains("ساعت") -> Color.rgb(225, 143, 88)
                            label.contains("باتری") -> Color.rgb(151, 112, 220)
                            label.contains("یادآوری") -> Color.rgb(92, 185, 138)
                            label.contains("چراغ") -> Color.rgb(67, 174, 193)
                            label.contains("ابزار") -> Color.rgb(74, 145, 210)
                            label.contains("مدل") || label.contains("Whisper") -> Color.rgb(151, 112, 220)
                            label.contains("دوربین") || label.contains("عکس") -> Color.rgb(225, 143, 88)
                            label.contains("اتصال") || label.contains("Hub") -> Color.rgb(74, 145, 210)
                            label.contains("🎙") || label == "ارسال" -> Color.rgb(67, 174, 193)
                            else -> Color.rgb(91, 126, 190)
                        }
                        val isQuickAccent = label.contains("ساعت") || label.contains("باتری") || label.contains("چراغ") || label.contains("ابزارها") || label.contains("یادآوری")
                        val top = when {
                            isDanger -> Color.rgb(100, 43, 54)
                            isPrimary || isQuickAccent -> accent
                            else -> Color.rgb(35, 43, 66)
                        }
                        val bottom = when {
                            isDanger -> Color.rgb(65, 34, 46)
                            isPrimary || isQuickAccent -> Color.rgb(35, 55, 87)
                            else -> Color.rgb(25, 32, 50)
                        }
                        view.background = GradientDrawable(
                            GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(top, bottom)
                        ).apply { cornerRadius = dp(18).toFloat() }
                        view.setTextColor(Color.rgb(238, 244, 255))
                        view.isAllCaps = false
                        view.textSize = if (label.contains("🎙")) 16f else 14f
                        view.typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                        view.minimumHeight = dp(if (label.contains("🎙")) 64 else 52)
                        view.setPadding(dp(16), dp(12), dp(16), dp(12))
                        view.elevation = dp(2).toFloat()
                    }
                    is EditText -> {
                        view.background = GradientDrawable().apply {
                            setColor(Color.rgb(22, 29, 43))
                            cornerRadius = dp(14).toFloat()
                            setStroke(dp(1), Color.rgb(48, 61, 81))
                        }
                        view.setPadding(dp(14), dp(12), dp(14), dp(12))
                        view.textSize = 15f
                        view.typeface = Typeface.create("sans-serif", Typeface.NORMAL)
                    }
                    is TextView -> {
                        view.typeface = Typeface.create(
                            if (view.textSize / scale >= 19) "sans-serif-medium" else "sans-serif",
                            Typeface.NORMAL
                        )
                        view.letterSpacing = if (view.textSize / scale >= 19) 0.01f else 0f
                    }
                    is android.view.ViewGroup -> walk(view)
                }
            }
        }
        walk(root)
    }

    private fun persistExecutionSession(): Boolean {
        return runCatching {
            val session = executionSession
            if (session == null) store.clearExecutionSnapshot()
            else store.saveExecutionSnapshot(session.toSnapshot())
            true
        }.getOrElse {
            setStatus("ذخیرهٔ امن وضعیت طرح ناموفق بود؛ هیچ اقدام خارجی آغاز نمی‌شود.")
            false
        }
    }

    private fun generatePlan() {
        val requestText = plannerRequest.text.toString()
        if (requestText.isBlank() || requestText.length > 4_000) {
            setStatus("درخواست باید بین ۱ تا ۴۰۰۰ نویسه باشد.")
            return
        }
        val previous = executionSession
        if (previous != null && !previous.isComplete()) {
            AlertDialog.Builder(this)
                .setTitle("جایگزینی طرح ناتمام؟")
                .setMessage(
                    "طرح قبلی هنوز تکمیل نشده است. ممکن است یک اقدام خارجی قبلاً به Android سپرده شده باشد. " +
                        "جایگزینی، وضعیت تأییدنشدهٔ آن طرح را کنار می‌گذارد و هیچ اقدامی را تکرار نمی‌کند."
                )
                .setNegativeButton("ادامهٔ طرح قبلی", null)
                .setPositiveButton("کنارگذاشتن و ساخت طرح جدید") { _, _ ->
                    startPlanGeneration(requestText)
                }
                .show()
        } else {
            startPlanGeneration(requestText)
        }
    }

    private fun startPlanGeneration(requestText: String) {
        executionSession = null
        persistExecutionSession()
        pendingDocumentStepId = null
        plannerFailureMessage = "در حال ساخت طرح؛ هنوز مرحله‌ای برای اجرا وجود ندارد."
        updateExecutionUi()
        plannerButton.isEnabled = false
        plannerOutput.text = "در حال ساخت طرح ساختاریافته با سرویس‌های رایگان…"
        setStatus("درخواست فقط به ارائه‌دهنده‌های رایگانِ دارای کلید ذخیره‌شده ارسال می‌شود.")
        plannerExecutor.execute {
            val result = runCatching {
                val routed = FreeProviderPlanRouter(store).generate(
                    AgentPlanPrompt.SYSTEM_PROMPT,
                    AgentPlanPrompt.userMessage(requestText)
                )
                val plan = AgentPlanParser.parse(routed.json)
                plan to routed
            }
            runOnUiThread {
                plannerButton.isEnabled = true
                result.onSuccess { (plan, routed) ->
                    executionSession = if (plan.steps.isNotEmpty()) AgentPlanExecutionSession(plan) else null
                    persistExecutionSession()
                    pendingDocumentStepId = null
                    plannerFailureMessage = if (plan.steps.isEmpty()) {
                        "طرح اجرایی ساخته نشد؛ مدل برای ادامه به توضیح بیشتر نیاز دارد."
                    } else null
                    plannerOutput.text = AgentPlanPolicy.render(plan)
                    setStatus("طرح از " + routed.provider.label + " دریافت و محلی اعتبارسنجی شد؛ هیچ مرحله‌ای هنوز اجرا نشده است.")
                    updateExecutionUi()
                }.onFailure { error ->
                    plannerFailureMessage = "طرحی برای اجرا وجود ندارد؛ ساخت طرح ناموفق بود. " +
                        (error.message ?: "لطفاً اتصال، کلیدها و سهمیهٔ سرویس‌های رایگان را بررسی کنید.")
                    plannerOutput.text = plannerFailureMessage
                    setStatus("هیچ طرح معتبری تولید نشد؛ درخواست شما در کادر ورودی باقی مانده است.")
                    updateExecutionUi()
                }
            }
        }
    }

    private fun confirmNextPlanStep() {
        val session = executionSession ?: run {
            setStatus("ابتدا یک طرح معتبر تولید کنید.")
            return
        }
        val step = session.nextRunnableStep() ?: run {
            updateExecutionUi()
            return
        }
        val position = session.plan.steps.indexOfFirst { it.id == step.id } + 1
        val detail = describePlanStep(step)
        AlertDialog.Builder(this)
            .setTitle("تأیید مرحلهٔ $position از ${session.plan.steps.size}")
            .setMessage(
                "$detail\n\nاین اقدام فقط پس از تأیید شما آغاز می‌شود. " +
                    "برای بازکردن وب‌سایت، مقصد در مرورگر Android باز خواهد شد. " +
                    "برای فایل، انتخاب‌گر رسمی Android نمایش داده می‌شود."
            )
            .setNegativeButton("انصراف", null)
            .setPositiveButton("تأیید و ادامه") { _, _ -> runReviewedPlanStep(session, step) }
            .show()
    }

    private fun runReviewedPlanStep(session: AgentPlanExecutionSession, step: AgentPlanStep) {
        val actionId = session.actionIdFor(step.id)
        val decision = AgentPlanExecutionPolicy.evaluate(
            step,
            PlanPolicyContext(
                actionId = actionId,
                appInForeground = activityInForeground,
                ownerConfirmed = true
            )
        )
        if (!decision.allowed) {
            setStatus("سیاست مجوز اجرای این مرحله را نپذیرفت: ${decision.reason}")
            updateExecutionUi()
            return
        }

        runCatching {
            when (step.operation) {
                AgentOperation.OPEN_APP -> {
                    session.markDispatched(step.id)
                    check(persistExecutionSession()) { "Secure execution state could not be saved; action was not launched." }
                    launchAllowlisted(step.target ?: throw IllegalArgumentException("App alias is missing."))
                    setStatus("درخواست بازکردن برنامه به Android سپرده شد؛ پس از بازگشت، نتیجه را بررسی کنید.")
                }
                AgentOperation.OPEN_URL -> {
                    val target = step.target ?: throw IllegalArgumentException("HTTPS destination is missing.")
                    session.markDispatched(step.id)
                    check(persistExecutionSession()) { "Secure execution state could not be saved; action was not launched." }
                    startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(target)))
                    setStatus("نشانی به مرورگر Android سپرده شد؛ پس از بازگشت، نتیجه را بررسی کنید.")
                }
                AgentOperation.READ_SELECTED_DOCUMENT -> {
                    session.markWaitingForResource(step.id)
                    check(persistExecutionSession()) { "Secure execution state could not be saved; document picker was not opened." }
                    pendingDocumentStepId = step.id
                    setStatus("پس از انتخاب فایل، مجوز منبع بررسی و پیش‌نمایش محلی انجام می‌شود.")
                    startActivityForResult(
                        AndroidDocumentAccess.createOpenDocumentIntent(),
                        executionDocumentRequest
                    )
                }
                AgentOperation.SHOW_TEXT -> {
                    plannerOutput.text = "متن تأییدشده برای نمایش:\n\n" + (step.text ?: "")
                    session.markCompleted(step.id, detail = "متن در برنامه نمایش داده شد.")
                    persistExecutionSession()
                    setStatus("مرحلهٔ نمایش متن تکمیل شد.")
                }
            }
        }.onFailure { error ->
            if (pendingDocumentStepId == step.id) pendingDocumentStepId = null
            runCatching { session.markFailed(step.id, error.message ?: "Action failed.") }
            persistExecutionSession()
            setStatus("اجرای مرحله ناموفق بود؛ برای جلوگیری از اجرای تکراری، ادامهٔ طرح متوقف شد.")
        }
        updateExecutionUi()
    }

    private fun handlePlanDocumentResult(resultCode: Int, data: Intent?) {
        val session = executionSession
        val stepId = pendingDocumentStepId
        pendingDocumentStepId = null
        if (session == null || stepId == null) {
            setStatus("جلسهٔ اجرای فایل دیگر فعال نیست؛ هیچ فایلی خوانده نشد.")
            updateExecutionUi()
            return
        }
        if (resultCode != RESULT_OK) {
            session.markFailed(stepId, "Document selection was cancelled.")
            persistExecutionSession()
            setStatus("انتخاب فایل لغو شد؛ ادامهٔ طرح متوقف شد.")
            updateExecutionUi()
            return
        }
        val uri = data?.data
        if (uri == null) {
            session.markFailed(stepId, "The document picker returned no resource.")
            persistExecutionSession()
            setStatus("انتخاب‌گر فایلی برنگرداند؛ ادامهٔ طرح متوقف شد.")
            updateExecutionUi()
            return
        }

        val actionId = session.actionIdFor(stepId)
        val decision = AgentPlanExecutionPolicy.evaluate(
            session.plan.steps.first { it.id == stepId },
            PlanPolicyContext(
                actionId = actionId,
                appInForeground = activityInForeground,
                ownerConfirmed = true,
                resourceSelected = true
            )
        )
        if (!decision.allowed) {
            session.markFailed(stepId, decision.reason)
            persistExecutionSession()
            setStatus("سیاست مجوز خواندن فایل انتخاب‌شده را نپذیرفت.")
            updateExecutionUi()
            return
        }

        val resultFlags = data?.flags ?: 0
        if (!DocumentAccessPolicy.hasReadPermission(resultFlags)) {
            session.markFailed(stepId, "Android did not grant read access to the selected document.")
            persistExecutionSession()
            setStatus("Android مجوز خواندن فایل را صادر نکرد؛ هیچ محتوایی خوانده نشد.")
            updateExecutionUi()
            return
        }
        setBusy("در حال بررسی مجوز و خواندن فایل انتخاب‌شده به‌صورت محلی…")
        executor.execute {
            val readResult = runCatching {
                val preview = AndroidDocumentAccess.readTextPreview(contentResolver, uri)
                val persisted = runCatching {
                    AndroidDocumentAccess.persistReadPermission(contentResolver, uri, resultFlags)
                }.getOrDefault(false)
                preview to persisted
            }
            runOnUiThread {
                readResult.onSuccess { (preview, persisted) ->
                    documentPreview.text =
                        "نوع فایل: ${preview.mimeType}\nحجم خوانده‌شده: ${preview.bytesRead} بایت\n" +
                            "دسترسی پایدار: ${if (persisted) "بله" else "خیر؛ فقط دسترسی موقت انتخاب‌گر"}\n\n" +
                            preview.text
                    session.markCompleted(
                        stepId,
                        resourceVerified = true,
                        detail = "فایل انتخاب‌شده فقط روی دستگاه پیش‌نمایش شد."
                    )
                    persistExecutionSession()
                    setStatus("فایل فقط روی گوشی پیش‌نمایش شد و به فضای ابری ارسال نشد.")
                }.onFailure { error ->
                    session.markFailed(stepId, error.message ?: "Local document preview failed.")
                    persistExecutionSession()
                    documentPreview.text = "پیش‌نمایش در دسترس نیست: ${error.message ?: "خطای نامشخص"}"
                    setStatus("خواندن فایل ناموفق بود؛ ادامهٔ طرح متوقف شد.")
                }
                updateExecutionUi()
            }
        }
    }

    private fun confirmDispatchedStepCompletion() {
        val session = executionSession ?: return
        val record = session.records().firstOrNull { it.state == PlanStepState.DISPATCHED } ?: return
        val step = session.plan.steps.first { it.id == record.stepId }
        AlertDialog.Builder(this)
            .setTitle("تأیید نتیجهٔ اقدام")
            .setMessage(
                "${describePlanStep(step)}\n\nآیا خودتان بررسی کرده‌اید که این مرحله با موفقیت انجام شده است؟ " +
                    "تأیید شما فقط مرحلهٔ فعلی را تکمیل می‌کند."
            )
            .setNegativeButton("هنوز نه", null)
            .setPositiveButton("بله، بررسی کردم") { _, _ ->
                runCatching {
                    session.markCompleted(step.id, ownerVerified = true, detail = "Owner verified after returning to the app.")
                    persistExecutionSession()
                }.onSuccess {
                    setStatus("تکمیل مرحله توسط شما تأیید شد.")
                }.onFailure {
                    setStatus("تأیید مرحله انجام نشد: ${it.message ?: "خطای نامشخص"}")
                }
                updateExecutionUi()
            }
            .show()
    }

    private fun describePlanStep(step: AgentPlanStep): String = when (step.operation) {
        AgentOperation.OPEN_APP -> "بازکردن برنامهٔ مجاز: ${step.target}"
        AgentOperation.OPEN_URL -> "بازکردن نشانی HTTPS:\n${step.target}"
        AgentOperation.READ_SELECTED_DOCUMENT -> "بازکردن انتخاب‌گر رسمی Android برای انتخاب یک فایل متنی"
        AgentOperation.SHOW_TEXT -> "نمایش متن:\n${step.text}"
    }

    private fun updateExecutionUi() {
        if (!::executionStatus.isInitialized) return
        val session = executionSession
        if (session == null) {
            executionStatus.text = plannerFailureMessage ?: "طرحی برای اجرا وجود ندارد."
            executionNextButton.visibility = ViewGroup.GONE
            executionVerifyButton.visibility = ViewGroup.GONE
            return
        }

        val lines = session.records().mapIndexed { index, record ->
            val stateText = when (record.state) {
                PlanStepState.PENDING -> "در انتظار"
                PlanStepState.WAITING_FOR_RESOURCE -> "در انتظار انتخاب منبع"
                PlanStepState.DISPATCHED -> "منتظر تأیید نتیجه توسط شما"
                PlanStepState.COMPLETED -> "تکمیل‌شده"
                PlanStepState.FAILED -> "ناموفق؛ ادامه متوقف است"
                PlanStepState.UNKNOWN_OUTCOME -> "نتیجه نامشخص پس از توقف برنامه؛ اجرای مجدد ممنوع"
            }
            "${index + 1}. ${record.stepId}: $stateText"
        }
        executionStatus.text = lines.joinToString("\n")
        if (session.isComplete()) {
            executionStatus.append("\n\nتمام مراحل با تأیید لازم تکمیل شدند.")
            executionNextButton.visibility = ViewGroup.GONE
            executionVerifyButton.visibility = ViewGroup.GONE
            return
        }

        val dispatched = session.records().any { it.state == PlanStepState.DISPATCHED }
        if (dispatched) {
            executionNextButton.visibility = ViewGroup.GONE
            executionVerifyButton.visibility = ViewGroup.VISIBLE
            executionVerifyButton.isEnabled = activityInForeground
            return
        }
        executionVerifyButton.visibility = ViewGroup.GONE
        val next = session.nextRunnableStep()
        if (next != null && pendingDocumentStepId == null) {
            executionNextButton.text = "تأیید و اجرای مرحلهٔ ${session.plan.steps.indexOfFirst { it.id == next.id } + 1}"
            executionNextButton.visibility = ViewGroup.VISIBLE
            executionNextButton.isEnabled = activityInForeground
        } else {
            executionNextButton.visibility = ViewGroup.GONE
            if (session.records().any { it.state == PlanStepState.FAILED || it.state == PlanStepState.UNKNOWN_OUTCOME }) {
                executionStatus.append("\n\nبرای جلوگیری از اجرای تکراری، این طرح متوقف شده است. طرح جدید فقط پس از کنارگذاشتن صریح این طرح قابل ساخت است.")
            }
        }
    }

    @Suppress("DEPRECATION")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == cameraCaptureRequest) {
            val photoUri = pendingPhotoUri
            pendingPhotoUri = null
            if (photoUri == null) {
                setStatus("شناسهٔ فایل عکس بازیابی نشد؛ نتیجهٔ دوربین نادیده گرفته شد.")
                return
            }
            if (resultCode != RESULT_OK) {
                contentResolver.delete(photoUri, null, null)
                setStatus("گرفتن عکس لغو شد؛ فایل موقت پاک شد.")
                voiceController.speak("گرفتن عکس لغو شد.")
                return
            }
            val hasValidImage = runCatching {
                contentResolver.openInputStream(photoUri)?.use { stream ->
                    val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    BitmapFactory.decodeStream(stream, null, options)
                    options.outWidth > 0 && options.outHeight > 0
                } ?: false
            }.getOrDefault(false)
            if (!hasValidImage) {
                contentResolver.delete(photoUri, null, null)
                setStatus("برنامهٔ دوربین تصویر قابل‌خواندنی تحویل نداد؛ فایل ناقص پاک شد.")
                voiceController.speak("ذخیرهٔ عکس ناموفق بود.")
                return
            }
            setStatus("عکس در پوشهٔ Pictures/EL_AGENT ذخیره شد.")
            voiceController.speak("عکس با موفقیت ذخیره شد.")
            return
        }
        if (requestCode == executionDocumentRequest) {
            handlePlanDocumentResult(resultCode, data)
            return
        }
        if (requestCode != openDocumentRequest || resultCode != RESULT_OK) return
        val uri = data?.data ?: run {
            setStatus("فایلی انتخاب نشد.")
            return
        }
        val resultFlags = data?.flags ?: 0
        setBusy("در حال خواندن فایل انتخاب‌شده به‌صورت محلی…")
        executor.execute {
            val result = runCatching {
                val preview = AndroidDocumentAccess.readTextPreview(contentResolver, uri)
                val persisted = runCatching {
                    AndroidDocumentAccess.persistReadPermission(contentResolver, uri, resultFlags)
                }.getOrDefault(false)
                preview to persisted
            }
            runOnUiThread {
                result.onSuccess { (preview, persisted) ->
                    documentPreview.text = "نوع فایل: ${preview.mimeType}\nحجم خوانده‌شده: ${preview.bytesRead} بایت\nدسترسی پایدار: ${if (persisted) "بله" else "خیر؛ فقط دسترسی موقت انتخاب‌گر"}\n\n${preview.text}"
                    setStatus("پیش‌نمایش فایل فقط روی همین دستگاه آماده شد؛ هیچ محتوایی ارسال نشد.")
                }.onFailure { error ->
                    documentPreview.text = "پیش‌نمایش در دسترس نیست: ${error.message ?: "خطای نامشخص"}"
                    setStatus("خواندن فایل ناموفق بود.")
                }
            }
        }
    }

    private fun showTaskApproval(claim: AndroidDeviceTaskClaim) {
        val appName = claim.app ?: "unknown"
        val dialog = AlertDialog.Builder(this)
            .setTitle("Hub task requires your approval")
            .setMessage(
                "The Hub has requested to open '$appName' on this device. " +
                    "Nothing will happen unless you approve this request. " +
                    "Execution must finish within ${claim.timeoutSeconds} seconds after approval."
            )
            .setPositiveButton("Approve and continue") { _, _ ->
                if (!HubClient(store).isPaired()) {
                    setStatus("Device was unpaired before approval. No app was opened; Hub will expire the task lease.")
                    return@setPositiveButton
                }
                if (!Instant.now().isBefore(claim.leaseExpiresAt)) {
                    setStatus("The Hub task lease expired before approval. No app was opened; Hub will reconcile the outcome as unknown.")
                    return@setPositiveButton
                }
                val started = SystemClock.elapsedRealtime()
                val launchResult = runCatching {
                    HubCredentialLock.withDeviceAction {
                        check(HubClient(store).isPaired()) {
                            "Device was unpaired before task execution; no app was opened."
                        }
                        launchAllowlisted(appName)
                    }
                }
                val elapsed = SystemClock.elapsedRealtime() - started
                if (launchResult.isSuccess) {
                    setStatus("App launch requested. Reporting the outcome to Hub…")
                    reportTaskOutcome(claim, true, null, elapsed)
                } else {
                    setStatus("This app is unavailable on Android. Reporting failure…")
                    reportTaskOutcome(claim, false, "app_not_available", elapsed)
                }
            }
            .setNegativeButton("Reject") { _, _ ->
                setStatus("Task rejected. Reporting the decision to Hub…")
                reportTaskOutcome(claim, false, "permission_denied", 0L)
            }
            .setOnCancelListener {
                reportTaskOutcome(claim, false, "permission_denied", 0L)
            }
            .create()
        dialog.show()
    }

    private fun reportTaskOutcome(
        claim: AndroidDeviceTaskClaim,
        succeeded: Boolean,
        errorCode: String?,
        durationMs: Long
    ) {
        if (!HubClient(store).isPaired()) {
            setStatus("Device was unpaired before the outcome report. Hub will reconcile the lease as unknown.")
            return
        }
        if (!AndroidTaskPolicy.isWithinExecutionDeadline(durationMs, claim.timeoutSeconds)) {
            setStatus("مهلت اجرای وظیفه تمام شد؛ نتیجه نامشخص است و به Hub گزارش نمی‌شود. وظیفه دوباره اجرا نخواهد شد.")
            return
        }
        if (!Instant.now().isBefore(claim.leaseExpiresAt)) {
            setStatus("The Hub task lease expired. No outcome was replayed; Hub will reconcile it as unknown.")
            return
        }
        executor.execute {
            runCatching { HubClient(store).completeTask(claim, succeeded, errorCode, durationMs) }
                .onSuccess {
                    runOnUiThread {
                        setStatus(
                            if (succeeded) {
                                "Hub recorded the app-launch result (device-reported, not independently verified)."
                            } else {
                                "Hub recorded the rejected or failed task."
                            }
                        )
                    }
                }
                .onFailure { error ->
                    runOnUiThread {
                        setStatus("Could not report task outcome; Hub will expire the lease without replay: ${error.message}")
                    }
                }
        }
    }

    private fun toggleVoice() {
        if (voiceActive) {
            voiceController.stop()
            voiceButton.isEnabled = false
            voiceButton.text = "در حال پردازش…"
            setStatus("ضبط متوقف شد؛ نتیجه در حال پردازش محلی است.")
            return
        }
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), recordAudioRequest)
            return
        }
        beginVoice()
    }

    private fun beginVoice() {
        voiceActive = voiceController.start()
        voiceButton.text = if (voiceActive) "توقف فرمان صوتی" else "🎙  صحبت با سیا"
        if (!voiceActive) setStatus("تشخیص گفتار محلی در دسترس نیست؛ صدای خامی به سرویس آنلاین فرستاده نشد.")
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == callPhoneRequest) {
            val granted = grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED
            val shouldCall = pendingCallAfterPermission
            val number = pendingCallNumber
            val name = pendingCallName ?: "مخاطب"
            pendingCallAfterPermission = false
            pendingCallNumber = null
            pendingCallName = null
            if (granted && shouldCall && !number.isNullOrBlank()) executePhoneCall(number, name)
            else if (granted && shouldCall) {
                setStatus("شمارهٔ مخاطب پیدا نشد؛ تماسی برقرار نشد.")
                voiceController.speak("شمارهٔ مخاطب پیدا نشد.")
            } else if (!granted) {
                setStatus("مجوز تماس تلفنی صادر نشد؛ هیچ تماسی برقرار نشد.")
                voiceController.speak("مجوز تماس تلفنی صادر نشد.")
            }
            return
        }
        if (requestCode == readContactsRequest) {
            val target = pendingContactLookupName
            pendingContactLookupName = null
            if (grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED && !target.isNullOrBlank()) {
                findAndCallContact(target)
            } else {
                setStatus("برای جست‌وجوی نام مخاطب، مجوز خواندن مخاطبین لازم است؛ هیچ شماره‌ای خوانده یا تماسی برقرار نشد.")
                voiceController.speak("مجوز دسترسی به مخاطبین داده نشد.")
            }
            return
        }
        if (requestCode == recordAudioRequest) {
            if (grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED) beginVoice()
            else setStatus("مجوز میکروفون داده نشد؛ قابلیت صوتی غیرفعال ماند.")
            return
        }
        if (requestCode == cameraStoragePermissionRequest) {
            if (grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED) {
                launchPhotoCapture()
            } else {
                setStatus("مجوز ذخیره‌سازی داده نشد؛ دوربین اجرا نشد و هیچ عکسی ساخته نشد.")
                voiceController.speak("مجوز ذخیره‌سازی داده نشد.")
            }
            return
        }
        if (requestCode == reminderPermissionRequest) {
            val draft = pendingReminderDraft
            pendingReminderDraft = null
            val granted = grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED
            if (granted && draft != null) scheduleReminder(draft)
            else {
                setStatus("مجوز اعلان‌ها داده نشد؛ یادآوری ساخته نشد تا بی‌صدا از دست نرود.")
                voiceController.speak("مجوز اعلان‌ها داده نشد. یادآوری ساخته نشد.")
            }
            refreshAccessStatus()
            return
        }
        if (requestCode == genericPermissionRequest) {
            val label = pendingGenericPermissionLabel ?: "درخواست‌شده"
            pendingGenericPermissionLabel = null
            val granted = grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED
            setStatus(if (granted) "مجوز $label فعال شد." else "مجوز $label داده نشد؛ این قابلیت فعال نمی‌شود.")
            refreshAccessStatus()
            return
        }
        if (requestCode == postNotificationsRequest) {
            if (grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED) {
                setStatus("مجوز اعلان‌ها فعال شد.")
            } else setStatus("مجوز اعلان‌ها داده نشد؛ قابلیت‌های وابسته به اعلان غیرفعال می‌مانند.")
            refreshAccessStatus()
            return
        }
    }

    private fun finishVoiceUi() {
        voiceActive = false
        if (::voiceButton.isInitialized) {
            voiceButton.isEnabled = true
            voiceButton.text = "🎙  صحبت با سیا"
        }
    }

    private fun handleVoicePartialTranscript(transcript: String) {
        if (::transcriptView.isInitialized && transcript.isNotBlank()) {
            transcriptView.text = "در حال تشخیص: " + transcript
        }
    }

    private fun submitTextCommand() {
        val command = commandInput.text.toString().trim()
        if (command.isBlank()) {
            setStatus("ابتدا دستور یا پرسش خودت را بنویس.")
            return
        }
        if (command.length > FreeAssistantAnswerRouter.MAX_QUESTION_CHARS) {
            setStatus("متن دستور یا پرسش بیش از حد طولانی است.")
            return
        }
        transcriptView.text = command
        commandButton.isEnabled = false
        commandButton.text = "در حال بررسی دستور…"
        processUserCommand(command)
    }

    private fun handleVoiceTranscript(transcript: String) {
        voiceActive = false
        finishVoiceUi()
        if (::transcriptView.isInitialized) transcriptView.text = transcript
        processUserCommand(transcript)
    }

    /**
     * Exact local intents can control only the app's implemented capabilities.
     * Unknown natural language is treated as an AI question, never as executable code.
     */
    private fun processUserCommand(transcript: String) {
        val reminder = ReminderCommandParser.parse(transcript)
        if (reminder != null) {
            requestReminderNotificationPermission(reminder)
            resetCommandButton()
            return
        }

        val question = VoiceIntentResolver.extractAssistantQuestion(transcript)
        if (question != null) {
            askAssistant(question)
            return
        }

        val contactTarget = VoiceIntentResolver.extractContactCallTarget(transcript)
        if (contactTarget != null) {
            requestContactCall(contactTarget)
            resetCommandButton()
            return
        }

        val alias = VoiceIntentResolver.resolve(transcript)
        if (alias == null) {
            val appTarget = VoiceIntentResolver.extractAppLaunchTarget(transcript)
            if (appTarget != null) {
                launchInstalledAppByName(appTarget)
                resetCommandButton()
                return
            }
            if (hasConfiguredAssistantProvider()) {
                askAssistant(transcript)
            } else {
                if (::plannerRequest.isInitialized) plannerRequest.setText(transcript)
                val message = "برای پاسخ به این پرسش، دستیار آنلاین را در بخش هوش مصنوعی وصل کن. هیچ فرمانی اجرا نشد."
                setStatus(message)
                voiceController.speak(message)
                resetCommandButton()
            }
            return
        }

        if (alias == "read_page") {
            readCurrentPage()
            resetCommandButton()
            return
        }

        if (alias == "capture_photo") {
            requestPhotoCapture()
            resetCommandButton()
            return
        }
        if (alias == "show_reminders") {
            showReminders()
            resetCommandButton()
            return
        }
        if (alias == "cancel_all_reminders") {
            confirmCancelAllReminders()
            resetCommandButton()
            return
        }

        if (alias == "call_father") {
            requestContactCall("پدر")
            resetCommandButton()
            return
        }

        runCatching {
            when (alias) {
                "google_search" -> {
                    startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com")))
                    "صفحهٔ جست‌وجوی گوگل باز شد."
                }
                "time" -> "ساعت فعلی: " + java.text.SimpleDateFormat("HH:mm", java.util.Locale("fa", "IR")).format(java.util.Date())
                "date" -> "تاریخ امروز: " + java.text.SimpleDateFormat("yyyy/MM/dd", java.util.Locale("fa", "IR")).format(java.util.Date())
                "weekday" -> "امروز: " + java.text.SimpleDateFormat("EEEE", java.util.Locale("fa", "IR")).format(java.util.Date())
                "battery" -> {
                    val level = (getSystemService(BATTERY_SERVICE) as android.os.BatteryManager)
                        .getIntProperty(android.os.BatteryManager.BATTERY_PROPERTY_CAPACITY)
                    if (level in 0..100) "شارژ باتری: " + level + " درصد" else "وضعیت شارژ باتری در دسترس نیست."
                }
                "flashlight_on" -> setFlashlight(true)
                "flashlight_off" -> setFlashlight(false)
                "volume_up" -> adjustMediaVolume(android.media.AudioManager.ADJUST_RAISE)
                "volume_down" -> adjustMediaVolume(android.media.AudioManager.ADJUST_LOWER)
                "volume_mute" -> adjustMediaVolume(android.media.AudioManager.ADJUST_MUTE)
                "brightness_up" -> adjustScreenBrightness(+25)
                "brightness_down" -> adjustScreenBrightness(-25)
                "wifi_panel" -> openSettingsPanel("wifi")
                "internet_panel" -> openSettingsPanel("internet")
                "bluetooth_panel" -> openSettingsPanel("bluetooth")
                "volume_panel" -> openSettingsPanel("volume")
                "notification_digest" -> showRecentNotifications()
                "media_play" -> controlMediaPlayback("play")
                "media_pause" -> controlMediaPlayback("pause")
                "media_next" -> controlMediaPlayback("next")
                "media_previous" -> controlMediaPlayback("previous")
                "usage_insights" -> showUsageInsights()
                "dnd_on" -> setDoNotDisturb(true)
                "dnd_off" -> setDoNotDisturb(false)
                "access_back" -> performAccessibilityAction("back")
                "access_home" -> performAccessibilityAction("home")
                "access_recents" -> performAccessibilityAction("recents")
                "access_notifications" -> performAccessibilityAction("notifications")
                "access_quick_settings" -> performAccessibilityAction("quick_settings")
                "access_scroll_down" -> performAccessibilityAction("scroll_down")
                "access_scroll_up" -> performAccessibilityAction("scroll_up")
                else -> {
                    launchAllowlisted(alias)
                    if (alias == "chatgpt") "انجام شد؛ ChatGPT باز شد."
                    else "انجام شد؛ مرورگر باز شد."
                }
            }
        }.onSuccess { message ->
            setStatus(message)
            voiceController.speak(message)
        }.onFailure {
            val message = "اجرای فرمان ناموفق بود: " + (it.message ?: "خطای نامشخص")
            setStatus(message)
            voiceController.speak(message)
        }
        resetCommandButton()
    }

    private fun hasConfiguredAssistantProvider(): Boolean =
        runCatching {
            store.providerApiKey("gemini").isNotBlank() ||
                store.providerApiKey("openrouter").isNotBlank()
        }.getOrDefault(false)

    private fun resetCommandButton() {
        if (::commandButton.isInitialized) {
            commandButton.isEnabled = true
            commandButton.text = "اجرای دستور متنی"
        }
    }


    private fun renderAssistantConversation() {
        val content = visibleAssistantTurns.joinToString("\n\n──────────\n\n")
        val styled = SpannableStringBuilder(content)
        Regex("(?m)^شما$").findAll(content).forEach { match ->
            styled.setSpan(
                ForegroundColorSpan(Color.rgb(67, 174, 193)),
                match.range.first,
                match.range.last + 1,
                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
            )
            styled.setSpan(StyleSpan(Typeface.BOLD), match.range.first, match.range.last + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        Regex("(?m)^سیا$").findAll(content).forEach { match ->
            styled.setSpan(
                ForegroundColorSpan(Color.rgb(190, 160, 255)),
                match.range.first,
                match.range.last + 1,
                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
            )
            styled.setSpan(StyleSpan(Typeface.BOLD), match.range.first, match.range.last + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        assistantAnswerView.text = styled
        if (::aiConversationView.isInitialized) aiConversationView.text = SpannableStringBuilder(styled)
    }

    private fun askAssistant(question: String) {
        if (question.isBlank() || question.length > FreeAssistantAnswerRouter.MAX_QUESTION_CHARS) {
            val message = "پرسش خالی است یا بیش از حد طولانی است."
            setStatus(message)
            if (::aiConversationView.isInitialized) aiConversationView.text = message
            voiceController.speak(message)
            resetCommandButton()
            if (::aiQuestionButton.isInitialized) aiQuestionButton.isEnabled = true
            return
        }
        assistantAnswerView.text = "دارم بررسی می‌کنم…"
        if (::aiConversationView.isInitialized) aiConversationView.text = "دارم بررسی می‌کنم…"
        commandButton.isEnabled = false
        commandButton.text = "در حال پاسخ‌گویی…"
        if (::aiQuestionButton.isInitialized) aiQuestionButton.isEnabled = false
        setStatus("در حال پاسخ‌گویی…")
        plannerExecutor.execute {
            val result = runCatching { assistantAnswerRouter.answer(question) }
            runOnUiThread {
                resetCommandButton()
                if (::aiQuestionButton.isInitialized) aiQuestionButton.isEnabled = true
                if (::aiQuestionInput.isInitialized) aiQuestionInput.setText("")
                result.onSuccess { routed ->
                    visibleAssistantTurns += "شما\n$question\n\nسیا\n${routed.text}"
                    while (visibleAssistantTurns.size > 6) visibleAssistantTurns.removeAt(0)
                    renderAssistantConversation()
                    val message = "پاسخ آماده است."
                    setStatus(message)
                    voiceController.speak(routed.text)
                }.onFailure { error ->
                    val message = error.message ?: "دریافت پاسخ از دستیار ناموفق بود."
                    assistantAnswerView.text = message
                    if (::aiConversationView.isInitialized) aiConversationView.text = message
                    setStatus(message)
                    voiceController.speak(message)
                }
            }
        }
    }

    private fun requestCallPermissionAndPlace(
        number: String,
        contactName: String = "مخاطب"
    ) {
        if (number.isBlank()) {
            setStatus("شمارهٔ مخاطب در دسترس نیست؛ تماسی برقرار نشد.")
            return
        }
        val actionId = java.util.UUID.randomUUID().toString()
        val decision = CapabilityCatalog.evaluate(
            CapabilityId.CALL_INITIATE,
            ActionEffect.EXTERNAL_COMMUNICATION,
            ActionContext(
                actionId = actionId,
                appInForeground = activityInForeground,
                confirmedActionIds = setOf(actionId)
            )
        )
        if (!decision.allowed) {
            setStatus("سیاست امنیتی تماس را نپذیرفت: " + decision.reason)
            return
        }
        pendingCallNumber = number
        pendingCallName = contactName
        if (checkSelfPermission(Manifest.permission.CALL_PHONE) != PackageManager.PERMISSION_GRANTED) {
            pendingCallAfterPermission = true
            requestPermissions(arrayOf(Manifest.permission.CALL_PHONE), callPhoneRequest)
            setStatus("Android برای تماس مستقیم به مجوز تماس نیاز دارد؛ پس از تأیید، تماس با $contactName آغاز می‌شود.")
            return
        }
        executePhoneCall(number, contactName)
    }

    private fun executePhoneCall(number: String, contactName: String) {
        if (number.isBlank()) {
            setStatus("شمارهٔ مخاطب در دسترس نیست؛ تماسی برقرار نشد.")
            return
        }
        runCatching {
            startActivity(Intent(Intent.ACTION_CALL, Uri.fromParts("tel", number, null)))
        }.onSuccess {
            setStatus("در حال تماس با $contactName…")
            voiceController.speak("در حال تماس با $contactName.")
        }.onFailure {
            setStatus("برنامهٔ تماس تلفنی در دسترس نیست: ${it.message ?: "خطای نامشخص"}")
            voiceController.speak("برقراری تماس ممکن نشد.")
        }
    }

    private data class ContactCandidate(val name: String, val number: String)
    private data class LaunchableApp(val label: String, val packageName: String, val activityName: String)

    private fun requestContactCall(target: String) {
        if (target.isBlank()) return
        if (checkSelfPermission(Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) {
            pendingContactLookupName = target
            requestPermissions(arrayOf(Manifest.permission.READ_CONTACTS), readContactsRequest)
            setStatus("برای پیدا کردن «$target» در دفترچه تلفن، مجوز مخاطبین Android را تأیید کن. جست‌وجو فقط روی همین گوشی انجام می‌شود.")
            return
        }
        findAndCallContact(target)
    }

    private fun findAndCallContact(target: String) {
        val query = normalizeDeviceText(target)
        if (query.isBlank()) {
            setStatus("نام مخاطب قابل تشخیص نیست؛ تماسی برقرار نشد.")
            return
        }
        val candidates = mutableListOf<ContactCandidate>()
        runCatching {
            contentResolver.query(
                ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                arrayOf(
                    ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                    ContactsContract.CommonDataKinds.Phone.NUMBER
                ),
                null,
                null,
                ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME + " ASC"
            )?.use { cursor ->
                val nameIndex = cursor.getColumnIndexOrThrow(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME)
                val numberIndex = cursor.getColumnIndexOrThrow(ContactsContract.CommonDataKinds.Phone.NUMBER)
                while (cursor.moveToNext()) {
                    val name = cursor.getString(nameIndex).orEmpty().trim()
                    val number = cursor.getString(numberIndex).orEmpty().filter { it.isDigit() || it == '+' }
                    if (name.isNotBlank() && number.length in 3..20) {
                        candidates += ContactCandidate(name, number)
                    }
                }
            }
        }.onFailure {
            setStatus("خواندن مخاطبین ناموفق بود: ${it.message ?: "خطای دسترسی"}")
            return
        }
        val terms = when (query) {
            "پدر", "پدرم", "بابا", "بابام" -> listOf("پدر", "پدرم", "بابا", "بابام")
            "مادر", "مادرم", "مامان", "مامانم" -> listOf("مادر", "مادرم", "مامان", "مامانم")
            else -> listOf(query)
        }
        val ranked = candidates.distinctBy { normalizeDeviceText(it.name) + "|" + it.number }
            .mapNotNull { candidate ->
                val name = normalizeDeviceText(candidate.name)
                val score = terms.maxOfOrNull { term ->
                    when {
                        name == term -> 100
                        name.startsWith("$term ") -> 80
                        name.contains(term) -> 60
                        term.contains(name) && name.length >= 3 -> 40
                        else -> 0
                    }
                } ?: 0
                if (score > 0) score to candidate else null
            }.sortedByDescending { it.first }

        if (ranked.isEmpty()) {
            val message = "مخاطبی با نام «$target» و شمارهٔ تلفن پیدا نشد؛ هیچ تماسی برقرار نشد."
            setStatus(message)
            voiceController.speak(message)
            return
        }
        val bestScore = ranked.first().first
        val matches = ranked.filter { it.first == bestScore }.map { it.second }
            .distinctBy { it.name + "|" + it.number }
        if (matches.size == 1) {
            requestCallPermissionAndPlace(matches.first().number, matches.first().name)
            return
        }
        val labels = matches.map { "${it.name}  ·  ${it.number}" }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle("چند نتیجه برای «$target» پیدا شد")
            .setItems(labels) { _, which ->
                if (which in matches.indices) {
                    val chosen = matches[which]
                    requestCallPermissionAndPlace(chosen.number, chosen.name)
                }
            }
            .setNegativeButton("انصراف", null)
            .show()
        setStatus("چند مخاطب یا شمارهٔ مشابه پیدا شد؛ پیش از تماس، خودت یکی را انتخاب کن.")
    }

    private fun normalizeDeviceText(value: String): String =
        value.lowercase(java.util.Locale.ROOT)
            .replace("ي", "ی")
            .replace("ى", "ی")
            .replace("ك", "ک")
            .replace("‌", " ")
            .replace(Regex("[^\\p{L}\\p{N}]+"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()

    private fun setFlashlight(enabled: Boolean): String {
        val manager = getSystemService(CAMERA_SERVICE) as CameraManager
        val cameraId = manager.cameraIdList.firstOrNull { id ->
            manager.getCameraCharacteristics(id)
                .get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
        } ?: throw IllegalStateException("چراغ‌قوهٔ قابل‌کنترل روی این دستگاه پیدا نشد.")
        manager.setTorchMode(cameraId, enabled)
        return if (enabled) "چراغ‌قوه روشن شد." else "چراغ‌قوه خاموش شد."
    }

    private fun adjustMediaVolume(direction: Int): String {
        val audio = getSystemService(AUDIO_SERVICE) as android.media.AudioManager
        audio.adjustStreamVolume(android.media.AudioManager.STREAM_MUSIC, direction, android.media.AudioManager.FLAG_SHOW_UI)
        return when (direction) {
            android.media.AudioManager.ADJUST_RAISE -> "صدای رسانه بیشتر شد."
            android.media.AudioManager.ADJUST_LOWER -> "صدای رسانه کمتر شد."
            else -> "صدای رسانه قطع شد."
        }
    }

    private fun adjustScreenBrightness(delta: Int): String {
        if (!Settings.System.canWrite(this)) {
            val intent = Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:$packageName"))
            showOwnerDisclosure(
                "اجازهٔ تغییر روشنایی",
                "این دسترسی به EL_AGENT اجازه می‌دهد فقط تنظیماتی را که Android از طریق WRITE_SETTINGS قابل‌نوشتن می‌داند، مانند روشنایی صفحه، تغییر دهد. برای ادامه، خودت در صفحهٔ رسمی Android اجازه بده.",
                intent
            )
            return "برای تغییر روشنایی، تأیید مالک در تنظیمات Android لازم است."
        }
        val current = Settings.System.getInt(contentResolver, Settings.System.SCREEN_BRIGHTNESS, 128)
        val next = (current + delta).coerceIn(10, 255)
        Settings.System.putInt(contentResolver, Settings.System.SCREEN_BRIGHTNESS, next)
        Settings.System.putInt(contentResolver, Settings.System.SCREEN_BRIGHTNESS_MODE, Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL)
        return "روشنایی صفحه تغییر کرد."
    }

    private fun openSettingsPanel(panel: String): String {
        val intent = when (panel) {
            "wifi" -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) Intent(Settings.Panel.ACTION_WIFI)
                else Intent(Settings.ACTION_WIFI_SETTINGS)
            "internet" -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) Intent(Settings.Panel.ACTION_INTERNET_CONNECTIVITY)
                else Intent(Settings.ACTION_WIRELESS_SETTINGS)
            "bluetooth" -> Intent(Settings.ACTION_BLUETOOTH_SETTINGS)
            "volume" -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) Intent(Settings.Panel.ACTION_VOLUME)
                else Intent(Settings.ACTION_SOUND_SETTINGS)
            else -> throw IllegalArgumentException("پنل تنظیمات ناشناخته است.")
        }
        startActivity(intent)
        return when (panel) {
            "wifi" -> "پنل Wi-Fi باز شد؛ تغییر اتصال را خودت در Android انتخاب کن."
            "internet" -> "پنل اتصال اینترنت باز شد."
            "bluetooth" -> "تنظیمات بلوتوث باز شد؛ انتخاب دستگاه با خودت است."
            else -> "پنل صدا باز شد."
        }
    }

    private fun readCurrentPage() {
        if (!isAccessibilityServiceEnabled()) {
            showOwnerDisclosure(
                "اجازهٔ خواندن صفحه برای SIA",
                "با فعال‌کردن این سرویس، SIA فقط وقتی فرمان «صفحه را بخوان» را می‌دهی، متن قابل‌دسترسی صفحهٔ جاری را می‌خواند. خواندن روی همین گوشی انجام می‌شود؛ متن رمزها و فیلدهای قابل‌ویرایش نادیده گرفته می‌شوند و محتوای صفحه به اینترنت یا هوش مصنوعی ارسال نمی‌شود.",
                Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
            )
            setStatus("برای خواندن صفحه، سرویس دسترس‌پذیری SIA را در تنظیمات Android فعال کن.")
            return
        }

        val pageText = AccessibilityRuntime.readActivePage().trim()
        if (pageText.isBlank()) {
            val message = "متن قابل‌خواندنی از این صفحه دریافت نشد؛ ممکن است برنامه یا وب‌سایت دسترسی متن را محدود کرده باشد."
            setStatus(message)
            voiceController.speak(message)
            return
        }

        if (::transcriptView.isInitialized) {
            transcriptView.text = pageText.take(4_000)
        }
        setStatus("متن صفحه روی گوشی خوانده شد؛ برای حفظ حریم خصوصی به سرویس آنلاین فرستاده نشد.")
        voiceController.speak(pageText.take(1_100))
    }

    private fun performAccessibilityAction(action: String): String {
        if (!isAccessibilityServiceEnabled()) {
            val intent = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
            showOwnerDisclosure(
                "فعال‌سازی کنترل محدود رابط گوشی",
                "این سرویس فقط با فرمان صریح تو عمل می‌کند: ناوبری محدود و خواندن متن قابل‌دسترسی صفحه. خواندن صفحه فقط در همان لحظه انجام می‌شود؛ فیلدهای رمز و ورودی قابل‌ویرایش نادیده گرفته می‌شوند و متن صفحه ذخیره یا به سرویس آنلاین ارسال نمی‌شود. فعال‌سازی کاملاً اختیاری است.",
                intent
            )
            return "برای کنترل محدود رابط گوشی، ابتدا سرویس Accessibility را در Android فعال کن."
        }
        val performed = AccessibilityRuntime.perform(action)
        if (!performed) throw IllegalStateException("سرویس Accessibility متصل نیست یا Android این عملیات را نپذیرفت.")
        return when (action) {
            "back" -> "بازگشت انجام شد."
            "home" -> "به صفحهٔ خانه رفتیم."
            "recents" -> "برنامه‌های اخیر باز شدند."
            "notifications" -> "پنل اعلان‌ها باز شد."
            "quick_settings" -> "تنظیمات سریع باز شد."
            "scroll_down" -> "صفحه به پایین پیمایش شد."
            else -> "صفحه به بالا پیمایش شد."
        }
    }

    private fun showOwnerDisclosure(title: String, message: String, intent: Intent) {
        AlertDialog.Builder(this)
            .setTitle(title)
            .setMessage(message)
            .setNegativeButton("فعلاً نه", null)
            .setPositiveButton("رفتن به تنظیمات Android") { _, _ ->
                runCatching { startActivity(intent) }
                    .onFailure { setStatus("صفحهٔ تنظیمات در این دستگاه در دسترس نیست: ${it.message ?: "خطای Android"}") }
            }
            .show()
    }

    private fun requestReminderNotificationPermission(draft: ReminderDraft) {
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            pendingReminderDraft = draft
            AlertDialog.Builder(this)
                .setTitle("مجوز اعلان برای یادآوری")
                .setMessage(
                    "برای اینکه یادآوری در زمان مقرر به تو نمایش داده شود، EL_AGENT به مجوز اعلان نیاز دارد. " +
                        "متن یادآوری فقط روی همین گوشی ذخیره می‌شود. بدون این مجوز، یادآوری ساخته نمی‌شود."
                )
                .setNegativeButton("انصراف") { _, _ ->
                    pendingReminderDraft = null
                    setStatus("ساخت یادآوری لغو شد.")
                }
                .setPositiveButton("درخواست مجوز از Android") { _, _ ->
                    requestPermissions(
                        arrayOf(Manifest.permission.POST_NOTIFICATIONS),
                        reminderPermissionRequest
                    )
                }
                .show()
            return
        }
        scheduleReminder(draft)
    }

    private fun scheduleReminder(draft: ReminderDraft) {
        runCatching { ReminderManager(this).schedule(draft) }
            .onSuccess { entry ->
                val whenText = SimpleDateFormat("yyyy/MM/dd HH:mm", Locale("fa", "IR"))
                    .format(Date(entry.triggerAtMillis))
                val message = "یادآوری ثبت شد: «${entry.message}»؛ حدوداً در $whenText به تو اعلان می‌دهم."
                setStatus(message)
                voiceController.speak("یادآوری ثبت شد.")
            }
            .onFailure { error ->
                val message = "ثبت یادآوری ناموفق بود: ${error.message ?: "خطای نامشخص"}"
                setStatus(message)
                voiceController.speak(message)
            }
    }

    private fun showReminders() {
        val entries = ReminderManager(this).listUpcoming()
        if (entries.isEmpty()) {
            val message = "یادآوری فعالی ثبت نشده است."
            setStatus(message)
            voiceController.speak(message)
            return
        }
        val formatter = SimpleDateFormat("yyyy/MM/dd HH:mm", Locale("fa", "IR"))
        val text = entries.joinToString("\\n\\n") { entry ->
            val time = formatter.format(Date(entry.triggerAtMillis))
            "• ${entry.message}\\n$time"
        }
        AlertDialog.Builder(this)
            .setTitle("یادآوری‌های فعال")
            .setMessage(text)
            .setPositiveButton("بستن", null)
            .setNeutralButton("لغو همه") { _, _ -> confirmCancelAllReminders() }
            .show()
        setStatus("${entries.size} یادآوری فعال ثبت شده است.")
    }

    private fun confirmCancelAllReminders() {
        val count = ReminderManager(this).listUpcoming().size
        if (count == 0) {
            setStatus("یادآوری فعالی برای لغو وجود ندارد.")
            voiceController.speak("یادآوری فعالی وجود ندارد.")
            return
        }
        AlertDialog.Builder(this)
            .setTitle("لغو همهٔ یادآوری‌ها؟")
            .setMessage("تعداد $count یادآوری فعال لغو می‌شود. این کار فقط پس از تأیید تو انجام می‌شود.")
            .setNegativeButton("بازگشت", null)
            .setPositiveButton("لغو یادآوری‌ها") { _, _ ->
                runCatching { ReminderManager(this).cancelAll() }
                    .onSuccess { removed ->
                        val message = "$removed یادآوری لغو شد."
                        setStatus(message)
                        voiceController.speak(message)
                    }
                    .onFailure { error ->
                        val message = "لغو یادآوری‌ها ناموفق بود: " + (error.message ?: "خطای نامشخص")
                        setStatus(message)
                        voiceController.speak(message)
                    }
            }
            .show()
    }

    private fun requestPhotoCapture() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q &&
            checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED
        ) {
            AlertDialog.Builder(this)
                .setTitle("اجازهٔ ذخیرهٔ عکس")
                .setMessage(
                    "در نسخهٔ قدیمی Android، ذخیرهٔ عکس در پوشهٔ تصاویر به مجوز ذخیره‌سازی نیاز دارد. " +
                        "EL_AGENT خودش به دوربین دسترسی مستقیم نمی‌گیرد و فقط برنامهٔ دوربین Android را باز می‌کند."
                )
                .setNegativeButton("انصراف", null)
                .setPositiveButton("ادامه و درخواست مجوز") { _, _ ->
                    requestPermissions(
                        arrayOf(Manifest.permission.WRITE_EXTERNAL_STORAGE),
                        cameraStoragePermissionRequest
                    )
                }
                .show()
            return
        }
        launchPhotoCapture()
    }

    private fun launchPhotoCapture() {
        if (pendingPhotoUri != null) {
            setStatus("یک درخواست دوربین هنوز باز است؛ ابتدا همان را کامل یا لغو کن.")
            return
        }
        val displayName = "EL_AGENT_" +
            SimpleDateFormat("yyyyMMdd_HHmmss_SSS", Locale.US).format(Date()) + ".jpg"
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, displayName)
            put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(
                    MediaStore.Images.Media.RELATIVE_PATH,
                    Environment.DIRECTORY_PICTURES + "/EL_AGENT"
                )
            } else {
                val legacyDirectory = java.io.File(
                    Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES),
                    "EL_AGENT"
                )
                check(legacyDirectory.isDirectory || legacyDirectory.mkdirs()) {
                    "پوشهٔ ذخیره‌سازی عکس قابل ساخت نیست."
                }
                put(
                    MediaStore.Images.Media.DATA,
                    java.io.File(legacyDirectory, displayName).absolutePath
                )
            }
        }
        val uri = contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
        if (uri == null) {
            setStatus("فضای ذخیره‌سازی عکس در دسترس نیست.")
            voiceController.speak("ساخت فایل عکس ناموفق بود.")
            return
        }

        val cameraIntent = Intent(MediaStore.ACTION_IMAGE_CAPTURE).apply {
            putExtra(MediaStore.EXTRA_OUTPUT, uri)
            clipData = ClipData.newUri(contentResolver, "EL_AGENT photo output", uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        }
        pendingPhotoUri = uri
        try {
            // Start the implicit intent directly; package visibility must not hide a valid camera app.
            startActivityForResult(cameraIntent, cameraCaptureRequest)
            setStatus("دوربین Android باز شد؛ پس از ثبت عکس، تصویر در پوشهٔ Pictures/EL_AGENT ذخیره می‌شود.")
        } catch (error: Exception) {
            pendingPhotoUri = null
            contentResolver.delete(uri, null, null)
            setStatus("بازکردن دوربین ناموفق بود: " + (error.message ?: "خطای Android"))
        }
    }

    private fun addCameraControls(root: LinearLayout) {
        root.addView(TextView(this).apply {
            text = "دوربین و تصویر"
            textSize = 17f
            setTextColor(Color.rgb(67, 174, 193))
        }, fieldParams())
        root.addView(TextView(this).apply {
            text = "فرمان «سیا، عکس بگیر» برنامهٔ دوربین رسمی Android را باز می‌کند. EL_AGENT از Camera API مستقیم استفاده نمی‌کند؛ عکس پس از تأیید و ثبت در دوربین، در پوشهٔ Pictures/EL_AGENT ذخیره می‌شود."
            textSize = 12f
            setTextColor(Color.rgb(172, 186, 202))
        }, fieldParams())
        root.addView(Button(this).apply {
            text = "📷 گرفتن عکس با دوربین گوشی"
            setOnClickListener { requestPhotoCapture() }
        }, buttonParams())
    }

    private fun addReminderControls(root: LinearLayout) {
        root.addView(TextView(this).apply {
            text = "یادآوری‌های محلی"
            textSize = 17f
            setTextColor(Color.rgb(67, 174, 193))
        }, fieldParams())
        root.addView(TextView(this).apply {
            text = "مثال: «سیا، ۵ دقیقه دیگه یادم بنداز آب بخور». یادآوری‌ها روی همین دستگاه ذخیره می‌شوند و بعد از راه‌اندازی مجدد گوشی دوباره زمان‌بندی خواهند شد. زمان اعلان ممکن است با سیاست صرفه‌جویی باتری Android کمی جابه‌جا شود."
            textSize = 12f
            setTextColor(Color.rgb(172, 186, 202))
        }, fieldParams())
        root.addView(Button(this).apply {
            text = "نمایش یادآوری‌های فعال"
            setOnClickListener { showReminders() }
        }, buttonParams())
        root.addView(Button(this).apply {
            text = "لغو همهٔ یادآوری‌ها"
            setOnClickListener { confirmCancelAllReminders() }
        }, buttonParams())
    }

    private fun addPermissionCenterControls(root: LinearLayout) {
        root.addView(TextView(this).apply {
            text = "مرکز مجوزها"
            textSize = 20f
            setTextColor(Color.rgb(190, 160, 255))
        }, fieldParams())
        root.addView(TextView(this).apply {
            text = "هر دسترسی فقط وقتی لازم باشد درخواست می‌شود. توضیحش را می‌بینی و انتخاب نهایی همیشه با خودت است."
            textSize = 12f
            setTextColor(Color.rgb(172, 186, 202))
        }, fieldParams())
        accessStatusView = TextView(this).apply {
            textSize = 13f
            setTextColor(Color.rgb(198, 214, 225))
            setPadding(14, 14, 14, 14)
            background = GradientDrawable().apply {
                setColor(Color.rgb(23, 32, 47))
                cornerRadius = 16f
                setStroke(1, Color.rgb(40, 53, 73))
            }
        }
        root.addView(accessStatusView, fieldParams())
        root.addView(Button(this).apply {
            text = "به‌روزرسانی وضعیت دسترسی‌ها"
            setOnClickListener { refreshAccessStatus() }
        }, buttonParams())

        root.addView(TextView(this).apply {
            text = "مجوزهای برنامه"
            textSize = 16f
            setTextColor(Color.rgb(67, 174, 193))
        }, fieldParams())
        addRuntimePermissionButton(root, "میکروفون", Manifest.permission.RECORD_AUDIO, 4102)
        addRuntimePermissionButton(root, "مخاطبین", Manifest.permission.READ_CONTACTS, readContactsRequest)
        addRuntimePermissionButton(root, "تماس تلفنی", Manifest.permission.CALL_PHONE, callPhoneRequest)
        if (Build.VERSION.SDK_INT >= 33) {
            addRuntimePermissionButton(root, "نمایش اعلان‌ها", Manifest.permission.POST_NOTIFICATIONS, postNotificationsRequest)
        }

        root.addView(TextView(this).apply {
            text = "دسترسی‌های ویژهٔ اندروید"
            textSize = 16f
            setTextColor(Color.rgb(67, 174, 193))
        }, fieldParams())
        root.addView(Button(this).apply {
            text = "فعال‌سازی پیمایش محدود رابط گوشی"
            setOnClickListener {
                showOwnerDisclosure(
                    "دسترسی Accessibility",
                    "این سرویس فقط با فرمان صریح تو عمل می‌کند: ناوبری محدود و خواندن متن قابل‌دسترسی صفحه. خواندن صفحه فقط در همان لحظه انجام می‌شود؛ فیلدهای رمز و ورودی قابل‌ویرایش نادیده گرفته می‌شوند و متن صفحه ذخیره یا به سرویس آنلاین ارسال نمی‌شود.",
                    Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
                )
            }
        }, buttonParams())
        root.addView(Button(this).apply {
            text = "دسترسی خواندن اعلان‌ها"
            setOnClickListener {
                showOwnerDisclosure(
                    "دسترسی به اعلان‌ها",
                    "این دسترسی می‌تواند متن اعلان‌های برنامه‌ها را در اختیار EL_AGENT بگذارد. برای نمایش اعلان‌های اخیر، پیش‌نمایش کوتاه فقط در حافظهٔ موقت همین گوشی نگهداری می‌شود؛ به Hub یا سرویس هوش مصنوعی ارسال نمی‌شود.",
                    Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
                )
            }
        }, buttonParams())
        root.addView(Button(this).apply {
            text = "اجازهٔ تغییر تنظیمات قابل‌نوشتن"
            setOnClickListener {
                showOwnerDisclosure(
                    "تغییر تنظیمات سیستم",
                    "این مجوز برای تغییر تنظیمات قابل‌نوشتن مانند روشنایی صفحه استفاده می‌شود؛ تنظیمات محافظت‌شدهٔ سیستم را باز نمی‌کند.",
                    Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:$packageName"))
                )
            }
        }, buttonParams())
        root.addView(Button(this).apply {
            text = "دسترسی آمار استفاده از برنامه‌ها"
            setOnClickListener {
                showOwnerDisclosure(
                    "آمار استفاده از برنامه‌ها",
                    "این دسترسی فقط برای گزارش اختیاری مدت استفاده از برنامه‌هاست. گزارش به‌صورت محلی نمایش داده می‌شود و به سرور ارسال نمی‌شود؛ ردکردن آن روی میکروفون، صدای فارسی، فرمان‌های صوتی یا خواندن صفحه اثری ندارد.",
                    Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)
                )
            }
        }, buttonParams())
        root.addView(Button(this).apply {
            text = "گزارش روزانهٔ مصرف برنامه‌ها"
            setOnClickListener {
                val message = showUsageInsights()
                setStatus(message)
                voiceController.speak(message)
            }
        }, buttonParams())
        root.addView(Button(this).apply {
            text = "دسترسی مدیریت مزاحم نشوید"
            setOnClickListener {
                showOwnerDisclosure(
                    "سیاست اعلان‌ها و مزاحم نشوید",
                    "این دسترسی امکان مدیریت سیاست اعلان‌ها و حالت‌های مزاحم نشوید را می‌دهد. رفتار دقیق تابع نسخهٔ Android است.",
                    Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS)
                )
            }
        }, buttonParams())
        root.addView(Button(this).apply {
            text = "فعال‌کردن مزاحم نشوید"
            setOnClickListener {
                runCatching { setDoNotDisturb(true) }
                    .onSuccess { setStatus(it); voiceController.speak(it) }
                    .onFailure { setStatus("فعال‌سازی DND ناموفق بود: " + (it.message ?: "خطای Android")) }
            }
        }, buttonParams())
        root.addView(Button(this).apply {
            text = "خاموش‌کردن مزاحم نشوید"
            setOnClickListener {
                runCatching { setDoNotDisturb(false) }
                    .onSuccess { setStatus(it); voiceController.speak(it) }
                    .onFailure { setStatus("خاموش‌سازی DND ناموفق بود: " + (it.message ?: "خطای Android")) }
            }
        }, buttonParams())
        root.addView(Button(this).apply {
            text = "مدیریت آلارم‌های دقیق"
            setOnClickListener {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    showOwnerDisclosure(
                        "آلارم دقیق",
                        "دسترسی آلارم دقیق فقط برای یادآور یا آلارم زمان‌دارِ واقعاً دقیق لازم است و ممکن است توسط Android لغو شود.",
                        Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:$packageName"))
                    )
                } else setStatus("در این نسخهٔ Android دسترسی جداگانهٔ آلارم دقیق لازم نیست.")
            }
        }, buttonParams())
        root.addView(Button(this).apply {
            text = "تنظیمات مصرف باتری EL_AGENT"
            setOnClickListener {
                showOwnerDisclosure(
                    "تنظیمات باتری",
                    "این صفحه فقط تنظیمات باتری خود برنامه را باز می‌کند. درخواست حذف محدودیت باتری به‌صورت خودکار انجام نمی‌شود، چون مصرف باتری و اجرای پس‌زمینه را افزایش می‌دهد.",
                    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName"))
                )
            }
        }, buttonParams())

        root.addView(TextView(this).apply {
            text = "میان‌برهای تنظیمات گوشی"
            textSize = 16f
            setTextColor(Color.rgb(67, 174, 193))
        }, fieldParams())
        addPanelButton(root, "باز کردن پنل Wi-Fi", "wifi")
        addPanelButton(root, "باز کردن پنل اینترنت", "internet")
        addPanelButton(root, "باز کردن تنظیمات Bluetooth", "bluetooth")
        addPanelButton(root, "باز کردن پنل صدا", "volume")
        refreshAccessStatus()
    }

    private fun addPanelButton(root: LinearLayout, label: String, panel: String) {
        root.addView(Button(this).apply {
            text = label
            setOnClickListener {
                runCatching { setStatus(openSettingsPanel(panel)) }
                    .onFailure { setStatus("بازکردن پنل ناموفق بود: ${it.message ?: "خطای Android"}") }
            }
        }, buttonParams())
    }

    private fun addRuntimePermissionButton(
        root: LinearLayout,
        label: String,
        permission: String,
        requestCode: Int
    ) {
        root.addView(Button(this).apply {
            text = "بررسی یا درخواست دسترسی: $label"
            setOnClickListener {
                if (checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED) {
                    setStatus("مجوز $label از قبل فعال است.")
                } else {
                    AlertDialog.Builder(this@MainActivity)
                        .setTitle("درخواست مجوز $label")
                        .setMessage("فقط برای قابلیت مرتبط استفاده می‌شود. Android خودش انتخاب نهایی را از تو می‌گیرد.")
                        .setNegativeButton("انصراف", null)
                        .setPositiveButton("درخواست از Android") { _, _ ->
                            pendingGenericPermissionLabel = label
                            requestPermissions(arrayOf(permission), genericPermissionRequest)
                        }
                        .show()
                }
            }
        }, buttonParams())
    }

    private fun isAccessibilityServiceEnabled(): Boolean {
        val enabled = Settings.Secure.getInt(contentResolver, Settings.Secure.ACCESSIBILITY_ENABLED, 0) == 1
        val component = ComponentName(this, ELAgentAccessibilityService::class.java).flattenToString()
        val services = Settings.Secure.getString(contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES).orEmpty()
        return enabled && services.split(':').any { it.equals(component, ignoreCase = true) }
    }

    private fun isNotificationListenerEnabled(): Boolean {
        val component = ComponentName(this, ELAgentNotificationListenerService::class.java).flattenToString()
        val listeners = Settings.Secure.getString(contentResolver, "enabled_notification_listeners").orEmpty()
        return listeners.split(':').any { it.equals(component, ignoreCase = true) }
    }

    /**
     * Shows the last 24 hours of app foreground time locally.
     * Usage data is never added to command context or transmitted to Hub/providers.
     */
    /**
     * Uses the system MediaSession API and the owner's Notification Listener grant.
     * It sends transport commands only; it does not read track titles or notification text.
     */
    private fun controlMediaPlayback(action: String): String {
        if (!isNotificationListenerEnabled()) {
            showOwnerDisclosure(
                "دسترسی کنترل پخش رسانه",
                "برای کنترل پخش برنامه‌های رسانه‌ای، Android باید دسترسی اعلان‌ها را به EL_AGENT بدهد تا بتواند جلسه‌های رسانهٔ فعال را پیدا کند. EL_AGENT عنوان آهنگ، متن اعلان یا محتوای پیام‌ها را برای این قابلیت نمی‌خواند.",
                Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
            )
            return "برای کنترل پخش، ابتدا دسترسی اعلان‌ها را در تنظیمات Android فعال کن و فرمان را دوباره بگو."
        }

        val component = ComponentName(this, ELAgentNotificationListenerService::class.java)
        val sessionManager = getSystemService(android.content.Context.MEDIA_SESSION_SERVICE)
            as android.media.session.MediaSessionManager
        val controllers = sessionManager.getActiveSessions(component)
        val supportedController = controllers.firstOrNull { controller ->
            val state = controller.playbackState ?: return@firstOrNull false
            val stateIsActive = state.state in setOf(
                android.media.session.PlaybackState.STATE_PLAYING,
                android.media.session.PlaybackState.STATE_PAUSED,
                android.media.session.PlaybackState.STATE_BUFFERING,
                android.media.session.PlaybackState.STATE_CONNECTING
            )
            stateIsActive && MediaTransportActionPolicy.supports(action, state.actions)
        } ?: return "جلسهٔ رسانه‌ای فعالی که این فرمان را پشتیبانی کند پیدا نشد."

        when (action) {
            "play" -> supportedController.transportControls.play()
            "pause" -> supportedController.transportControls.pause()
            "next" -> supportedController.transportControls.skipToNext()
            "previous" -> supportedController.transportControls.skipToPrevious()
        }
        val message = when (action) {
            "play" -> "فرمان ادامهٔ پخش به برنامهٔ رسانه ارسال شد."
            "pause" -> "فرمان مکث به برنامهٔ رسانه ارسال شد."
            "next" -> "فرمان قطعهٔ بعدی به برنامهٔ رسانه ارسال شد."
            else -> "فرمان قطعهٔ قبلی به برنامهٔ رسانه ارسال شد."
        }
        return message
    }

    private fun addMediaControls(root: LinearLayout) {
        root.addView(TextView(this).apply {
            text = "کنترل پخش رسانه"
            textSize = 17f
            setTextColor(Color.rgb(67, 174, 193))
        }, fieldParams())
        root.addView(TextView(this).apply {
            text = "برای کنترل پخش، دسترسی اعلان‌ها را از تنظیمات Android فعال کن. اگر برنامهٔ پخش از فرمانی پشتیبانی نکند، تغییری انجام نمی‌شود."
            textSize = 12f
            setTextColor(Color.rgb(172, 186, 202))
        }, fieldParams())
        val actions = listOf(
            "▶ ادامهٔ پخش" to "play",
            "⏸ مکث" to "pause",
            "⏭ قطعهٔ بعدی" to "next",
            "⏮ قطعهٔ قبلی" to "previous"
        )
        actions.forEach { (label, action) ->
            root.addView(Button(this).apply {
                text = label
                setOnClickListener {
                    runCatching { controlMediaPlayback(action) }
                        .onSuccess { setStatus(it); voiceController.speak(it) }
                        .onFailure {
                            setStatus("فرمان رسانه اجرا نشد: " + (it.message ?: "خطای Android"))
                        }
                }
            }, buttonParams())
        }
    }

    private fun showUsageInsights(): String {
        if (!hasUsageAccess()) {
            showOwnerDisclosure(
                "فعال‌سازی گزارش مصرف برنامه‌ها",
                "برای گزارش اختیاری و تجمیعی مدت استفاده از برنامه‌ها، Android باید دسترسی Usage Access را به SIA بدهد. اعداد را خود Android به‌صورت بازه‌های روزانه ارائه می‌کند و الزاماً معادل یک بازهٔ دقیق و شناور ۲۴ ساعته نیستند. داده فقط روی همین گوشی نمایش داده می‌شود و به Hub یا سرویس هوش مصنوعی ارسال نمی‌شود.",
                Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)
            )
            return "برای گزارش روزانهٔ مصرف برنامه‌ها، ابتدا دسترسی Usage Access را در تنظیمات Android فعال کن و فرمان را دوباره بگو."
        }

        val now = System.currentTimeMillis()
        val start = now - TimeUnit.HOURS.toMillis(24)
        val usageManager = getSystemService(USAGE_STATS_SERVICE) as android.app.usage.UsageStatsManager
        val entries = usageManager.queryUsageStats(
            android.app.usage.UsageStatsManager.INTERVAL_DAILY,
            start,
            now
        ).orEmpty()

        val totals = entries
            .filter { it.packageName != packageName && it.totalTimeInForeground > 0L }
            .groupBy { it.packageName }
            .mapValues { (_, values) -> values.sumOf { it.totalTimeInForeground } }
            .entries
            .sortedByDescending { it.value }
            .take(12)

        if (totals.isEmpty()) {
            AlertDialog.Builder(this)
                .setTitle("گزارش روزانهٔ مصرف برنامه‌ها")
                .setMessage("Android هنوز دادهٔ تجمیعی روزانهٔ قابل‌نمایشی ارائه نکرده است. ممکن است دسترسی تازه فعال شده باشد یا آمار هنوز آماده نشده باشد.")
                .setPositiveButton("بستن", null)
                .show()
            return "دادهٔ مصرف برنامه‌ها در حال حاضر در دسترس نیست."
        }

        val rows = totals.map { item ->
            val label = runCatching {
                val info = packageManager.getApplicationInfo(item.key, 0)
                packageManager.getApplicationLabel(info).toString()
            }.getOrDefault(item.key)
            val hours = item.value / 3_600_000L
            val minutes = (item.value % 3_600_000L) / 60_000L
            val duration = if (hours > 0L) hours.toString() + " ساعت و " + minutes + " دقیقه"
                else minutes.toString() + " دقیقه"
            "• " + label + " — " + duration
        }
        AlertDialog.Builder(this)
            .setTitle("مصرف برنامه‌ها · گزارش روزانهٔ Android")
            .setMessage(rows.joinToString("\n"))
            .setPositiveButton("بستن", null)
            .show()
        return "گزارش تجمیعی روزانهٔ مصرف برنامه‌ها فقط روی همین گوشی نمایش داده شد."
    }

    /**
     * Changes DND only after the owner has granted Android's notification policy access.
     */
    private fun setDoNotDisturb(enabled: Boolean): String {
        val notificationManager = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        if (!notificationManager.isNotificationPolicyAccessGranted) {
            showOwnerDisclosure(
                "دسترسی حالت مزاحم نشوید",
                "برای تغییر حالت مزاحم نشوید، Android باید مجوز Notification Policy Access را به EL_AGENT بدهد. این مجوز فقط پس از تأیید تو در تنظیمات سیستم فعال می‌شود.",
                Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS)
            )
            return "برای کنترل مزاحم نشوید، ابتدا مجوز Notification Policy Access را فعال کن و فرمان را دوباره بگو."
        }
        notificationManager.setInterruptionFilter(
            if (enabled) NotificationManager.INTERRUPTION_FILTER_NONE
            else NotificationManager.INTERRUPTION_FILTER_ALL
        )
        return if (enabled) "حالت مزاحم نشوید روشن شد." else "حالت مزاحم نشوید خاموش شد."
    }

    private fun hasUsageAccess(): Boolean {
        val appOps = getSystemService(APP_OPS_SERVICE) as AppOpsManager
        return appOps.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, android.os.Process.myUid(), packageName) ==
            AppOpsManager.MODE_ALLOWED
    }

    private fun refreshAccessStatus() {
        if (!::accessStatusView.isInitialized) return
        val notificationListener = isNotificationListenerEnabled()
        val accessibility = isAccessibilityServiceEnabled()
        val writeSettings = Settings.System.canWrite(this)
        val usage = hasUsageAccess()
        val dnd = (getSystemService(NOTIFICATION_SERVICE) as NotificationManager).isNotificationPolicyAccessGranted
        val exactAlarm = Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
            (getSystemService(ALARM_SERVICE) as AlarmManager).canScheduleExactAlarms()
        val microphone = checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        val contacts = checkSelfPermission(Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED
        val phone = checkSelfPermission(Manifest.permission.CALL_PHONE) == PackageManager.PERMISSION_GRANTED
        val notifications = Build.VERSION.SDK_INT < 33 ||
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        accessStatusView.text = listOf(
            "میکروفون: ${stateLabel(microphone)}",
            "مخاطبین: ${stateLabel(contacts)}",
            "تماس: ${stateLabel(phone)}",
            "اعلان‌های برنامه: ${stateLabel(notifications)}",
            "Accessibility: ${stateLabel(accessibility)}",
            "Notification Listener: ${stateLabel(notificationListener)}",
            "تغییر تنظیمات قابل‌نوشتن: ${stateLabel(writeSettings)}",
            "آمار استفاده: ${stateLabel(usage)}",
            "مزاحم نشوید: ${stateLabel(dnd)}",
            "آلارم دقیق: ${stateLabel(exactAlarm)}"
        ).joinToString("\n")
    }

    private fun stateLabel(granted: Boolean): String = if (granted) "فعال" else "غیرفعال"

    private fun showRecentNotifications(): String {
        if (!isNotificationListenerEnabled()) {
            showOwnerDisclosure(
                "فعال‌سازی دسترسی اعلان‌ها",
                "اعلان‌ها ممکن است حاوی پیام خصوصی باشند. EL_AGENT فقط پس از فرمان تو پیش‌نمایش آخرین اعلان‌ها را روی همین گوشی نشان می‌دهد و آن‌ها را به مدل یا Hub نمی‌فرستد.",
                Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
            )
            return "برای دیدن اعلان‌ها، دسترسی اعلان‌ها را در تنظیمات Android فعال کن."
        }
        val items = LocalNotificationCache.recent()
        val message = if (items.isEmpty()) {
            "اعلان تازه‌ای در حافظهٔ موقت EL_AGENT موجود نیست. سرویس فقط اعلان‌های جدید پس از فعال‌سازی را ثبت می‌کند."
        } else {
            items.take(12).joinToString("\n\n") { item ->
                "${item.appLabel} · ${item.title}\n${item.text}"
            }
        }
        AlertDialog.Builder(this)
            .setTitle("اعلان‌های اخیر · فقط روی دستگاه")
            .setMessage(message)
            .setPositiveButton("بستن", null)
            .setNeutralButton("پاک‌کردن پیش‌نمایش‌ها") { _, _ -> LocalNotificationCache.clear(); setStatus("پیش‌نمایش‌های موقت اعلان پاک شدند.") }
            .show()
        return "اعلان‌های اخیر در پنجرهٔ محلی نمایش داده شدند."
    }

    private fun appSearchTerms(target: String): List<String> {
        val normalized = normalizeDeviceText(target)
        val aliases = when (normalized) {
            "تلگرام" -> listOf("telegram")
            "واتساپ", "واتس اپ" -> listOf("whatsapp")
            "اینستاگرام" -> listOf("instagram")
            "یوتیوب" -> listOf("youtube")
            "کروم" -> listOf("chrome", "google chrome")
            "دوربین" -> listOf("camera")
            "ماشین حساب", "حسابگر" -> listOf("calculator")
            "تنظیمات" -> listOf("settings")
            "پیامک", "پیام ها" -> listOf("messages", "messaging")
            "نقشه" -> listOf("maps")
            "گالری" -> listOf("gallery", "photos")
            else -> emptyList()
        }
        return (listOf(normalized) + aliases).distinct().filter { it.isNotBlank() }
    }

    @Suppress("DEPRECATION")
    private fun launchInstalledAppByName(target: String) {
        val terms = appSearchTerms(target)
        val launcherIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val apps = runCatching {
            packageManager.queryIntentActivities(launcherIntent, 0)
                .filter { it.activityInfo != null && it.activityInfo.packageName != packageName }
                .groupBy { it.activityInfo.packageName }
                .values.map { it.first() }
                .map { info ->
                    LaunchableApp(
                        info.loadLabel(packageManager).toString(),
                        info.activityInfo.packageName,
                        info.activityInfo.name
                    )
                }
        }.getOrElse {
            setStatus("فهرست برنامه‌های قابل اجرا از Android دریافت نشد.")
            return
        }
        val ranked = apps.mapNotNull { app ->
            val label = normalizeDeviceText(app.label)
            val packageLabel = normalizeDeviceText(app.packageName.replace('.', ' '))
            val score = terms.maxOfOrNull { term ->
                when {
                    label == term -> 100
                    label.startsWith(term) -> 85
                    label.contains(term) -> 70
                    packageLabel.contains(term) -> 60
                    term.contains(label) && label.length >= 3 -> 40
                    else -> 0
                }
            } ?: 0
            if (score > 0) score to app else null
        }.sortedByDescending { it.first }

        if (ranked.isEmpty()) {
            val message = "برنامهٔ «$target» پیدا نشد. ممکن است نصب نباشد یا در فهرست برنامه‌های قابل اجرا نمایش داده نشود."
            setStatus(message)
            voiceController.speak(message)
            return
        }
        val bestScore = ranked.first().first
        val matches = ranked.filter { it.first == bestScore }.map { it.second }
        if (matches.size == 1) {
            launchSelectedApp(matches.first())
            return
        }
        AlertDialog.Builder(this)
            .setTitle("چند برنامه با نام «$target» پیدا شد")
            .setItems(matches.map { it.label }.toTypedArray()) { _, which ->
                if (which in matches.indices) launchSelectedApp(matches[which])
            }
            .setNegativeButton("انصراف", null)
            .show()
        setStatus("چند برنامهٔ مشابه پیدا شد؛ یکی را انتخاب کن.")
    }

    private fun launchSelectedApp(app: LaunchableApp) {
        runCatching {
            startActivity(
                Intent(Intent.ACTION_MAIN)
                    .addCategory(Intent.CATEGORY_LAUNCHER)
                    .setClassName(app.packageName, app.activityName)
            )
        }.onSuccess {
            val message = "برنامهٔ ${app.label} باز شد."
            setStatus(message)
            voiceController.speak(message)
        }.onFailure {
            val message = "باز کردن برنامهٔ ${app.label} ناموفق بود: ${it.message ?: "خطای Android"}"
            setStatus(message)
            voiceController.speak(message)
        }
    }

    private fun launchAllowlisted(alias: String) {
        when (alias) {
            "chatgpt" -> {
                val appIntent = packageManager.getLaunchIntentForPackage("com.openai.chatgpt")
                if (appIntent != null) startActivity(appIntent)
                else startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://chatgpt.com/")))
            }
            "browser" -> startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://example.com/")))
            else -> throw IllegalArgumentException("Unsupported Android app alias.")
        }
    }


    private fun showThirdPartyNotices() {
        val noticeText = runCatching {
            assets.open("licenses/THIRD_PARTY_NOTICES.txt").bufferedReader(Charsets.UTF_8).use { it.readText() }
        }.getOrElse { "اطلاعات مجوزها در دسترس نیست." }
        val content = TextView(this).apply {
            text = noticeText
            textSize = 13f
            setTextColor(Color.rgb(232, 238, 248))
            setPadding(20, 12, 20, 12)
            setTextIsSelectable(true)
        }
        val scroll = ScrollView(this).apply { addView(content) }
        AlertDialog.Builder(this)
            .setTitle("سازندگان و مجوزهای نرم‌افزار")
            .setView(scroll)
            .setPositiveButton("بستن", null)
            .show()
    }

    private fun addFreeProviderKeyEditor(root: LinearLayout, providerId: String, providerLabel: String) {
        val field = EditText(this).apply {
            hint = "کلید API · " + providerLabel
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            setTextColor(Color.WHITE)
            setHintTextColor(Color.rgb(142, 158, 180))
            setSingleLine(true)
        }
        root.addView(field, fieldParams())
        root.addView(Button(this).apply {
            text = "ذخیره امن کلید · " + providerLabel
            setOnClickListener {
                runCatching { store.saveProviderApiKey(providerId, field.text.toString()) }
                    .onSuccess {
                        field.text.clear()
                        setStatus("کلید " + providerLabel + " در حافظهٔ رمزگذاری‌شده ذخیره شد.")
                    }
                    .onFailure { setStatus(it.message ?: "ذخیرهٔ کلید ناموفق بود.") }
            }
        }, buttonParams())
        root.addView(Button(this).apply {
            text = "حذف کلید · " + providerLabel
            setOnClickListener {
                runCatching { store.clearProviderApiKey(providerId) }
                    .onSuccess {
                        field.text.clear()
                        setStatus("کلید " + providerLabel + " حذف شد.")
                    }
                    .onFailure { setStatus(it.message ?: "حذف کلید ناموفق بود.") }
            }
        }, buttonParams())
    }

    private fun fieldParams() = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
        bottomMargin = (12 * resources.displayMetrics.density).toInt()
    }
    private fun buttonParams() = fieldParams()
    private fun setBusy(message: String) = runOnUiThread { setStatus(message) }
    private fun setStatus(message: String) {
        if (!::status.isInitialized) return
        status.text = message
        val normalized = message.lowercase(Locale.ROOT)
        val accent = when {
            listOf("ناموفق", "خطا", "نشد", "پیدا نشد", "در دسترس نیست", "مجاز نیست", "رد شد").any { normalized.contains(it) } ->
                Color.rgb(241, 114, 127)
            listOf("نیاز", "مجوز", "تأیید", "انتخاب کن").any { normalized.contains(it) } ->
                Color.rgb(255, 190, 126)
            listOf("در حال", "بررسی", "جست‌وجو", "آماده‌سازی").any { normalized.contains(it) } ->
                Color.rgb(67, 174, 193)
            listOf("آماده است", "فعال شد", "متصل است", "ذخیره شد", "باز شد", "روشن شد", "خاموش شد", "ثبت شد").any { normalized.contains(it) } ->
                Color.rgb(92, 185, 138)
            else -> Color.rgb(214, 225, 238)
        }
        status.setTextColor(accent)
        (status.background?.mutate() as? GradientDrawable)?.setStroke(
            resources.displayMetrics.density.toInt().coerceAtLeast(1),
            accent
        )
    }

    private fun scheduleHeartbeat() {
        val request = PeriodicWorkRequestBuilder<HeartbeatWorker>(15, TimeUnit.MINUTES)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .build()
        WorkManager.getInstance(this).enqueueUniquePeriodicWork(
            "el-agent-heartbeat", ExistingPeriodicWorkPolicy.KEEP, request
        )
    }

    override fun onSaveInstanceState(outState: Bundle) {
        pendingPhotoUri?.toString()?.let { outState.putString(STATE_PENDING_PHOTO_URI, it) }
        super.onSaveInstanceState(outState)
    }

    override fun onResume() {
        super.onResume()
        activityInForeground = true
        refreshAccessStatus()
        runCatching { ReminderManager(this).rescheduleAfterBoot() }
            .onFailure { setStatus("بازیابی یادآوری‌ها انجام نشد: " + (it.message ?: "خطای نامشخص")) }
        if (intent?.action == ReminderManager.ACTION_OPEN_REMINDERS) {
            setIntent(Intent(intent).apply { action = null })
            window.decorView.post { showReminders() }
        }
        updateExecutionUi()
    }

    override fun onPause() {
        activityInForeground = false
        updateExecutionUi()
        if (voiceActive) {
            voiceController.cancel()
            voiceActive = false
            if (::voiceButton.isInitialized) {
                voiceButton.isEnabled = true
                voiceButton.text = "🎙  صحبت با سیا"
            }
        }
        super.onPause()
    }

    override fun onDestroy() {
        if (::voiceController.isInitialized) voiceController.close()
        executor.shutdown()
        plannerExecutor.shutdown()
        super.onDestroy()
    }
}
