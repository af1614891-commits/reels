package com.ahmed.reelscutterstudio

import android.Manifest
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.*
import android.graphics.drawable.GradientDrawable
import android.media.*
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.util.TypedValue
import android.view.Gravity
import android.view.Surface
import android.view.View
import android.view.ViewGroup
import android.widget.*
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import kotlinx.coroutines.*
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.File
import java.io.FileInputStream
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL
import java.nio.ByteBuffer
import java.util.Locale
import kotlin.math.*

class MainActivity : AppCompatActivity() {

    companion object {
        const val APP_VERSION = "16.1.0"
        const val PREFS_NAME = "reels_cutter_prefs_v16"
        const val KEY_API = "gemini_api_key"
        const val KEY_LAST_MODEL = "gemini_last_working_model"
        const val KEY_TRANSCRIPT = "saved_transcript"

        // Ordered priority list of Gemini models for automatic failover
        val DEFAULT_GEMINI_MODELS = listOf(
            "gemini-3.8-flash",
            "gemini-3.5-flash",
            "gemini-3.0-flash",
            "gemini-2.5-flash",
            "gemini-2.5-flash-lite",
            "gemini-3.8-pro",
            "gemini-2.5-pro"
        )
    }

    data class WordToken(
        val text: String,
        val startSec: Double,
        val endSec: Double,
        val isQuran: Boolean = false
    )

    data class VisualCue(
        val startSec: Double,
        val endSec: Double,
        val iconType: String,
        val label: String
    )

    data class ReelClip(
        val id: String,
        val title: String,
        val startSec: Double,
        val endSec: Double,
        val hookText: String,
        val visualCues: List<VisualCue>,
        val words: List<WordToken>
    )

    private val scope = CoroutineScope(Dispatchers.Main + SupervisorJob())
    private var selectedVideoUri: Uri? = null
    private var videoDurationSec: Double = 0.0

    private lateinit var btnPickVideo: Button
    private lateinit var etApiKey: EditText
    private lateinit var tvKeyStatus: TextView
    private lateinit var dotViews: List<View>
    private lateinit var etTranscript: EditText
    private lateinit var btnExtract: Button
    private lateinit var tvStatusBox: TextView
    private lateinit var clipsContainer: LinearLayout
    private lateinit var progressBar: ProgressBar

