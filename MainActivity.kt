package com.ahmed.reelscutterstudio

import android.content.Intent
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            ReelsCutterStudioTheme {
                ReelsCutterStudioScreen()
            }
        }
    }
}

@Composable
fun ReelsCutterStudioTheme(content: @Composable () -> Unit) {
    val darkScheme = MaterialTheme.colorScheme.copy(
        primary = Color(0xFF38BDF8),
        onPrimary = Color(0xFF06131E),
        secondary = Color(0xFFFBBF24),
        onSecondary = Color(0xFF1A1200),
        background = Color(0xFF0B1120),
        onBackground = Color(0xFFF8FAFC),
        surface = Color(0xFF111827),
        onSurface = Color(0xFFF8FAFC)
    )
    MaterialTheme(
        colorScheme = darkScheme,
        content = content
    )
}

@Composable
fun ReelsCutterStudioScreen() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var selectedVideoUri by remember { mutableStateOf<Uri?>(null) }
    var videoDurationMs by remember { mutableStateOf(0L) }
    var apiKey by remember { mutableStateOf("") }
    var pasteDotSignal by remember { mutableStateOf("•") }
    var transcriptText by remember { mutableStateOf("") }
    var candidates by remember { mutableStateOf<List<ReelCandidate>>(emptyList()) }
    var renderedResults by remember { mutableStateOf<List<RenderedClipResult>>(emptyList()) }
    var statusMessage by remember {
        mutableStateOf("يعمل عبر Gemini API فقط (تم إلغاء التقسيم التلقائي). اختر فيديو وألصق مفتاح Gemini API.")
    }
    var isExtracting by remember { mutableStateOf(false) }
    var isRendering by remember { mutableStateOf(false) }
    var renderProgress by remember { mutableFloatStateOf(0f) }
    var updateInfo by remember { mutableStateOf<UpdateInfo?>(null) }
    var isCheckingUpdate by remember { mutableStateOf(false) }

    val videoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            try {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            } catch (_: Throwable) {
            }
            selectedVideoUri = uri
            val retriever = MediaMetadataRetriever()
            val dur = try {
                retriever.setDataSource(context, uri)
                retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            } catch (_: Throwable) {
                0L
            } finally {
                retriever.release()
            }
            videoDurationMs = dur
            candidates = emptyList()
            renderedResults = emptyList()
            statusMessage = "تم اختيار الفيديو (${ReelTextFormatter.formatTime(dur)}). ألصق مفتاح Gemini API ثم اضغط استخراج."
        }
    }

    val selectedCount = candidates.count { it.selected }
    val trimmedKey = apiKey.trim()
    val instantDots = if (trimmedKey.isEmpty()) {
        ""
    } else {
        val count = when {
            trimmedKey.length < 10 -> 1
            trimmedKey.length < 22 -> 2
            else -> 3
        }
        "•".repeat(count) + if (pasteDotSignal.isNotEmpty()) " •" else ""
    }

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background
    ) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text(
                            text = "Reels Cutter Studio",
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Bold,
                            color = Color.White
                        )
                        Text(
                            text = "إصدار 14.0.0 (خفيف) • Gemini فقط • 1080×1920 @ 30fps",
                            style = MaterialTheme.typography.labelMedium,
                            color = Color(0xFF94A3B8)
                        )
                    }

                    OutlinedButton(
                        onClick = {
                            if (!isCheckingUpdate) {
                                isCheckingUpdate = true
                                scope.launch {
                                    val info = UpdateChecker.checkForUpdate(currentVersion = "14.0.0")
                                    updateInfo = info
                                    statusMessage = if (info.hasUpdate) {
                                        "يتوفر إصدار جديد ${info.latestVersion}: ${info.notes}"
                                    } else {
                                        "أنت على أحدث إصدار (14.0.0)."
                                    }
                                    isCheckingUpdate = false
                                }
                            }
                        },
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.SystemUpdate,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(if (isCheckingUpdate) "فحص..." else "تحديث")
                    }
                }
            }

            updateInfo?.let { info ->
                if (info.hasUpdate) {
                    item {
                        Card(
                            colors = CardDefaults.cardColors(containerColor = Color(0xFF1E293B)),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(14.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "إصدار جديد ${info.latestVersion} متاح",
                                        fontWeight = FontWeight.Bold,
                                        color = Color(0xFFFBBF24)
                                    )
                                    Text(
                                        text = info.notes,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = Color(0xFFE2E8F0)
                                    )
                                }
                                if (info.apkUrl.isNotBlank()) {
                                    Spacer(modifier = Modifier.width(10.dp))
                                    Button(
                                        onClick = {
                                            UpdateChecker.startApkDownload(context, info.apkUrl, info.latestVersion)
                                        }
                                    ) {
                                        Text("تحميل")
                                    }
                                }
                            }
                        }
                    }
                }
            }

            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = Color(0xFF111827)),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Button(
                            onClick = { videoPicker.launch(arrayOf("video/*")) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(50.dp),
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = Color(0xFF38BDF8),
                                contentColor = Color(0xFF06131E)
                            )
                        ) {
                            Icon(imageVector = Icons.Default.VideoLibrary, contentDescription = null)
                            Spacer(modifier = Modifier.width(8.dp))
                            val durText = if (videoDurationMs > 0L) {
                                " (${ReelTextFormatter.formatTime(videoDurationMs)})"
                            } else {
                                ""
                            }
                            Text(
                                text = if (selectedVideoUri == null) "اختيار الفيديو" else "تغيير الفيديو$durText",
                                fontWeight = FontWeight.Bold
                            )
                        }

                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                text = "مفتاح Gemini API (للاستخراج عبر Gemini فقط)",
                                style = MaterialTheme.typography.labelLarge,
                                color = Color(0xFFCBD5E1)
                            )
                            OutlinedTextField(
                                value = apiKey,
                                onValueChange = { updated ->
                                    apiKey = updated
                                    pasteDotSignal = if (updated.trim().isNotEmpty()) "•••" else ""
                                    if (updated.trim().isNotEmpty()) {
                                        statusMessage = "تم استلام مفتاح Gemini API لحظياً • جاهز للاستخراج عبر Gemini."
                                    }
                                },
                                singleLine = true,
                                placeholder = {
                                    Text("ألصق مفتاح Gemini API هنا...", color = Color(0xFF64748B))
                                },
                                modifier = Modifier.fillMaxWidth(),
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedBorderColor = Color(0xFF38BDF8),
                                    unfocusedBorderColor = Color(0xFF334155),
                                    focusedTextColor = Color.White,
                                    unfocusedTextColor = Color.White
                                )
                            )

                            if (trimmedKey.isNotEmpty()) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(top = 4.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "مفتاح Gemini نشط وجاهز • بدون تقسيم تلقائي",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = Color(0xFF34D399),
                                        fontWeight = FontWeight.Medium
                                    )
                                    Text(
                                        text = instantDots,
                                        style = MaterialTheme.typography.titleMedium,
                                        color = Color(0xFFFBBF24),
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                        }

                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                text = "نص تفريغ أو نقاط الفيديو (ضع الآيات بين «...» أو ﴿...﴾)",
                                style = MaterialTheme.typography.labelLarge,
                                color = Color(0xFFCBD5E1)
                            )
                            OutlinedTextField(
                                value = transcriptText,
                                onValueChange = { transcriptText = it },
                                minLines = 3,
                                maxLines = 6,
                                placeholder = {
                                    Text("اكتب التفريغ أو النقاط هنا...", color = Color(0xFF64748B))
                                },
                                modifier = Modifier.fillMaxWidth(),
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedBorderColor = Color(0xFF38BDF8),
                                    unfocusedBorderColor = Color(0xFF334155),
                                    focusedTextColor = Color.White,
                                    unfocusedTextColor = Color.White
                                )
                            )
                        }

                        val canExtract = selectedVideoUri != null && trimmedKey.isNotEmpty() && !isExtracting && !isRendering
                        Button(
                            onClick = {
                                val uri = selectedVideoUri ?: return@Button
                                isExtracting = true
                                statusMessage = "جاري الاستخراج عبر Gemini API..."
                                scope.launch {
                                    val suggestions = GeminiReelAssistant.suggestReelSegments(
                                        apiKey = trimmedKey,
                                        transcriptOrNotes = transcriptText,
                                        durationMs = videoDurationMs
                                    )
                                    if (suggestions.isEmpty()) {
                                        candidates = emptyList()
                                        statusMessage = "لم يرجع Gemini أي مقاطع. راجع مفتاح Gemini API أو النص وأعد المحاولة (تم إلغاء التقسيم التلقائي)."
                                    } else {
                                        val built = ReelTextFormatter.buildCandidatesFromGemini(
                                            suggestions = suggestions,
                                            durationMs = videoDurationMs
                                        )
                                        candidates = built
                                        statusMessage = "تم استخراج ${built.size} مقاطع عبر Gemini بنجاح."
                                    }
                                    isExtracting = false
                                }
                            },
                            enabled = canExtract,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(50.dp),
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = Color(0xFFF59E0B),
                                contentColor = Color(0xFF111827),
                                disabledContainerColor = Color(0xFF334155),
                                disabledContentColor = Color(0xFF94A3B8)
                            )
                        ) {
                            Icon(imageVector = Icons.Default.Movie, contentDescription = null)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = if (isExtracting) "جاري الاستخراج عبر Gemini..." else "استخراج الفيديوهات عبر Gemini فقط",
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }

            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = Color(0xFF111827)),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = statusMessage,
                        style = MaterialTheme.typography.bodyMedium,
                        color = Color(0xFFE2E8F0),
                        modifier = Modifier.padding(14.dp)
                    )
                }
            }

            if (candidates.isNotEmpty()) {
                item {
                    Text(
                        text = "اختر المقاطع المراد رندرها ($selectedCount / ${candidates.size})",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = Color.White
                    )
                }

                items(candidates, key = { it.id }) { itemCandidate ->
                    Card(
                        colors = CardDefaults.cardColors(containerColor = Color(0xFF111827)),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(
                                width = 1.dp,
                                color = if (itemCandidate.selected) Color(0xFF38BDF8) else Color(0xFF1E293B),
                                shape = RoundedCornerShape(14.dp)
                            )
                            .clickable {
                                candidates = candidates.map {
                                    if (it.id == itemCandidate.id) it.copy(selected = !it.selected) else it
                                }
                            }
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Checkbox(
                                checked = itemCandidate.selected,
                                onCheckedChange = { checked ->
                                    candidates = candidates.map {
                                        if (it.id == itemCandidate.id) it.copy(selected = checked) else it
                                    }
                                },
                                colors = CheckboxDefaults.colors(checkedColor = Color(0xFF38BDF8))
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "${itemCandidate.id} (${ReelTextFormatter.formatTime(itemCandidate.startMs)} → ${ReelTextFormatter.formatTime(itemCandidate.endMs)})",
                                    fontWeight = FontWeight.Bold,
                                    color = Color.White
                                )
                                Text(
                                    text = "ملاءمة الريلز: ${itemCandidate.score}% • ${itemCandidate.reason}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = Color(0xFF94A3B8)
                                )
                                Text(
                                    text = itemCandidate.captionText,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = Color(0xFFFBBF24),
                                    modifier = Modifier.padding(top = 4.dp)
                                )
                            }
                        }
                    }
                }

                item {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        if (isRendering) {
                            LinearProgressIndicator(
                                progress = { renderProgress },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(8.dp),
                                color = Color(0xFF38BDF8),
                                trackColor = Color(0xFF1E293B)
                            )
                        }

                        Button(
                            onClick = {
                                val uri = selectedVideoUri ?: return@Button
                                val chosen = candidates.filter { it.selected }
                                if (chosen.isEmpty() || isRendering) return@Button

                                isRendering = true
                                renderProgress = 0f
                                renderedResults = emptyList()
                                statusMessage = "جاري رندر ${chosen.size} مقطع وحفظه في المعرض..."

                                scope.launch {
                                    val doneList = mutableListOf<RenderedClipResult>()
                                    chosen.forEachIndexed { idx, clip ->
                                        val res = VideoRenderEngine.renderCandidateToMp4(
                                            context = context,
                                            videoUri = uri,
                                            candidate = clip,
                                            onProgress = { p ->
                                                val overall = ((idx + p) / chosen.size.toFloat()).coerceIn(0f, 1f)
                                                renderProgress = overall
                                            }
                                        )
                                        doneList.add(res)
                                    }
                                    renderedResults = doneList
                                    isRendering = false
                                    renderProgress = 1f
                                    statusMessage = "اكتمل رندر ${doneList.size} مقطع وحُفظت في المعرض."
                                }
                            },
                            enabled = selectedCount > 0 && !isRendering && !isExtracting,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(52.dp),
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = Color(0xFF10B981),
                                contentColor = Color(0xFF042F2E),
                                disabledContainerColor = Color(0xFF334155),
                                disabledContentColor = Color(0xFF94A3B8)
                            )
                        ) {
                            Text(
                                text = if (isRendering) "جاري الرندر..." else "رندر وحفظ في المعرض ($selectedCount)",
                                fontWeight = FontWeight.Bold,
                                fontSize = 15.sp
                            )
                        }
                    }
                }
            }

            if (renderedResults.isNotEmpty()) {
                item {
                    Text(
                        text = "الفيديوهات الجاهزة",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = Color(0xFF34D399)
                    )
                }

                items(renderedResults, key = { it.clipId }) { res ->
                    Card(
                        colors = CardDefaults.cardColors(containerColor = Color(0xFF111827)),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Default.CheckCircle,
                                contentDescription = null,
                                tint = Color(0xFF34D399)
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Column {
                                Text(
                                    text = res.label,
                                    fontWeight = FontWeight.Bold,
                                    color = Color.White
                                )
                                Text(
                                    text = res.outputPath,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = Color(0xFF94A3B8)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
