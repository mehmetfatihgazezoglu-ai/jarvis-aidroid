package com.jarvis.agent

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.InputType
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch

class MainActivity : AppCompatActivity() {

    private enum class MainTab {
        CHAT,
        SETUP
    }

    private var activeTab: MainTab = MainTab.SETUP

    private lateinit var chatTabButton: Button
    private lateinit var setupTabButton: Button
    private lateinit var chatTabContainer: LinearLayout
    private lateinit var setupTabContainer: ScrollView

    // Chat UI views
    private lateinit var chatScrollView: ScrollView
    private lateinit var chatMessagesContainer: LinearLayout
    private lateinit var chatInputField: EditText
    private lateinit var chatSendButton: Button
    private lateinit var chatTtsSwitch: Switch
    private val chatHistory = mutableListOf<ChatTurn>()
    private var isChatLoading = false
    private var chatVoiceManager: VoiceManager? = null

    // Setup UI views
    private lateinit var setupProgressLabel: TextView
    private lateinit var setupProgressBar: ProgressBar

    private lateinit var accessibilityStatusDot: View
    private lateinit var accessibilityStatusLabel: TextView

    private lateinit var overlayStatusDot: View
    private lateinit var overlayStatusLabel: TextView

    private lateinit var captureStatusDot: View
    private lateinit var captureStatusLabel: TextView

    private lateinit var apiStatusDot: View
    private lateinit var apiStatusLabel: TextView

    private lateinit var apiKeyInput: EditText
    private lateinit var textCommandInput: EditText
    private lateinit var feedbackLabel: TextView
    private lateinit var hudSwitch: Switch

    private var updatingSwitchProgrammatically = false