    private val pickVideoLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            try {
                contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            } catch (_: Exception) {
            }
            selectedVideoUri = uri
            updateVideoButtonLabel(uri)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requestStoragePermissionsIfNeeded()
        buildUi()
        restoreSavedState()
    }

    override fun onDestroy() {
        super.onDestroy()
        scope.cancel()
    }

    private fun requestStoragePermissionsIfNeeded() {
        val perms = mutableListOf<String>()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.READ_MEDIA_VIDEO)
                != PackageManager.PERMISSION_GRANTED
            ) {
                perms.add(Manifest.permission.READ_MEDIA_VIDEO)
            }
        } else {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.READ_EXTERNAL_STORAGE)
                != PackageManager.PERMISSION_GRANTED
            ) {
                perms.add(Manifest.permission.READ_EXTERNAL_STORAGE)
            }
        }
        if (perms.isNotEmpty()) {
            requestPermissions(perms.toTypedArray(), 101)
        }
    }

    private fun buildUi() {
        val rootScroll = ScrollView(this).apply {
            setBackgroundColor(Color.parseColor("#0D131F"))
            isFillViewport = true
        }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(18), dp(16), dp(28))
            layoutDirection = View.LAYOUT_DIRECTION_RTL
        }

        // Header Row
        val headerRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(16) }
        }

        val titleCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }

        val tvAppTitle = TextView(this).apply {
            text = "Reels Cutter Studio"
            setTextColor(Color.parseColor("#F8FAFC"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 22f)
            setTypeface(Typeface.DEFAULT_BOLD)
            gravity = Gravity.START
        }

        val tvSubTitle = TextView(this).apply {
            text = "إصدار $APP_VERSION الاحترافي الخفيف • تبديل تلقائي بين إصدارات Gemini • 1080×1920"
            setTextColor(Color.parseColor("#94A3B8"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            gravity = Gravity.START
        }

        titleCol.addView(tvAppTitle)
        titleCol.addView(tvSubTitle)

        val btnCheckModels = Button(this).apply {
            text = "فحص النماذج"
            setTextColor(Color.parseColor("#38BDF8"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setTypeface(Typeface.DEFAULT_BOLD)
            background = roundedBox("#151E2E", "#26334D", 14)
            setPadding(dp(14), dp(8), dp(14), dp(8))
            setOnClickListener { testAvailableModels() }
        }

        headerRow.addView(titleCol)
        headerRow.addView(btnCheckModels)
        root.addView(headerRow)

        // Main Card
        val mainCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = roundedBox("#151E2E", "#26334D", 20)
            setPadding(dp(16), dp(16), dp(16), dp(16))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(14) }
        }

        btnPickVideo = Button(this).apply {
            text = "اختيار الفيديو من الهاتف"
            setTextColor(Color.parseColor("#08101C"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            setTypeface(Typeface.DEFAULT_BOLD)
            background = roundedBox("#38BDF8", null, 14)
            setPadding(dp(14), dp(14), dp(14), dp(14))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(16) }
            setOnClickListener {
                pickVideoLauncher.launch(arrayOf("video/*"))
            }
        }
        mainCard.addView(btnPickVideo)

        val tvApiLabel = TextView(this).apply {
            text = "مفتاح Gemini API (تبديل تلقائي ذكي بين جميع الإصدارات)"
            setTextColor(Color.parseColor("#CBD5E1"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(6) }
        }
        mainCard.addView(tvApiLabel)

        etApiKey = EditText(this).apply {
            hint = "الصق مفتاح AIza... هنا"
            setHintTextColor(Color.parseColor("#64748B"))
            setTextColor(Color.parseColor("#F8FAFC"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            typeface = Typeface.MONOSPACE
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
            background = roundedBox("#101724", "#26334D", 12)
            setPadding(dp(12), dp(12), dp(12), dp(12))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(8) }
        }
        mainCard.addView(etApiKey)

        // Status indicator row
        val statusRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(14) }
        }

        tvKeyStatus = TextView(this).apply {
            text = "أدخل مفتاح API للبدء"
            setTextColor(Color.parseColor("#94A3B8"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        statusRow.addView(tvKeyStatus)

        val dotsList = mutableListOf<View>()
        for (i in 0 until 4) {
            val dot = View(this).apply {
                background = roundedBox("#334155", null, 50)
                layoutParams = LinearLayout.LayoutParams(dp(8), dp(8)).apply {
                    marginStart = dp(6)
                }
            }
            dotsList.add(dot)
            statusRow.addView(dot)
        }
        dotViews = dotsList
        mainCard.addView(statusRow)

        etApiKey.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                val key = s?.toString()?.trim() ?: ""
                getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    .edit().putString(KEY_API, key).apply()
                updateKeyIndicator(key)
            }
        })

        val tvTranscriptLabel = TextView(this).apply {
            text = "نص تفريغ أو نقاط الفيديو (ضع الآيات بين «...» أو {...})"
            setTextColor(Color.parseColor("#CBD5E1"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(6) }
        }
        mainCard.addView(tvTranscriptLabel)

        etTranscript = EditText(this).apply {
            hint = "[00:15] اكتب أو الصق نص الفيديو بالتوقيتات هنا..."
            setHintTextColor(Color.parseColor("#64748B"))
            setTextColor(Color.parseColor("#F8FAFC"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            minLines = 5
            maxLines = 9
            gravity = Gravity.TOP or Gravity.START
            background = roundedBox("#101724", "#26334D", 12)
            setPadding(dp(12), dp(12), dp(12), dp(12))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(14) }
        }
        etTranscript.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    .edit().putString(KEY_TRANSCRIPT, s?.toString() ?: "").apply()
            }
        })
        mainCard.addView(etTranscript)

        btnExtract = Button(this).apply {
            text = "استخراج الفيديوهات عبر Gemini (تبديل تلقائي)"
            setTextColor(Color.parseColor("#0D131F"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15.5f)
            setTypeface(Typeface.DEFAULT_BOLD)
            background = roundedBox("#F59E0B", null, 14)
            setPadding(dp(14), dp(14), dp(14), dp(14))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
            setOnClickListener { startExtraction() }
        }
        mainCard.addView(btnExtract)
        root.addView(mainCard)

        // Progress + Status Card
        val statusCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = roundedBox("#151E2E", "#26334D", 18)
            setPadding(dp(14), dp(14), dp(14), dp(14))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(14) }
        }

        progressBar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            isIndeterminate = false
            max = 100
            progress = 0
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(6)
            ).apply { bottomMargin = dp(8) }
        }
        statusCard.addView(progressBar)

        tvStatusBox = TextView(this).apply {
            text = "جاهز: يدعم التبديل التلقائي بين إصدارات Gemini (3.8 / 3.5 / 3.0 / 2.5) في حال الانشغال أو التحديث."
            setTextColor(Color.parseColor("#CBD5E1"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
            setLineSpacing(dp(3).toFloat(), 1f)
        }
        statusCard.addView(tvStatusBox)
        root.addView(statusCard)

        // Extracted Clips Container
        clipsContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }
        root.addView(clipsContainer)

        rootScroll.addView(root)
        setContentView(rootScroll)
    }

    private fun restoreSavedState() {
        val prefs = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val savedKey = prefs.getString(KEY_API, "") ?: ""
        val savedText = prefs.getString(KEY_TRANSCRIPT, "") ?: ""
        if (savedKey.isNotEmpty()) {
            etApiKey.setText(savedKey)
            updateKeyIndicator(savedKey)
        }
        if (savedText.isNotEmpty()) {
            etTranscript.setText(savedText)
        }
    }

    private fun updateKeyIndicator(key: String) {
        if (key.length >= 20) {
            tvKeyStatus.text = "تم حفظ المفتاح • التبديل التلقائي بين النماذج مفعّل"
            tvKeyStatus.setTextColor(Color.parseColor("#10B981"))
            dotViews.forEach { it.background = roundedBox("#F59E0B", null, 50) }
        } else {
            tvKeyStatus.text = "أدخل مفتاح Gemini API الصحيح"
            tvKeyStatus.setTextColor(Color.parseColor("#94A3B8"))
            dotViews.forEach { it.background = roundedBox("#334155", null, 50) }
        }
    }

    private fun updateVideoButtonLabel(uri: Uri) {
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(this, uri)
            val durMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            videoDurationSec = durMs / 1000.0
            val mins = (durMs / 1000) / 60
            val secs = (durMs / 1000) % 60
            btnPickVideo.text = String.format(Locale.US, "تغيير الفيديو (%02d:%02d)", mins, secs)
        } catch (e: Exception) {
            btnPickVideo.text = "تم اختيار الفيديو ✓"
        } finally {
            try { retriever.release() } catch (_: Exception) {}
        }
    }

    private fun testAvailableModels() {
        val apiKey = etApiKey.text.toString().trim()
        if (apiKey.length < 15) {
            tvStatusBox.text = "⚠️ أدخل مفتاح Gemini API أولاً لفحص النماذج المتاحة."
            return
        }
        scope.launch {
            tvStatusBox.text = "🔍 جاري الاستعلام من سيرفر جوجل عن النماذج النشطة لمفتاحك..."
            val discovered = withContext(Dispatchers.IO) { fetchAvailableModelsFromApi(apiKey) }
            if (discovered.isEmpty()) {
                tvStatusBox.text = "⚠️ تعذر جلب القائمة المباشرة، سيتم استخدام القائمة الاحتياطية الذكية:\n${DEFAULT_GEMINI_MODELS.joinToString(" ← ")}"
            } else {
                tvStatusBox.text = "✅ النماذج النشطة المتاحة لمفتاحك الآن (${discovered.size}):\n${discovered.take(8).joinToString(" • ")}"
            }
        }
    }

    private fun startExtraction() {
        val apiKey = etApiKey.text.toString().trim()
        val transcript = etTranscript.text.toString().trim()

        if (apiKey.length < 15) {
            tvStatusBox.text = "⚠️ يرجى إدخال مفتاح Gemini API أولاً."
            return
        }
        if (transcript.length < 10) {
            tvStatusBox.text = "⚠️ يرجى إدخال نص أو تفريغ الفيديو أولاً."
            return
        }

        btnExtract.isEnabled = false
        progressBar.visibility = View.VISIBLE
        progressBar.isIndeterminate = true
        clipsContainer.removeAllViews()

        scope.launch {
            try {
                val clips = withContext(Dispatchers.IO) {
                    extractClipsWithSmartFailover(apiKey, transcript) { statusMsg ->
                        runOnUiThread { tvStatusBox.text = statusMsg }
                    }
                }
                progressBar.isIndeterminate = false
                progressBar.progress = 100
                tvStatusBox.text = "✅ تم استخراج ${clips.size} مقاطع احترافية مكتملة المعنى! اختر أي مقطع للرندر."
                renderClipsList(clips)
            } catch (e: Exception) {
                progressBar.visibility = View.GONE
                tvStatusBox.text = "❌ تعذر الاستخراج بعد تجربة جميع النماذج:\n${e.message}"
            } finally {
                btnExtract.isEnabled = true
            }
        }
    }

    private fun fetchAvailableModelsFromApi(apiKey: String): List<String> {
        return try {
            val url = URL("https://generativelanguage.googleapis.com/v1beta/models?key=$apiKey")
            val conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 10000
                readTimeout = 10000
            }
            if (conn.responseCode != 200) return emptyList()
            val body = conn.inputStream.bufferedReader().use { it.readText() }
            val modelsArr = JSONObject(body).optJSONArray("models") ?: return emptyList()
            val found = mutableListOf<String>()
            for (i in 0 until modelsArr.length()) {
                val m = modelsArr.getJSONObject(i)
                val rawName = m.optString("name", "").removePrefix("models/")
                val methods = m.optJSONArray("supportedGenerationMethods")?.toString() ?: ""
                if (rawName.startsWith("gemini-") &&
                    methods.contains("generateContent") &&
                    !rawName.contains("embedding") &&
                    !rawName.contains("vision") &&
                    !rawName.contains("tts") &&
                    !rawName.contains("image")
                ) {
                    found.add(rawName)
                }
            }
            found.sortedWith(
                compareByDescending<String> { it.contains("flash") }
                    .thenByDescending { it }
            )
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun extractClipsWithSmartFailover(
        apiKey: String,
        transcript: String,
        onProgress: (String) -> Unit
    ): List<ReelClip> {
        val prefs = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val lastWorking = prefs.getString(KEY_LAST_MODEL, null)

        onProgress("🔄 جاري تجهيز قائمة نماذج Gemini المتاحة...")
        val discovered = fetchAvailableModelsFromApi(apiKey)

        val candidateQueue = LinkedHashSet<String>()
        if (!lastWorking.isNullOrBlank()) candidateQueue.add(lastWorking)
        candidateQueue.addAll(DEFAULT_GEMINI_MODELS)
        candidateQueue.addAll(discovered)

        val prompt = buildGeminiPrompt(transcript)
        val errorsLog = StringBuilder()

        for ((index, modelName) in candidateQueue.withIndex()) {
            onProgress("🤖 محاولة (${index + 1}/${candidateQueue.size}) عبر النموذج: $modelName ...")
            try {
                val rawJsonText = callGeminiGenerateContent(apiKey, modelName, prompt)
                val parsedClips = parseClipsFromGeminiResponse(rawJsonText)
                if (parsedClips.isNotEmpty()) {
                    prefs.edit().putString(KEY_LAST_MODEL, modelName).apply()
                    onProgress("✅ نجح الاستخراج عبر $modelName (${parsedClips.size} مقاطع)")
                    return parsedClips
                } else {
                    errorsLog.append("• $modelName: استجابة فارغة\n")
                }
            } catch (ex: ModelFallbackException) {
                errorsLog.append("• $modelName: ${ex.shortReason}\n")
                onProgress("⚠️ $modelName (${ex.shortReason}) ← جاري التبديل للنموذج التالي تلقائياً...")
                try { Thread.sleep(350) } catch (_: InterruptedException) {}
            } catch (ex: Exception) {
                errorsLog.append("• $modelName: ${ex.message}\n")
                onProgress("⚠️ خطأ في $modelName ← جاري الانتقال للبديل...")
            }
        }

        throw RuntimeException("تمت تجربة ${candidateQueue.size} نموذج:\n$errorsLog")
    }

    class ModelFallbackException(val code: Int, val shortReason: String) : Exception(shortReason)

    private fun callGeminiGenerateContent(apiKey: String, model: String, prompt: String): String {
        val endpoint = "https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent?key=$apiKey"
        val url = URL(endpoint)
        val conn = (url.openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            setRequestProperty("Content-Type", "application/json; charset=UTF-8")
            connectTimeout = 20000
            readTimeout = 45000
            doOutput = true
        }

        val payload = JSONObject().apply {
            put("contents", JSONArray().apply {
                put(JSONObject().apply {
                    put("parts", JSONArray().apply {
                        put(JSONObject().apply { put("text", prompt) })
                    })
                })
            })
            put("generationConfig", JSONObject().apply {
                put("temperature", 0.35)
                put("responseMimeType", "application/json")
            })
        }

        OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use { writer ->
            writer.write(payload.toString())
        }

        val code = conn.responseCode
        if (code != 200) {
            val errStream = conn.errorStream ?: conn.inputStream
            val errBody = errStream?.bufferedReader()?.use { it.readText() } ?: ""
            val reason = when (code) {
                404 -> "غير متاح 404"
                429 -> "مشغول / حد الطلبات 429"
                500, 502, 503, 504 -> "ضغط سيرفر $code"
                400 -> if (errBody.contains("API_KEY_INVALID")) "مفتاح غير صحيح" else "طلب 400"
                else -> "خطأ HTTP $code"
            }
            if (code == 400 && errBody.contains("API_KEY_INVALID")) {
                throw RuntimeException("مفتاح Gemini API غير صالح، تأكد من نسخه بشكل صحيح.")
            }
            throw ModelFallbackException(code, reason)
        }

        val responseText = BufferedReader(InputStreamReader(conn.inputStream, Charsets.UTF_8)).use {
            it.readText()
        }
        val rootObj = JSONObject(responseText)
        val candidates = rootObj.optJSONArray("candidates")
            ?: throw ModelFallbackException(500, "بدون مرشحين")
        if (candidates.length() == 0) throw ModelFallbackException(500, "استجابة فارغة")

        val parts = candidates.getJSONObject(0)
            .getJSONObject("content")
            .getJSONArray("parts")
        return parts.getJSONObject(0).getString("text")
    }

    private fun buildGeminiPrompt(transcript: String): String {
        val durHint = if (videoDurationSec > 1.0) {
            "مدة الفيديو الكلية هي ${String.format(Locale.US, "%.1f", videoDurationSec)} ثانية."
        } else ""

        return """
أنت مخرج مونتاج ريلز احترافي. حلل التفريغ التالي واستخرج أفضل 3 إلى 5 مقاطع قصيرة (Reels) ذات معنى مكتمل وبداية قوية وخاتمة مؤثرة (مدة كل مقطع بين 20 و 60 ثانية).
$durHint

التعليمات الصارمة للإخراج (JSON فقط):
1. أعد كائن JSON يحتوي على مصفوفة باسم "clips".
2. كل عنصر في "clips" يحتوي على:
   - "id": مثل "C01", "C02"
   - "title": عنوان عربي جذاب ومختصر للمقطع
   - "startSec": وقت البداية بالثواني (رقم عشري)
   - "endSec": وقت النهاية بالثواني (رقم عشري)
   - "hookText": جملة افتتاحية قصيرة (3 إلى 5 كلمات)
   - "visualCues": مصفوفة لمشاهد الإنفوجرافيك المرسومة (أسلوب النور الهادي) عندما يبدأ الشرح وتصغير كادر المتحدث:
       [{"startSec": ..., "endSec": ..., "iconType": "heart|shield|path|scale|light|book|time", "label": "عنوان قصير"}]
   - "words": تقسيم الكلمات المنطوقة داخل المقطع مع توقيت كل كلمة بالثواني:
       [{"text": "الكلمة", "startSec": ..., "endSec": ..., "isQuran": true/false}]
     (اجعل isQuran = true للآيات القرآنية الموضوعة بين «...» أو {...}).

نص التفريغ:
$transcript
        """.trimIndent()
    }

    private fun parseClipsFromGeminiResponse(rawText: String): List<ReelClip> {
        var cleaned = rawText.trim()
        if (cleaned.startsWith("```")) {
            cleaned = cleaned.removePrefix("```json").removePrefix("```").removeSuffix("```").trim()
        }
        val obj = JSONObject(cleaned)
        val arr = obj.optJSONArray("clips") ?: return emptyList()
        val result = mutableListOf<ReelClip>()

        for (i in 0 until arr.length()) {
            val c = arr.getJSONObject(i)
            val id = c.optString("id", "C0${i + 1}")
            val title = c.optString("title", "مقطع ${i + 1}")
            val startSec = c.optDouble("startSec", 0.0)
            var endSec = c.optDouble("endSec", startSec + 30.0)
            if (endSec <= startSec) endSec = startSec + 25.0
            val hook = c.optString("hookText", title)

            val cues = mutableListOf<VisualCue>()
            val cuesArr = c.optJSONArray("visualCues")
            if (cuesArr != null) {
                for (j in 0 until cuesArr.length()) {
                    val vc = cuesArr.getJSONObject(j)
                    cues.add(
                        VisualCue(
                            startSec = vc.optDouble("startSec", startSec + 4.0),
                            endSec = vc.optDouble("endSec", endSec - 3.0),
                            iconType = vc.optString("iconType", "light"),
                            label = vc.optString("label", "")
                        )
                    )
                }
            }

            val words = mutableListOf<WordToken>()
            val wordsArr = c.optJSONArray("words")
            if (wordsArr != null && wordsArr.length() > 0) {
                for (k in 0 until wordsArr.length()) {
                    val w = wordsArr.getJSONObject(k)
                    words.add(
                        WordToken(
                            text = w.optString("text", ""),
                            startSec = w.optDouble("startSec", startSec),
                            endSec = w.optDouble("endSec", startSec + 0.4),
                            isQuran = w.optBoolean("isQuran", false)
                        )
                    )
                }
            } else {
                val fallbackTokens = hook.split(" ").filter { it.isNotBlank() }
                val step = (endSec - startSec) / max(1, fallbackTokens.size)
                fallbackTokens.forEachIndexed { idx, tk ->
                    words.add(
                        WordToken(
                            text = tk,
                            startSec = startSec + idx * step,
                            endSec = startSec + (idx + 1) * step,
                            isQuran = false
                        )
                    )
                }
            }

            result.add(ReelClip(id, title, startSec, endSec, hook, cues, words))
        }
        return result
    }

    private fun renderClipsList(clips: List<ReelClip>) {
        clipsContainer.removeAllViews()
        for (clip in clips) {
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                background = roundedBox("#151E2E", "#26334D", 16)
                setPadding(dp(14), dp(14), dp(14), dp(14))
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = dp(12) }
            }

            val tvTitle = TextView(this).apply {
                text = "${clip.id} • ${clip.title}"
                setTextColor(Color.parseColor("#38BDF8"))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
                setTypeface(Typeface.DEFAULT_BOLD)
            }

            val dur = clip.endSec - clip.startSec
            val tvMeta = TextView(this).apply {
                text = String.format(
                    Locale.US,
                    "التوقيت: %.1f ث ← %.1f ث (المدة: %.1f ث) • مشاهد إنفوجرافيك: %d",
                    clip.startSec, clip.endSec, dur, clip.visualCues.size
                )
                setTextColor(Color.parseColor("#94A3B8"))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = dp(4); bottomMargin = dp(10) }
            }

            val btnRender = Button(this).apply {
                text = "رندر 1080×1920 وحفظ في المعرض"
                setTextColor(Color.parseColor("#0D131F"))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                setTypeface(Typeface.DEFAULT_BOLD)
                background = roundedBox("#10B981", null, 12)
                setPadding(dp(12), dp(10), dp(12), dp(10))
                setOnClickListener {
                    renderSingleClip(clip, this)
                }
            }

            card.addView(tvTitle)
            card.addView(tvMeta)
            card.addView(btnRender)
            clipsContainer.addView(card)
        }
    }

    private fun renderSingleClip(clip: ReelClip, button: Button) {
        val uri = selectedVideoUri
        if (uri == null) {
            tvStatusBox.text = "⚠️ اختر ملف الفيديو من الهاتف أولاً قبل الرندر."
            return
        }

        button.isEnabled = false
        button.text = "جاري الرندر 1080×1920..."
        progressBar.visibility = View.VISIBLE
        progressBar.isIndeterminate = false
        progressBar.progress = 0

        scope.launch {
            try {
                val savedName = withContext(Dispatchers.IO) {
                    renderReelToGallery(uri, clip) { pct ->
                        runOnUiThread {
                            progressBar.progress = pct
                            tvStatusBox.text = "🎬 جاري رندر ${clip.id} (${clip.title}): $pct%"
                        }
                    }
                }
                button.text = "تم الحفظ في المعرض ✓"
                tvStatusBox.text = "🎉 تم تصدير الفيديو بنجاح وحفظه في المعرض:\nMovies/ReelsCutterStudio/$savedName"
            } catch (e: Exception) {
                button.isEnabled = true
                button.text = "إعادة المحاولة"
                tvStatusBox.text = "❌ خطأ أثناء الرندر: ${e.message}"
            }
        }
    }

    private fun renderReelToGallery(
        sourceUri: Uri,
        clip: ReelClip,
        onProgress: (Int) -> Unit
    ): String {
        val width = 1080
        val height = 1920
        val fps = 30
        val durationSec = (clip.endSec - clip.startSec).coerceIn(3.0, 90.0)
        val totalFrames = (durationSec * fps).toInt()

        val tempOut = File(cacheDir, "render_${clip.id}_${System.currentTimeMillis()}.mp4")
        if (tempOut.exists()) tempOut.delete()

        val retriever = MediaMetadataRetriever()
        retriever.setDataSource(this, sourceUri)

        val videoFormat = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, width, height).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
            setInteger(MediaFormat.KEY_BIT_RATE, 8_000_000)
            setInteger(MediaFormat.KEY_FRAME_RATE, fps)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
        }

        val encoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
        encoder.configure(videoFormat, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        val inputSurface: Surface = encoder.createInputSurface()
        encoder.start()

        val muxer = MediaMuxer(tempOut.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        var muxerStarted = false
        val bufferInfo = MediaCodec.BufferInfo()

        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        val arabicTypeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        val quranTypeface = Typeface.create(Typeface.SERIF, Typeface.BOLD)

        var cachedFrameBitmap: Bitmap? = null
        var lastFetchedStep = -1L

        try {
            for (frameIdx in 0 until totalFrames) {
                val relSec = frameIdx.toDouble() / fps
                val absSec = clip.startSec + relSec

                val step = (absSec * 15.0).toLong()
                if (step != lastFetchedStep || cachedFrameBitmap == null) {
                    val bmp = retriever.getFrameAtTime(
                        (absSec * 1_000_000.0).toLong(),
                        MediaMetadataRetriever.OPTION_CLOSEST_SYNC
                    )
                    if (bmp != null) {
                        cachedFrameBitmap?.recycle()
                        cachedFrameBitmap = bmp
                        lastFetchedStep = step
                    }
                }

                val activeCue = clip.visualCues.firstOrNull { absSec in it.startSec..it.endSec }
                val shrinkFactor = if (activeCue != null) 0.42f else 1.0f

                val canvas = inputSurface.lockCanvas(null)
                try {
                    drawAlNoorFrame(
                        canvas = canvas,
                        width = width,
                        height = height,
                        speakerBmp = cachedFrameBitmap,
                        shrinkFactor = shrinkFactor,
                        activeCue = activeCue,
                        words = clip.words,
                        currentSec = absSec,
                        relSec = relSec,
                        paint = paint,
                        arabicTypeface = arabicTypeface,
                        quranTypeface = quranTypeface
                    )
                } finally {
                    inputSurface.unlockCanvasAndPost(canvas)
                }

                drainEncoder(encoder, muxer, bufferInfo, false) { fmt ->
                    muxer.addTrack(fmt)
                    muxer.start()
                    muxerStarted = true
                }

                if (frameIdx % 10 == 0) {
                    onProgress(((frameIdx.toFloat() / totalFrames) * 85f).toInt())
                }
            }

            encoder.signalEndOfInputStream()
            drainEncoder(encoder, muxer, bufferInfo, true) { fmt ->
                if (!muxerStarted) {
                    muxer.addTrack(fmt)
                    muxer.start()
                    muxerStarted = true
                }
            }
        } finally {
            cachedFrameBitmap?.recycle()
            try { retriever.release() } catch (_: Exception) {}
            try { encoder.stop(); encoder.release() } catch (_: Exception) {}
            try { inputSurface.release() } catch (_: Exception) {}
            try { if (muxerStarted) muxer.stop(); muxer.release() } catch (_: Exception) {}
        }

        onProgress(90)
        val finalMuxed = File(cacheDir, "final_${clip.id}_${System.currentTimeMillis()}.mp4")
        muxVideoWithOriginalAudio(sourceUri, tempOut, finalMuxed, clip)
        tempOut.delete()

        onProgress(97)
        val outputFileName = "ReelsStudio_${clip.id}_${System.currentTimeMillis()}.mp4"
        saveVideoToGallery(finalMuxed, outputFileName)
        finalMuxed.delete()
        onProgress(100)
        return outputFileName
    }

    private fun drainEncoder(
        encoder: MediaCodec,
        muxer: MediaMuxer,
        bufferInfo: MediaCodec.BufferInfo,
        endOfStream: Boolean,
        onFormatChanged: (MediaFormat) -> Unit
    ) {
        while (true) {
            val status = encoder.dequeueOutputBuffer(bufferInfo, 10_000)
            if (status == MediaCodec.INFO_TRY_AGAIN_LATER) {
                if (!endOfStream) break
            } else if (status == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                onFormatChanged(encoder.outputFormat)
            } else if (status >= 0) {
                val encodedData = encoder.getOutputBuffer(status) ?: continue
                if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0) {
                    bufferInfo.size = 0
                }
                if (bufferInfo.size != 0) {
                    encodedData.position(bufferInfo.offset)
                    encodedData.limit(bufferInfo.offset + bufferInfo.size)
                    muxer.writeSampleData(0, encodedData, bufferInfo)
                }
                encoder.releaseOutputBuffer(status, false)
                if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) break
            }
        }
    }

    private fun drawAlNoorFrame(
        canvas: Canvas,
        width: Int,
        height: Int,
        speakerBmp: Bitmap?,
        shrinkFactor: Float,
        activeCue: VisualCue?,
        words: List<WordToken>,
        currentSec: Double,
        relSec: Double,
        paint: Paint,
        arabicTypeface: Typeface,
        quranTypeface: Typeface
    ) {
        paint.shader = LinearGradient(
            0f, 0f, 0f, height.toFloat(),
            intArrayOf(
                Color.parseColor("#0B1320"),
                Color.parseColor("#111D30"),
                Color.parseColor("#0A101B")
            ),
            null,
            Shader.TileMode.CLAMP
        )
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), paint)
        paint.shader = null

        paint.shader = RadialGradient(
            width / 2f, height * 0.42f, width * 0.65f,
            Color.parseColor("#2238BDF8"),
            Color.TRANSPARENT,
            Shader.TileMode.CLAMP
        )
        canvas.drawCircle(width / 2f, height * 0.42f, width * 0.65f, paint)
        paint.shader = null

        if (speakerBmp != null) {
            val targetRect = if (shrinkFactor < 0.9f) {
                RectF(width * 0.28f, height * 0.10f, width * 0.72f, height * 0.34f)
            } else {
                RectF(56f, height * 0.14f, width - 56f, height * 0.68f)
            }

            val saveCount = canvas.save()
            val clipPath = Path().apply {
                addRoundRect(targetRect, 36f, 36f, Path.Direction.CW)
            }
            canvas.clipPath(clipPath)

            val srcRatio = speakerBmp.width.toFloat() / speakerBmp.height.toFloat()
            val dstRatio = targetRect.width() / targetRect.height()
            val drawRect = if (srcRatio > dstRatio) {
                val scaledW = targetRect.height() * srcRatio
                val dx = (scaledW - targetRect.width()) / 2f
                RectF(targetRect.left - dx, targetRect.top, targetRect.right + dx, targetRect.bottom)
            } else {
                val scaledH = targetRect.width() / srcRatio
                val dy = (scaledH - targetRect.height()) / 2f
                RectF(targetRect.left, targetRect.top - dy, targetRect.right, targetRect.bottom + dy)
            }
            canvas.drawBitmap(speakerBmp, null, drawRect, paint)
            canvas.restoreToCount(saveCount)

            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 4f
            paint.color = Color.parseColor("#5538BDF8")
            canvas.drawRoundRect(targetRect, 36f, 36f, paint)
            paint.style = Paint.Style.FILL
        }

        if (activeCue != null) {
            val infoRect = RectF(72f, height * 0.38f, width - 72f, height * 0.66f)
            paint.color = Color.parseColor("#E6162236")
            canvas.drawRoundRect(infoRect, 36f, 36f, paint)

            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 3f
            paint.color = Color.parseColor("#88F59E0B")
            canvas.drawRoundRect(infoRect, 36f, 36f, paint)
            paint.style = Paint.Style.FILL

            drawCustomVectorGraphic(canvas, infoRect, activeCue.iconType, relSec, paint)

            if (activeCue.label.isNotBlank()) {
                paint.color = Color.parseColor("#F8FAFC")
                paint.typeface = arabicTypeface
                paint.textSize = 46f
                paint.textAlign = Paint.Align.CENTER
                canvas.drawText(activeCue.label, infoRect.centerX(), infoRect.bottom - 44f, paint)
            }
        }

        drawSyncedCaptions(
            canvas = canvas,
            width = width,
            height = height,
            words = words,
            currentSec = currentSec,
            paint = paint,
            arabicTypeface = arabicTypeface,
            quranTypeface = quranTypeface
        )
    }

    private fun drawCustomVectorGraphic(
        canvas: Canvas,
        rect: RectF,
        iconType: String,
        relSec: Double,
        paint: Paint
    ) {
        val cx = rect.centerX()
        val cy = rect.centerY() - 30f
        val pulse = (1.0f + 0.05f * sin(relSec * 4.0)).toFloat()

        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 8f
        paint.strokeCap = Paint.Cap.ROUND
        paint.strokeJoin = Paint.Join.ROUND
        paint.color = Color.parseColor("#F59E0B")

        canvas.drawCircle(cx, cy, 110f * pulse, paint)
        paint.color = Color.parseColor("#38BDF8")

        when (iconType.lowercase(Locale.US)) {
            "shield" -> {
                val p = Path().apply {
                    moveTo(cx, cy - 65f)
                    lineTo(cx + 55f, cy - 40f)
                    lineTo(cx + 45f, cy + 25f)
                    quadTo(cx, cy + 70f, cx, cy + 75f)
                    quadTo(cx, cy + 70f, cx - 45f, cy + 25f)
                    lineTo(cx - 55f, cy - 40f)
                    close()
                }
                canvas.drawPath(p, paint)
            }
            "scale" -> {
                canvas.drawLine(cx, cy - 60f, cx, cy + 60f, paint)
                canvas.drawLine(cx - 65f, cy - 30f, cx + 65f, cy - 30f, paint)
                canvas.drawCircle(cx - 65f, cy + 10f, 24f, paint)
                canvas.drawCircle(cx + 65f, cy + 10f, 24f, paint)
            }
            "book" -> {
                val p = Path().apply {
                    moveTo(cx, cy - 40f)
                    quadTo(cx - 40f, cy - 55f, cx - 75f, cy - 35f)
                    lineTo(cx - 75f, cy + 45f)
                    quadTo(cx - 40f, cy + 25f, cx, cy + 45f)
                    quadTo(cx + 40f, cy + 25f, cx + 75f, cy + 45f)
                    lineTo(cx + 75f, cy - 35f)
                    quadTo(cx + 40f, cy - 55f, cx, cy - 40f)
                }
                canvas.drawPath(p, paint)
            }
            else -> {
                for (angleDeg in 0 until 360 step 45) {
                    val rad = Math.toRadians(angleDeg.toDouble())
                    val r1 = 32f
                    val r2 = 72f * pulse
                    canvas.drawLine(
                        cx + cos(rad).toFloat() * r1,
                        cy + sin(rad).toFloat() * r1,
                        cx + cos(rad).toFloat() * r2,
                        cy + sin(rad).toFloat() * r2,
                        paint
                    )
                }
                paint.style = Paint.Style.FILL
                paint.color = Color.parseColor("#F59E0B")
                canvas.drawCircle(cx, cy, 22f, paint)
            }
        }
        paint.style = Paint.Style.FILL
    }

    private fun drawSyncedCaptions(
        canvas: Canvas,
        width: Int,
        height: Int,
        words: List<WordToken>,
        currentSec: Double,
        paint: Paint,
        arabicTypeface: Typeface,
        quranTypeface: Typeface
    ) {
        if (words.isEmpty()) return

        var activeIdx = words.indexOfFirst { currentSec in it.startSec..it.endSec }
        if (activeIdx == -1) {
            activeIdx = words.indexOfLast { it.startSec <= currentSec }
        }
        if (activeIdx < 0) return

        val chunkSize = 3
        val chunkStart = (activeIdx / chunkSize) * chunkSize
        val chunkEnd = min(words.size, chunkStart + chunkSize)
        val chunk = words.subList(chunkStart, chunkEnd)

        val isQuranChunk = chunk.any { it.isQuran }
        val baseY = height * 0.77f

        if (isQuranChunk) {
            val qRect = RectF(64f, baseY - 82f, width - 64f, baseY + 68f)
            paint.color = Color.parseColor("#CC192338")
            canvas.drawRoundRect(qRect, 28f, 28f, paint)

            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 3f
            paint.color = Color.parseColor("#F59E0B")
            canvas.drawRoundRect(qRect, 28f, 28f, paint)
            paint.style = Paint.Style.FILL
        }

        paint.typeface = if (isQuranChunk) quranTypeface else arabicTypeface
        paint.textSize = if (isQuranChunk) 58f else 64f
        paint.textAlign = Paint.Align.CENTER

        val lineText = chunk.joinToString(" ") { it.text }
        val activeWord = words[activeIdx]

        paint.color = Color.parseColor("#66000000")
        canvas.drawText(lineText, width / 2f + 3f, baseY + 4f, paint)

        paint.color = if (isQuranChunk) Color.parseColor("#FDE68A") else Color.parseColor("#F8FAFC")
        canvas.drawText(lineText, width / 2f, baseY, paint)

        paint.color = if (isQuranChunk) Color.parseColor("#F59E0B") else Color.parseColor("#38BDF8")
        paint.textSize = 36f
        canvas.drawText("• ${activeWord.text} •", width / 2f, baseY + 52f, paint)
    }

    private fun muxVideoWithOriginalAudio(
        sourceUri: Uri,
        videoOnlyFile: File,
        outFile: File,
        clip: ReelClip
    ) {
        val videoExtractor = MediaExtractor().apply { setDataSource(videoOnlyFile.absolutePath) }
        val audioExtractor = MediaExtractor().apply { setDataSource(this@MainActivity, sourceUri, null) }

        val muxer = MediaMuxer(outFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)

        var vTrackIn = -1
        for (i in 0 until videoExtractor.trackCount) {
            val fmt = videoExtractor.getTrackFormat(i)
            if (fmt.getString(MediaFormat.KEY_MIME)?.startsWith("video/") == true) {
                vTrackIn = i
                break
            }
        }

        var aTrackIn = -1
        for (i in 0 until audioExtractor.trackCount) {
            val fmt = audioExtractor.getTrackFormat(i)
            if (fmt.getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true) {
                aTrackIn = i
                break
            }
        }

        val vTrackOut = if (vTrackIn >= 0) {
            videoExtractor.selectTrack(vTrackIn)
            muxer.addTrack(videoExtractor.getTrackFormat(vTrackIn))
        } else -1

        val aTrackOut = if (aTrackIn >= 0) {
            audioExtractor.selectTrack(aTrackIn)
            muxer.addTrack(audioExtractor.getTrackFormat(aTrackIn))
        } else -1

        muxer.start()

        val buf = ByteBuffer.allocate(1024 * 1024)
        val info = MediaCodec.BufferInfo()

        if (vTrackOut >= 0) {
            while (true) {
                val sampleSize = videoExtractor.readSampleData(buf, 0)
                if (sampleSize < 0) break
                info.offset = 0
                info.size = sampleSize
                info.presentationTimeUs = videoExtractor.sampleTime
                info.flags = videoExtractor.sampleFlags
                muxer.writeSampleData(vTrackOut, buf, info)
                videoExtractor.advance()
            }
        }

        if (aTrackOut >= 0) {
            val startUs = (clip.startSec * 1_000_000.0).toLong()
            val endUs = (clip.endSec * 1_000_000.0).toLong()
            audioExtractor.seekTo(startUs, MediaExtractor.SEEK_TO_CLOSEST_SYNC)
            while (true) {
                val sampleTime = audioExtractor.sampleTime
                if (sampleTime < 0 || sampleTime > endUs) break
                val sampleSize = audioExtractor.readSampleData(buf, 0)
                if (sampleSize < 0) break
                if (sampleTime >= startUs) {
                    info.offset = 0
                    info.size = sampleSize
                    info.presentationTimeUs = sampleTime - startUs
                    info.flags = audioExtractor.sampleFlags
                    muxer.writeSampleData(aTrackOut, buf, info)
                }
                audioExtractor.advance()
            }
        }

        try { muxer.stop(); muxer.release() } catch (_: Exception) {}
        try { videoExtractor.release() } catch (_: Exception) {}
        try { audioExtractor.release() } catch (_: Exception) {}
    }

    private fun saveVideoToGallery(sourceFile: File, displayName: String) {
        val values = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, displayName)
            put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(MediaStore.Video.Media.RELATIVE_PATH, Environment.DIRECTORY_MOVIES + "/ReelsCutterStudio")
                put(MediaStore.Video.Media.IS_PENDING, 1)
            }
        }

        val resolver = contentResolver
        val uri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
            ?: throw RuntimeException("تعذر إنشاء ملف في معرض الفيديو.")

        resolver.openOutputStream(uri)?.use { out ->
            FileInputStream(sourceFile).use { input ->
                input.copyTo(out)
            }
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            values.clear()
            values.put(MediaStore.Video.Media.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
        }
    }

    private fun roundedBox(fillHex: String, strokeHex: String?, radiusDp: Int): GradientDrawable {
        return GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(radiusDp).toFloat()
            setColor(Color.parseColor(fillHex))
            if (strokeHex != null) {
                setStroke(dp(1), Color.parseColor(strokeHex))
            }
        }
    }

    private fun dp(value: Int): Int {
        return TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            value.toFloat(),
            resources.displayMetrics
        ).toInt()
    }
}