    private val runtimePermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        val micGranted = results[Manifest.permission.RECORD_AUDIO] == true || hasMicrophonePermission()
        if (micGranted) {
            requestScreenCaptureConsent()
        } else {
            showFeedback("Mikrofon izni sesli komutlar için gereklidir.")
        }
        refreshSetupStatus()
    }

    private val screenCaptureLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK && result.data != null) {
            val serviceIntent = Intent(this, ScreenCaptureService::class.java).apply {
                action = ScreenCaptureService.ACTION_START
                putExtra(ScreenCaptureService.EXTRA_RESULT_CODE, result.resultCode)
                putExtra(ScreenCaptureService.EXTRA_RESULT_DATA, result.data)
            }
            ContextCompat.startForegroundService(this, serviceIntent)
            showFeedback("Ekran yakalama servisi başlatıldı.")
        } else {
            showFeedback("Ekran yakalama izni reddedildi.")
        }
        refreshSetupStatus()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        chatVoiceManager = VoiceManager(
            context = this,
            onCommandRecognized = {},
            onListeningChanged = {},
            onErrorMessage = {}
        )
        setContentView(buildRootMonochromeUi())
        val savedKey = GeminiAgentClient.loadApiKey(this)
        apiKeyInput.setText(savedKey)
        refreshSetupStatus()

        appendAssistantBubble(
            "Merhaba Efendim. Benimle normal bir yapay zeka asistanı gibi sohbet edebilir veya Kurulum sekmesinden ekran kontrolünü başlatabilirsiniz."
        )
        switchTab(if (savedKey.isNotEmpty()) MainTab.CHAT else MainTab.SETUP)
    }

    override fun onResume() {
        super.onResume()
        refreshSetupStatus()
    }

    override fun onDestroy() {
        chatVoiceManager?.release()
        chatVoiceManager = null
        super.onDestroy()
    }

    private fun buildRootMonochromeUi(): View {
        val outer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.BLACK)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.MATCH_PARENT
            )
        }

        // Top Header + 2-Mode Tab Switcher (AI Sohbet | Kurulum & Kontrol)
        val headerBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(22), dp(20), dp(12))
            setBackgroundColor(Color.BLACK)
        }

        val titleView = TextView(this).apply {
            text = "J.A.R.V.I.S."
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 24f)
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            letterSpacing = 0.08f
        }

        val subtitleView = TextView(this).apply {
            text = "AI Sohbet & Otonom Ekran Kontrol Asistanı"
            setTextColor(Color.parseColor("#A1A1AA"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            setPadding(0, dp(3), 0, dp(12))
        }

        val tabBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(4), dp(4), dp(4), dp(4))
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#0D0D0F"))
                cornerRadius = dp(8).toFloat()
                setStroke(dp(1), Color.parseColor("#27272A"))
            }
        }

        chatTabButton = Button(this).apply {
            text = "AI Sohbet"
            isAllCaps = false
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            minHeight = 0
            minimumHeight = 0
            setPadding(dp(12), dp(9), dp(12), dp(9))
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            setOnClickListener { switchTab(MainTab.CHAT) }
        }

        setupTabButton = Button(this).apply {
            text = "Kurulum & Kontrol"
            isAllCaps = false
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            minHeight = 0
            minimumHeight = 0
            setPadding(dp(12), dp(9), dp(12), dp(9))
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            setOnClickListener { switchTab(MainTab.SETUP) }
        }

        tabBar.addView(chatTabButton)
        tabBar.addView(setupTabButton)

        headerBox.addView(titleView)
        headerBox.addView(subtitleView)
        headerBox.addView(tabBar)

        chatTabContainer = buildNormalAiChatUi()
        setupTabContainer = buildMonochromeSetupUi()

        outer.addView(headerBox)
        outer.addView(chatTabContainer)
        outer.addView(setupTabContainer)

        return outer
    }

    private fun switchTab(tab: MainTab) {
        activeTab = tab
        val isChat = tab == MainTab.CHAT
        chatTabContainer.visibility = if (isChat) View.VISIBLE else View.GONE
        setupTabContainer.visibility = if (isChat) View.GONE else View.VISIBLE

        styleTabButton(chatTabButton, selected = isChat)
        styleTabButton(setupTabButton, selected = !isChat)
    }

    private fun styleTabButton(button: Button, selected: Boolean) {
        button.setTextColor(if (selected) Color.BLACK else Color.parseColor("#A1A1AA"))
        button.background = GradientDrawable().apply {
            setColor(if (selected) Color.WHITE else Color.TRANSPARENT)
            cornerRadius = dp(6).toFloat()
        }
    }

    /**
     * Normal Yapay Zeka Sohbet Arayüzü (ChatGPT / Gemini tarzı çok turlu metin sohbeti)
     */
    private fun buildNormalAiChatUi(): LinearLayout {
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.BLACK)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
        }

        // Üst sohbet araç çubuğu (Sesli Oku anahtarı + Sohbeti Temizle)
        val toolbar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(20), dp(4), dp(20), dp(8))
        }

        val ttsLabel = TextView(this).apply {
            text = "Yanıtları seslendir (Gemini 3.8 TTS)"
            setTextColor(Color.parseColor("#A1A1AA"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }

        chatTtsSwitch = Switch(this).apply {
            isChecked = false
        }

        val clearBtn = Button(this).apply {
            text = "Temizle"
            isAllCaps = false
            setTextColor(Color.parseColor("#D4D4D8"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
            minHeight = 0
            minimumHeight = 0
            minWidth = 0
            minimumWidth = 0
            setPadding(dp(10), dp(6), dp(10), dp(6))
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#18181B"))
                cornerRadius = dp(6).toFloat()
                setStroke(dp(1), Color.parseColor("#3F3F46"))
            }
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { marginStart = dp(10) }
            setOnClickListener {
                chatVoiceManager?.stopSpeaking()
                chatHistory.clear()
                chatMessagesContainer.removeAllViews()
                appendAssistantBubble("Sohbet temizlendi Efendim. Nasıl yardımcı olabilirim?")
            }
        }

        toolbar.addView(ttsLabel)
        toolbar.addView(chatTtsSwitch)
        toolbar.addView(clearBtn)

        // Mesaj listesi
        chatScrollView = ScrollView(this).apply {
            setBackgroundColor(Color.BLACK)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
        }

        chatMessagesContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(8), dp(16), dp(16))
        }
        chatScrollView.addView(chatMessagesContainer)

        // Alt mesaj yazma çubuğu
        val composerRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(14), dp(10), dp(14), dp(14))
            setBackgroundColor(Color.parseColor("#09090B"))
        }

        chatInputField = EditText(this).apply {
            hint = "J.A.R.V.I.S.'e bir şey sorun..."
            setHintTextColor(Color.parseColor("#71717A"))
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            maxLines = 4
            setPadding(dp(12), dp(10), dp(12), dp(10))
            background = GradientDrawable().apply {
                setColor(Color.BLACK)
                cornerRadius = dp(8).toFloat()
                setStroke(dp(1), Color.parseColor("#3F3F46"))
            }
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = dp(8)
            }
        }

        chatSendButton = Button(this).apply {
            text = "Gönder"
            isAllCaps = false
            setTextColor(Color.BLACK)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            minHeight = 0
            minimumHeight = 0
            setPadding(dp(16), dp(11), dp(16), dp(11))
            background = GradientDrawable().apply {
                setColor(Color.WHITE)
                cornerRadius = dp(8).toFloat()
            }
            setOnClickListener { sendNormalChatMessage() }
        }

        composerRow.addView(chatInputField)
        composerRow.addView(chatSendButton)

        container.addView(toolbar)
        container.addView(chatScrollView)
        container.addView(composerRow)

        return container
    }

    private fun sendNormalChatMessage() {
        if (isChatLoading) return
        val message = chatInputField.text?.toString()?.trim().orEmpty()
        if (message.isEmpty()) return

        chatInputField.setText("")
        appendUserBubble(message)

        val historySnapshot = chatHistory.toList()
        chatHistory.add(ChatTurn(role = "user", text = message))

        isChatLoading = true
        chatSendButton.isEnabled = false
        chatSendButton.text = "..."

        val thinkingView = appendAssistantBubble("Düşünüyor...")

        lifecycleScope.launch {
            val result = GeminiAgentClient.askNormalAi(
                context = this@MainActivity,
                userMessage = message,
                history = historySnapshot
            )

            chatMessagesContainer.removeView(thinkingView)
            isChatLoading = false
            chatSendButton.isEnabled = true
            chatSendButton.text = "Gönder"

            result.onSuccess { reply ->
                chatHistory.add(ChatTurn(role = "model", text = reply))
                appendAssistantBubble(reply)
                if (chatTtsSwitch.isChecked) {
                    chatVoiceManager?.speak(reply.take(280))
                }
            }.onFailure { err ->
                val errorText = err.message ?: "Bağlantı hatası oluştu."
                appendAssistantBubble("Hata: $errorText")
            }
        }
    }

    private fun appendUserBubble(text: String): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(10) }
        }

        val bubble = TextView(this).apply {
            this.text = text
            setTextColor(Color.BLACK)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setPadding(dp(13), dp(10), dp(13), dp(10))
            maxWidth = dp(270)
            background = GradientDrawable().apply {
                setColor(Color.WHITE)
                cornerRadius = dp(12).toFloat()
            }
        }

        row.addView(bubble)
        chatMessagesContainer.addView(row)
        scrollChatToBottom()
        return row
    }

    private fun appendAssistantBubble(text: String): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.START
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(10) }
        }

        val bubble = TextView(this).apply {
            this.text = text
            setTextColor(Color.parseColor("#F4F4F5"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setPadding(dp(13), dp(10), dp(13), dp(10))
            maxWidth = dp(290)
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#111114"))
                cornerRadius = dp(12).toFloat()
                setStroke(dp(1), Color.parseColor("#27272A"))
            }
        }

        row.addView(bubble)
        chatMessagesContainer.addView(row)
        scrollChatToBottom()
        return row
    }

    private fun scrollChatToBottom() {
        chatScrollView.post {
            chatScrollView.fullScroll(View.FOCUS_DOWN)
        }
    }

    private fun buildMonochromeSetupUi(): ScrollView {
        val scrollView = ScrollView(this).apply {
            setBackgroundColor(Color.BLACK)
            isFillViewport = true
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
        }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(8), dp(20), dp(36))
            setBackgroundColor(Color.BLACK)
        }

        // Kurulum İlerleme Kartı (0/4 -> 4/4)
        val progressCard = createCardContainer().apply {
            orientation = LinearLayout.VERTICAL
        }

        setupProgressLabel = TextView(this).apply {
            text = "Kurulum Durumu: 0 / 4"
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            typeface = Typeface.MONOSPACE
        }

        setupProgressBar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 4
            progress = 0
            progressTintList = ColorStateList.valueOf(Color.WHITE)
            progressBackgroundTintList = ColorStateList.valueOf(Color.parseColor("#27272A"))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(6)
            ).apply { topMargin = dp(10) }
        }

        progressCard.addView(setupProgressLabel)
        progressCard.addView(setupProgressBar)
        root.addView(progressCard)

        root.addView(createSectionHeader("Kurulum Adımları"))

        // Adım 1: Erişilebilirlik Servisi
        val (accCard, accDot, accLabel) = createPermissionRow(
            title = "1. Erişilebilirlik Servisi",
            description = "Ekranı okur ve dokunur. (Android 13+ gri ise: Uygulama Bilgileri > Kısıtlı ayarlara izin ver)",
            buttonText = "Ayarları Aç",
            onClick = { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
        )
        accessibilityStatusDot = accDot
        accessibilityStatusLabel = accLabel
        root.addView(accCard)

        // Adım 2: Diğer Uygulamaların Üzerinde Gösterme
        val (ovlCard, ovlDot, ovlLabel) = createPermissionRow(
            title = "2. Üzerinde Gösterme (Şeffaf Mikro HUD)",
            description = "Küçük şeffaf HUD halkası, yazılı komut/AI alanı ve acil durdurma katmanı.",
            buttonText = "İzin Ver",
            onClick = {
                val intent = Intent(
                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:$packageName")
                )
                startActivity(intent)
            }
        )
        overlayStatusDot = ovlDot
        overlayStatusLabel = ovlLabel
        root.addView(ovlCard)

        // Adım 3: Ekran Yakalama & Mikrofon
        val (capCard, capDot, capLabel) = createPermissionRow(
            title = "3. Ekran Yakalama ve Mikrofon",
            description = "MediaProjection ekran okuma ve tr-TR sesli komut girişi.",
            buttonText = "Başlat",
            onClick = { requestMicrophoneAndScreenCapture() }
        )
        captureStatusDot = capDot
        captureStatusLabel = capLabel
        root.addView(capCard)

        // Adım 4: Gemini API Anahtarı
        val apiCard = createCardContainer().apply {
            orientation = LinearLayout.VERTICAL
        }

        val apiTopRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        apiStatusDot = View(this).apply {
            layoutParams = LinearLayout.LayoutParams(dp(10), dp(10)).apply { marginEnd = dp(8) }
        }

        val apiTitle = TextView(this).apply {
            text = "4. Gemini API Anahtarı"
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }

        apiStatusLabel = TextView(this).apply {
            text = "Gerekli"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            typeface = Typeface.MONOSPACE
        }

        apiTopRow.addView(apiStatusDot)
        apiTopRow.addView(apiTitle)
        apiTopRow.addView(apiStatusLabel)

        val apiHint = TextView(this).apply {
            text = "AI Sohbet, ekran kontrolü ve Gemini 3.8 Flash Lite TTS için cihazda şifreli saklanır."
            setTextColor(Color.parseColor("#A1A1AA"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setPadding(0, dp(6), 0, dp(10))
        }

        apiKeyInput = EditText(this).apply {
            hint = "AIzaSy..."
            setHintTextColor(Color.parseColor("#52525B"))
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            typeface = Typeface.MONOSPACE
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            setPadding(dp(12), dp(10), dp(12), dp(10))
            background = GradientDrawable().apply {
                setColor(Color.BLACK)
                cornerRadius = dp(6).toFloat()
                setStroke(dp(1), Color.parseColor("#3F3F46"))
            }
        }

        val saveApiButton = Button(this).apply {
            text = "Anahtarı Şifreli Kaydet"
            isAllCaps = false
            setTextColor(Color.BLACK)
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            background = GradientDrawable().apply {
                setColor(Color.WHITE)
                cornerRadius = dp(6).toFloat()
            }
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(10) }
            setOnClickListener {
                val key = apiKeyInput.text?.toString()?.trim().orEmpty()
                if (key.isEmpty()) {
                    GeminiAgentClient.clearApiKey(this@MainActivity)
                    showFeedback("API anahtarı temizlendi.")
                } else {
                    GeminiAgentClient.saveApiKey(this@MainActivity, key)
                    showFeedback("API anahtarı kaydedildi. Artık AI Sohbet sekmesini hemen kullanabilirsiniz.")
                }
                refreshSetupStatus()
            }
        }

        apiCard.addView(apiTopRow)
        apiCard.addView(apiHint)
        apiCard.addView(apiKeyInput)
        apiCard.addView(saveApiButton)
        root.addView(apiCard)

        // Yüzen Mikro HUD Kontrolü
        root.addView(createSectionHeader("Mikro HUD ve Ekran Kontrolü"))

        val hudCard = createCardContainer().apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val hudTextCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }

        val hudTitle = TextView(this).apply {
            text = "Jarvis HUD'ı Başlat / Kapat"
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f)
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }

        val hudDesc = TextView(this).apply {
            text = "Şeffaf küçük HUD; DUR basınca otomatik küçülür."
            setTextColor(Color.parseColor("#A1A1AA"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setPadding(0, dp(3), dp(12), 0)
        }

        hudTextCol.addView(hudTitle)
        hudTextCol.addView(hudDesc)

        hudSwitch = Switch(this).apply {
            setOnCheckedChangeListener { _, isChecked ->
                if (updatingSwitchProgrammatically) return@setOnCheckedChangeListener
                toggleFloatingHud(isChecked)
            }
        }

        hudCard.addView(hudTextCol)
        hudCard.addView(hudSwitch)
        root.addView(hudCard)

        // Yazılı Ekran Kontrol Görevi Kartı
        val commandCard = createCardContainer().apply {
            orientation = LinearLayout.VERTICAL
        }

        val cmdTitle = TextView(this).apply {
            text = "Ekran Kontrol Komutu Gönder"
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }

        val cmdHint = TextView(this).apply {
            text = "Telefona yazılı olarak otonom görev verin (normal sohbet için üstteki AI Sohbet sekmesini kullanın)."
            setTextColor(Color.parseColor("#A1A1AA"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setPadding(0, dp(4), 0, dp(10))
        }

        textCommandInput = EditText(this).apply {
            hint = "Örn: WhatsApp'ı aç ve Ahmet'e yoldayım yaz"
            setHintTextColor(Color.parseColor("#52525B"))
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
            setPadding(dp(12), dp(10), dp(12), dp(10))
            background = GradientDrawable().apply {
                setColor(Color.BLACK)
                cornerRadius = dp(6).toFloat()
                setStroke(dp(1), Color.parseColor("#3F3F46"))
            }
        }

        val runTextCommandBtn = Button(this).apply {
            text = "Ekran Görevini Çalıştır"
            isAllCaps = false
            setTextColor(Color.BLACK)
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            background = GradientDrawable().apply {
                setColor(Color.WHITE)
                cornerRadius = dp(6).toFloat()
            }
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(10) }
            setOnClickListener { sendWrittenCommandFromMain() }
        }

        commandCard.addView(cmdTitle)
        commandCard.addView(cmdHint)
        commandCard.addView(textCommandInput)
        commandCard.addView(runTextCommandBtn)
        root.addView(commandCard)

        feedbackLabel = TextView(this).apply {
            text = ""
            setTextColor(Color.parseColor("#D4D4D8"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setPadding(dp(4), dp(10), dp(4), 0)
        }
        root.addView(feedbackLabel)

        scrollView.addView(root)
        return scrollView
    }

    private fun sendWrittenCommandFromMain() {
        val cmd = textCommandInput.text?.toString()?.trim().orEmpty()
        if (cmd.isEmpty()) {
            showFeedback("Lütfen bir komut yazın.")
            return
        }
        if (!FloatingHudService.isRunning()) {
            if (!canStartFloatingHud()) return
            val intent = Intent(this, FloatingHudService::class.java).apply {
                putExtra(FloatingHudService.EXTRA_PENDING_COMMAND, cmd)
            }
            ContextCompat.startForegroundService(this, intent)
            textCommandInput.setText("")
            resetSwitchState(true)
            moveTaskToBack(true)
            return
        }
        textCommandInput.setText("")
        moveTaskToBack(true)
        FloatingHudService.submitTextCommand(cmd)
    }

    private fun createSectionHeader(label: String): TextView {
        return TextView(this).apply {
            text = label
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            setPadding(0, dp(14), 0, dp(8))
        }
    }

    private fun createCardContainer(): LinearLayout {
        return LinearLayout(this).apply {
            setPadding(dp(15), dp(13), dp(15), dp(13))
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#0D0D0F"))
                cornerRadius = dp(8).toFloat()
                setStroke(dp(1), Color.parseColor("#27272A"))
            }
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(10) }
        }
    }

    private fun createPermissionRow(
        title: String,
        description: String,
        buttonText: String,
        onClick: () -> Unit
    ): Triple<LinearLayout, View, TextView> {
        val card = createCardContainer().apply {
            orientation = LinearLayout.VERTICAL
        }

        val topRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val dot = View(this).apply {
            layoutParams = LinearLayout.LayoutParams(dp(10), dp(10)).apply {
                marginEnd = dp(8)
            }
        }

        val titleView = TextView(this).apply {
            text = title
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }

        val statusView = TextView(this).apply {
            text = "Gerekli"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            typeface = Typeface.MONOSPACE
        }

        topRow.addView(dot)
        topRow.addView(titleView)
        topRow.addView(statusView)

        val bottomRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(8), 0, 0)
        }

        val descView = TextView(this).apply {
            text = description
            setTextColor(Color.parseColor("#A1A1AA"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = dp(12)
            }
        }

        val actionButton = Button(this).apply {
            text = buttonText
            isAllCaps = false
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setPadding(dp(14), dp(8), dp(14), dp(8))
            minHeight = 0
            minimumHeight = 0
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#18181B"))
                cornerRadius = dp(6).toFloat()
                setStroke(dp(1), Color.parseColor("#52525B"))
            }
            setOnClickListener { onClick() }
        }

        bottomRow.addView(descView)
        bottomRow.addView(actionButton)

        card.addView(topRow)
        card.addView(bottomRow)

        return Triple(card, dot, statusView)
    }

    private fun refreshSetupStatus() {
        val accActive = JarvisAccessibilityService.isRunning()
        val overlayActive = Settings.canDrawOverlays(this)
        val captureActive = hasMicrophonePermission() && ScreenCaptureService.isReady()
        val apiActive = GeminiAgentClient.loadApiKey(this).isNotEmpty()

        bindIndicator(accessibilityStatusDot, accessibilityStatusLabel, accActive)
        bindIndicator(overlayStatusDot, overlayStatusLabel, overlayActive)
        bindIndicator(captureStatusDot, captureStatusLabel, captureActive)
        bindIndicator(apiStatusDot, apiStatusLabel, apiActive)

        val completedSteps = listOf(accActive, overlayActive, captureActive, apiActive).count { it }
        setupProgressBar.progress = completedSteps
        setupProgressLabel.text = if (completedSteps == 4) {
            "Kurulum Tamamlandı (4 / 4) · Hazır"
        } else {
            "Kurulum Durumu: $completedSteps / 4"
        }

        updatingSwitchProgrammatically = true
        hudSwitch.isChecked = FloatingHudService.isRunning()
        updatingSwitchProgrammatically = false
    }

    private fun bindIndicator(dot: View, label: TextView, active: Boolean) {
        val color = if (active) Color.parseColor("#16A34A") else Color.parseColor("#DC2626")
        dot.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(color)
        }
        label.text = if (active) "Aktif" else "Gerekli"
        label.setTextColor(color)
    }

    private fun requestMicrophoneAndScreenCapture() {
        val permissionsToAsk = mutableListOf<String>()
        if (!hasMicrophonePermission()) {
            permissionsToAsk.add(Manifest.permission.RECORD_AUDIO)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            permissionsToAsk.add(Manifest.permission.POST_NOTIFICATIONS)
        }

        if (permissionsToAsk.isNotEmpty()) {
            runtimePermissionLauncher.launch(permissionsToAsk.toTypedArray())
        } else {
            requestScreenCaptureConsent()
        }
    }

    private fun requestScreenCaptureConsent() {
        val manager = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        screenCaptureLauncher.launch(manager.createScreenCaptureIntent())
    }

    private fun canStartFloatingHud(): Boolean {
        if (!Settings.canDrawOverlays(this)) {
            showFeedback("Önce 2. adımdaki Üzerinde Gösterme iznini verin.")
            resetSwitchState(false)
            return false
        }
        if (!JarvisAccessibilityService.isRunning()) {
            showFeedback("Önce 1. adımdaki Erişilebilirlik Servisini etkinleştirin.")
            resetSwitchState(false)
            return false
        }
        if (!ScreenCaptureService.isReady() || !hasMicrophonePermission()) {
            showFeedback("Önce 3. adımdaki Ekran Yakalama ve Mikrofon iznini başlatın.")
            resetSwitchState(false)
            return false
        }
        if (GeminiAgentClient.loadApiKey(this).isEmpty()) {
            showFeedback("Önce 4. adımda Gemini API anahtarınızı kaydedin.")
            resetSwitchState(false)
            return false
        }
        return true
    }

    private fun toggleFloatingHud(enable: Boolean) {
        if (enable) {
            if (!canStartFloatingHud()) return
            val intent = Intent(this, FloatingHudService::class.java)
            ContextCompat.startForegroundService(this, intent)
            showFeedback("Şeffaf mikro HUD başlatıldı. 'Yaz' butonuyla hem ekran görevi hem de normal AI sorusu sorabilirsiniz.")
        } else {
            stopService(Intent(this, FloatingHudService::class.java))
            showFeedback("Jarvis HUD kapatıldı.")
        }
    }

    private fun resetSwitchState(checked: Boolean) {
        updatingSwitchProgrammatically = true
        hudSwitch.isChecked = checked
        updatingSwitchProgrammatically = false
    }

    private fun hasMicrophonePermission(): Boolean {
        return ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
    }

    private fun showFeedback(message: String) {
        feedbackLabel.text = message
    }

    private fun dp(value: Int): Int {
        return TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            value.toFloat(),
            resources.displayMetrics
        ).toInt()
    }
}
