package com.karan.mira

import android.Manifest
import android.animation.ValueAnimator
import android.content.Context
import android.view.accessibility.AccessibilityManager
import android.content.pm.PackageManager
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsControllerCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

private const val MIRA_API_URL = "https://mira-ai-api.YOUR-SUBDOMAIN.workers.dev/chat"

/** Central semantic color tokens. Components use roles, not raw color values. */
private object MiraTokens {
    val canvas = Color(0xFF050505)
    val surface = Color(0xFF111111)
    val surfaceRaised = Color(0xFF191919)
    val surfaceMuted = Color(0xFF242424)
    val textPrimary = Color(0xFFF4F2EE)
    val textSecondary = Color(0xFFB8B5AF)
    val textDisabled = Color(0xFF77736D)
    val action = Color(0xFFFF7A36)
    val system = Color(0xFF8CB9FF)
    val border = Color(0xFF353535)
    val error = Color(0xFFFF8A80)
}

private data class MiraMessage(val role: String, val content: String)
private enum class VoiceState { Idle, Listening, Processing, Speaking, Error }
private enum class MiraTab(val label: String) { Home("Home"), Chat("Chat"), Voice("Voice"), More("More") }

class MainActivity : ComponentActivity() {
    private var speechResult by mutableStateOf("")
    private var liveTranscript by mutableStateOf("")
    private var voiceStatus by mutableStateOf(VoiceState.Idle)
    private var voiceError by mutableStateOf("")
    private var speechRecognizer: SpeechRecognizer? = null

    private val microphonePermission = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) startSpeechRecognition()
        else {
            voiceStatus = VoiceState.Error
            voiceError = "Microphone permission needed."
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        window.statusBarColor = android.graphics.Color.TRANSPARENT
        window.navigationBarColor = android.graphics.Color.TRANSPARENT
        WindowInsetsControllerCompat(window, window.decorView).apply {
            isAppearanceLightStatusBars = false
            isAppearanceLightNavigationBars = false
        }
        setContent {
            MiraApp(
                recognizedText = speechResult,
                liveTranscript = liveTranscript,
                voiceState = voiceStatus,
                voiceError = voiceError,
                hasMicrophonePermission = ContextCompat.checkSelfPermission(
                    this, Manifest.permission.RECORD_AUDIO
                ) == PackageManager.PERMISSION_GRANTED,
                onListen = {
                    if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO)
                        == PackageManager.PERMISSION_GRANTED
                    ) startSpeechRecognition()
                    else microphonePermission.launch(Manifest.permission.RECORD_AUDIO)
                },
                onCancelVoice = {
                    speechRecognizer?.cancel()
                    voiceStatus = VoiceState.Idle
                    voiceError = ""
                },
                onRecognizedConsumed = { speechResult = ""; liveTranscript = "" }
            )
        }
    }

    private fun startSpeechRecognition() {
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            voiceStatus = VoiceState.Error
            voiceError = "Speech recognition isn't available on this device."
            return
        }
        try {
            speechRecognizer?.destroy()
            speechRecognizer = SpeechRecognizer.createSpeechRecognizer(this).apply {
                setRecognitionListener(object : RecognitionListener {
                    override fun onReadyForSpeech(params: Bundle?) { voiceStatus = VoiceState.Listening }
                    override fun onBeginningOfSpeech() { voiceStatus = VoiceState.Listening }
                    override fun onRmsChanged(rmsdB: Float) = Unit
                    override fun onBufferReceived(buffer: ByteArray?) = Unit
                    override fun onEndOfSpeech() { voiceStatus = VoiceState.Processing }
                    override fun onError(error: Int) {
                        voiceStatus = VoiceState.Error
                        voiceError = when (error) {
                            SpeechRecognizer.ERROR_NO_MATCH -> "No speech detected. Try again."
                            SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "Speech service connection failed."
                            SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Microphone permission needed."
                            SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "Voice input is busy. Try again."
                            SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "Listening timed out. Try again."
                            else -> "Voice input couldn't be completed. Try again."
                        }
                    }
                    override fun onResults(results: Bundle?) {
                        speechResult = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                            ?.firstOrNull().orEmpty()
                        voiceStatus = if (speechResult.isBlank()) VoiceState.Error else VoiceState.Idle
                        if (speechResult.isBlank()) voiceError = "No transcript received. Try again."
                    }
                    override fun onPartialResults(partialResults: Bundle?) {
                        speechResult = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                            ?.firstOrNull().orEmpty()
                    }
                    override fun onEvent(eventType: Int, params: Bundle?) = Unit
                })
            }
            val intent = android.content.Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault())
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            }
            voiceError = ""
            voiceStatus = VoiceState.Listening
            speechRecognizer?.startListening(intent)
        } catch (_: Exception) {
            voiceStatus = VoiceState.Error
            voiceError = "Couldn't start voice input."
        }
    }

    override fun onDestroy() {
        speechRecognizer?.destroy()
        speechRecognizer = null
        super.onDestroy()
    }
}

private suspend fun requestMiraReply(history: List<MiraMessage>): Pair<String, String> =
    withContext(Dispatchers.IO) {
        if (MIRA_API_URL.contains("YOUR-SUBDOMAIN")) {
            throw IOException("MIRA backend is not connected yet. Deploy the Cloudflare Worker and set its URL in MainActivity.kt.")
        }
        val payload = JSONObject().put("messages", JSONArray().apply {
            history.takeLast(20).forEach { message ->
                put(JSONObject().put("role", message.role).put("content", message.content))
            }
        })
        val connection = (URL(MIRA_API_URL).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 15000
            readTimeout = 60000
            doOutput = true
            setRequestProperty("Content-Type", "application/json; charset=utf-8")
        }
        try {
            connection.outputStream.use { it.write(payload.toString().toByteArray(Charsets.UTF_8)) }
            val status = connection.responseCode
            val responseText = (if (status in 200..299) connection.inputStream else connection.errorStream)
                ?.bufferedReader()?.use { it.readText() }.orEmpty()
            val response = try { JSONObject(responseText) }
            catch (_: Exception) { throw IOException("MIRA received an unreadable response from its backend.") }
            if (status !in 200..299) {
                throw IOException(response.optString("error", "MIRA request failed (HTTP $status)."))
            }
            val reply = response.optString("reply").trim()
            if (reply.isBlank()) throw IOException("MIRA received an empty AI response.")
            Pair(reply, response.optString("model", "Gemini"))
        } finally {
            connection.disconnect()
        }
    }

@Composable
private fun MiraApp(
    recognizedText: String,
    liveTranscript: String,
    voiceState: VoiceState,
    voiceError: String,
    hasMicrophonePermission: Boolean,
    onListen: () -> Unit,
    onCancelVoice: () -> Unit,
    onRecognizedConsumed: () -> Unit
) {
    var input by remember { mutableStateOf("") }
    var selectedTab by remember { mutableStateOf(MiraTab.Home) }
    var motionEnabled by rememberSaveable { mutableStateOf(true) }
    var isSending by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf("") }
    var activeModel by remember { mutableStateOf("") }
    val messages = remember { mutableStateListOf<MiraMessage>() }
    var lastTranscript by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboardManager.current
    val haptics = LocalHapticFeedback.current
    val context = LocalContext.current

    LaunchedEffect(recognizedText) {
        if (recognizedText.isNotBlank()) {
            input = recognizedText
            lastTranscript = recognizedText
            selectedTab = MiraTab.Chat
            onRecognizedConsumed()
        }
    }

    fun retryLastRequest() {
        if (isSending || messages.none { it.role == "user" }) return
        isSending = true
        errorMessage = ""
        scope.launch {
            try {
                val (reply, model) = requestMiraReply(messages.toList())
                messages.add(MiraMessage("assistant", reply))
                activeModel = model
            } catch (error: Exception) {
                errorMessage = error.message ?: "Something went wrong. Please try again."
            } finally {
                isSending = false
            }
        }
    }

    fun sendMessage(messageText: String = input) {
        val text = messageText.trim()
        if (text.isBlank() || isSending) return
        input = ""
        errorMessage = ""
        messages.add(MiraMessage("user", text))
        isSending = true
        scope.launch {
            try {
                val (reply, model) = requestMiraReply(messages.toList())
                messages.add(MiraMessage("assistant", reply))
                activeModel = model
            } catch (error: Exception) {
                errorMessage = error.message ?: "Something went wrong. Please try again."
            } finally {
                isSending = false
            }
        }
    }

    val notificationPermissionGranted = android.os.Build.VERSION.SDK_INT < 33 ||
        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    MaterialTheme(colorScheme = darkColorScheme(
        background = MiraTokens.canvas,
        surface = MiraTokens.surface,
        primary = MiraTokens.action,
        secondary = MiraTokens.system,
        onBackground = MiraTokens.textPrimary,
        onSurface = MiraTokens.textPrimary,
        outline = MiraTokens.border,
        error = MiraTokens.error
    )) {
        Box(
            Modifier.fillMaxSize().background(MiraTokens.canvas)
        ) {
            Column(
                Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()
            ) {
                MiraTopBar()
                when (selectedTab) {
                    MiraTab.Home -> HomeScreen(
                        modifier = Modifier.weight(1f),
                        micGranted = hasMicrophonePermission,
                        backendConnected = !MIRA_API_URL.contains("YOUR-SUBDOMAIN"),
                        motionEnabled = motionEnabled,
                        onAsk = { selectedTab = MiraTab.Chat },
                        onVoice = { selectedTab = MiraTab.Voice }
                    )
                    MiraTab.Chat -> {
                        ChatScreen(
                            modifier = Modifier.weight(1f),
                            messages = messages,
                            input = input,
                            onInputChange = { input = it },
                            isSending = isSending,
                            errorMessage = errorMessage,
                            activeModel = activeModel,
                            onSend = { sendMessage() },
                            onRetry = { retryLastRequest() },
                            onCopy = { clipboard.setText(AnnotatedString(it)) }
                        )
                        BottomNavigation(selected = selectedTab, onSelect = { selectedTab = it })
                    }
                    MiraTab.Voice -> {
                        VoiceScreen(
                            modifier = Modifier.weight(1f),
                            state = voiceState,
                            error = voiceError,
                            transcript = liveTranscript.ifBlank { lastTranscript },
                            onListen = { haptics.performHapticFeedback(HapticFeedbackType.LongPress); onListen() },
                            onCancel = { haptics.performHapticFeedback(HapticFeedbackType.LongPress); onCancelVoice() }
                        )
                        BottomNavigation(selected = selectedTab, onSelect = { selectedTab = it })
                    }
                    MiraTab.More -> {
                        MoreScreen(
                            modifier = Modifier.weight(1f),
                            micGranted = hasMicrophonePermission,
                            notificationsGranted = notificationPermissionGranted,
                            motionEnabled = motionEnabled,
                            onMotionEnabledChange = { motionEnabled = it }
                        )
                        BottomNavigation(selected = selectedTab, onSelect = { selectedTab = it })
                    }
                }
            }
        }
    }
}

@Composable
private fun MiraTopBar() {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            "MIRA",
            color = MiraTokens.textPrimary,
            fontSize = 20.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 2.4.sp
        )
        Text(
            "Made by Karan Kousik",
            color = MiraTokens.textSecondary,
            fontSize = 11.sp,
            maxLines = 1,
            softWrap = false,
            modifier = Modifier.semantics { contentDescription = "Made by Karan Kousik" }
        )
    }
    HorizontalDivider(color = MiraTokens.border, thickness = 0.7.dp)
}

@Composable
private fun HomeScreen(
    modifier: Modifier = Modifier,
    micGranted: Boolean,
    backendConnected: Boolean,
    motionEnabled: Boolean,
    onAsk: () -> Unit,
    onVoice: () -> Unit
) {
    val context = LocalContext.current
    val talkBackEnabled = remember(context) {
        (context.getSystemService(Context.ACCESSIBILITY_SERVICE) as? AccessibilityManager)
            ?.isTouchExplorationEnabled == true
    }
    val systemMotionEnabled = remember { ValueAnimator.areAnimatorsEnabled() }
    val motionAllowed = motionEnabled && systemMotionEnabled
    val words = remember { listOf("LISTEN", "REMEMBER", "PLAN", "ACT") }
    var reelIndex by remember { mutableIntStateOf(0) }
    var dialPressed by remember { mutableStateOf(false) }
    val currentWord = words[reelIndex]

    LaunchedEffect(motionAllowed) {
        if (motionAllowed) {
            delay(400)
        }
    }
    LaunchedEffect(motionAllowed, talkBackEnabled, dialPressed) {
        if (motionAllowed && !dialPressed) {
            while (true) {
                delay(if (talkBackEnabled) 5_000L else 2_800L)
                reelIndex = (reelIndex + 1) % words.size
            }
        }
    }

    BoxWithConstraints(modifier.fillMaxSize()) {
        val dialSize = minOf(maxWidth * 0.78f, maxHeight * 0.54f, 280.dp)
            .coerceAtLeast(168.dp)

        Column(
            Modifier.fillMaxSize().padding(horizontal = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(
                Modifier.weight(1f).fillMaxWidth(),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(15.dp)
                ) {
                    MiraDial(
                        size = dialSize,
                        word = currentWord,
                        motionAllowed = motionAllowed,
                        onPressedChange = { dialPressed = it }
                    )
                    Text(
                        when (currentWord) {
                            "LISTEN" -> "Ready for what matters."
                            "REMEMBER" -> "Keep useful details close."
                            "PLAN" -> "Turn thoughts into next steps."
                            else -> "Move from intent to action."
                        },
                        color = MiraTokens.textSecondary,
                        fontSize = 14.sp,
                        lineHeight = 20.sp,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                        maxLines = 2,
                        modifier = Modifier.padding(horizontal = 18.dp)
                    )
                    if (!micGranted) {
                        Text(
                            "Microphone permission needed for voice.",
                            color = MiraTokens.textSecondary,
                            fontSize = 12.sp,
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
                        )
                    }
                }
            }

            Column(
                Modifier.fillMaxWidth().padding(bottom = 9.dp),
                verticalArrangement = Arrangement.spacedBy(9.dp)
            ) {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Button(
                        onClick = onAsk,
                        modifier = Modifier.weight(1f).heightIn(min = 52.dp),
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MiraTokens.action,
                            contentColor = MiraTokens.canvas
                        )
                    ) {
                        Text("Ask MIRA", fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    }
                    OutlinedButton(
                        onClick = onVoice,
                        modifier = Modifier.weight(1f).heightIn(min = 52.dp),
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, MiraTokens.system),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = MiraTokens.system)
                    ) {
                        Text("Voice", fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
                if (!backendConnected) {
                    Text(
                        "Backend not connected.",
                        color = MiraTokens.textSecondary,
                        fontSize = 11.sp,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }
    }
}

@Composable
private fun MiraDial(
    size: androidx.compose.ui.unit.Dp,
    word: String,
    motionAllowed: Boolean,
    onPressedChange: (Boolean) -> Unit
) {
    val transition = rememberInfiniteTransition(label = "mira-dial-motion")
    val animatedRotation by transition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 16_000, easing = LinearEasing)
        ),
        label = "dial-arc-rotation"
    )
    val animatedBreath by transition.animateFloat(
        initialValue = 1f,
        targetValue = 1.02f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 4_000),
            repeatMode = RepeatMode.Reverse
        ),
        label = "dial-inner-breath"
    )

    var motionStarted by remember { mutableStateOf(false) }
    var isPressed by remember { mutableStateOf(false) }
    var isFocused by remember { mutableStateOf(false) }
    var pausedAngle by remember { mutableFloatStateOf(0f) }
    var angleOffset by remember { mutableFloatStateOf(0f) }

    LaunchedEffect(motionAllowed) {
        motionStarted = false
        if (motionAllowed) {
            delay(400)
            motionStarted = true
        }
    }

    val baseRotation = if (motionAllowed && motionStarted) animatedRotation else 0f
    val displayedRotation = when {
        !motionAllowed || !motionStarted -> 0f
        isPressed -> pausedAngle
        else -> baseRotation + angleOffset
    }
    val latestDisplayedRotation by rememberUpdatedState(displayedRotation)
    val latestBaseRotation by rememberUpdatedState(baseRotation)
    val breathScale = if (motionAllowed && motionStarted) animatedBreath else 1f

    Box(
        Modifier.size(size)
            .then(
                if (isPressed || isFocused) {
                    Modifier.border(2.dp, MiraTokens.system, CircleShape).padding(3.dp)
                } else Modifier
            )
            .pointerInput(Unit) {
                detectTapGestures(
                    onPress = {
                        val heldAngle = latestDisplayedRotation
                        pausedAngle = heldAngle
                        isPressed = true
                        onPressedChange(true)
                        tryAwaitRelease()
                        angleOffset = heldAngle - latestBaseRotation
                        isPressed = false
                        onPressedChange(false)
                    }
                )
            }
            .onFocusChanged { isFocused = it.isFocused }
            .focusable()
            .semantics {
                contentDescription = "MIRA dial. Current capability: $word."
                liveRegion = LiveRegionMode.Polite
            },
        contentAlignment = Alignment.Center
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val center = Offset(size.width / 2f, size.height / 2f)
            val radius = size.minDimension * 0.475f
            drawCircle(
                color = MiraTokens.border,
                radius = radius,
                center = center,
                style = Stroke(width = 1.dp.toPx())
            )
            drawCircle(
                color = MiraTokens.border.copy(alpha = 0.72f),
                radius = radius * 0.72f,
                center = center,
                style = Stroke(width = 1.dp.toPx())
            )
            for (tick in 0 until 60) {
                val angle = (tick * 6f - 90f) * PI / 180.0
                val outerRadius = radius * 0.965f
                val innerRadius = radius * if (tick % 5 == 0) 0.89f else 0.935f
                val start = Offset(
                    center.x + cos(angle).toFloat() * innerRadius,
                    center.y + sin(angle).toFloat() * innerRadius
                )
                val end = Offset(
                    center.x + cos(angle).toFloat() * outerRadius,
                    center.y + sin(angle).toFloat() * outerRadius
                )
                drawLine(
                    color = if (tick % 5 == 0) MiraTokens.textSecondary else MiraTokens.border,
                    start = start,
                    end = end,
                    strokeWidth = if (tick % 5 == 0) 1.2.dp.toPx() else 0.65.dp.toPx()
                )
            }
        }

        Canvas(
            Modifier.fillMaxSize().graphicsLayer { rotationZ = displayedRotation }
        ) {
            val arcRadius = size.minDimension * 0.475f
            val arcSize = androidx.compose.ui.geometry.Size(arcRadius * 2f, arcRadius * 2f)
            drawArc(
                color = MiraTokens.action,
                startAngle = -90f,
                sweepAngle = 60f,
                useCenter = false,
                topLeft = Offset((size.width - arcSize.width) / 2f, (size.height - arcSize.height) / 2f),
                size = arcSize,
                style = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round)
            )
        }

        Box(
            Modifier.size(size * 0.62f)
                .graphicsLayer {
                    scaleX = breathScale
                    scaleY = breathScale
                }
                .border(1.dp, MiraTokens.border.copy(alpha = 0.8f), CircleShape),
            contentAlignment = Alignment.Center
        ) {
            AnimatedContent(
                targetState = word,
                transitionSpec = {
                    (slideInVertically { height -> height / 3 } + fadeIn(tween(280)))
                        .togetherWith(
                            slideOutVertically { height -> -height / 3 } + fadeOut(tween(220))
                        )
                },
                label = "mira-capability-reel"
            ) { activeWord ->
                Text(
                    activeWord,
                    color = MiraTokens.textPrimary,
                    fontSize = 21.sp,
                    fontWeight = FontWeight.Medium,
                    letterSpacing = 2.2.sp,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
                )
            }
        }
    }
}

@Composable
private fun ChatScreen(
    modifier: Modifier = Modifier,
    messages: List<MiraMessage>,
    input: String,
    onInputChange: (String) -> Unit,
    isSending: Boolean,
    errorMessage: String,
    activeModel: String,
    onSend: () -> Unit,
    onRetry: () -> Unit,
    onCopy: (String) -> Unit
) {
    Column(modifier.fillMaxWidth()) {
        if (messages.isEmpty()) {
            Column(
                Modifier.weight(1f).fillMaxWidth().padding(horizontal = 20.dp),
                verticalArrangement = Arrangement.Center
            ) {
                Text("CHAT", color = MiraTokens.action, fontSize = 11.sp, letterSpacing = 1.8.sp)
                Spacer(Modifier.height(10.dp))
                Text("Start with a question.", color = MiraTokens.textPrimary, fontSize = 23.sp, fontWeight = FontWeight.Medium)
                Spacer(Modifier.height(6.dp))
                Text("Your conversation stays here while this session is open.", color = MiraTokens.textSecondary, fontSize = 14.sp)
            }
        } else {
            LazyColumn(
                Modifier.weight(1f).fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 18.dp),
                verticalArrangement = Arrangement.spacedBy(20.dp)
            ) {
                items(messages) { message ->
                    val isUser = message.role == "user"
                    Column(
                        Modifier.fillMaxWidth(),
                        horizontalAlignment = if (isUser) Alignment.End else Alignment.Start
                    ) {
                        Text(if (isUser) "YOU" else "MIRA", color = if (isUser) MiraTokens.system else MiraTokens.action,
                            fontSize = 10.sp, letterSpacing = 1.3.sp, fontWeight = FontWeight.SemiBold)
                        Spacer(Modifier.height(6.dp))
                        if (isUser) {
                            Text(
                                message.content,
                                color = MiraTokens.canvas,
                                fontSize = 15.sp,
                                lineHeight = 22.sp,
                                modifier = Modifier.widthIn(max = 310.dp)
                                    .background(MiraTokens.system, RoundedCornerShape(8.dp))
                                    .padding(horizontal = 13.dp, vertical = 10.dp)
                            )
                        } else {
                            Text(message.content, color = MiraTokens.textPrimary, fontSize = 15.sp,
                                lineHeight = 22.sp, modifier = Modifier.fillMaxWidth())
                            TextButton(onClick = { onCopy(message.content) }, contentPadding = PaddingValues(horizontal = 0.dp)) {
                                Text("Copy", color = MiraTokens.textSecondary, fontSize = 12.sp)
                            }
                        }
                    }
                }
                if (isSending) {
                    item {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            CircularProgressIndicator(Modifier.size(14.dp), color = MiraTokens.action, strokeWidth = 1.5.dp)
                            Text("Thinking…", color = MiraTokens.textSecondary, fontSize = 13.sp)
                        }
                    }
                }
                if (errorMessage.isNotBlank()) {
                    item {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(errorMessage, color = MiraTokens.error, fontSize = 13.sp)
                            TextButton(onClick = onRetry) { Text("Retry", color = MiraTokens.action) }
                        }
                    }
                }
                if (activeModel.isNotBlank()) {
                    item { Text("Model: $activeModel", color = MiraTokens.textDisabled, fontSize = 11.sp) }
                }
            }
        }
        Composer(input = input, onInputChange = onInputChange, enabled = !isSending, onSend = onSend)
    }
}

@Composable
private fun Composer(input: String, onInputChange: (String) -> Unit, enabled: Boolean, onSend: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().imePadding().padding(horizontal = 14.dp, vertical = 10.dp)
            .border(1.dp, MiraTokens.border, RoundedCornerShape(10.dp)).padding(start = 13.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.Bottom
    ) {
        BasicTextField(
            value = input,
            onValueChange = onInputChange,
            modifier = Modifier.weight(1f).miraFocusRing().heightIn(min = 42.dp, max = 132.dp).padding(vertical = 10.dp)
                .onPreviewKeyEvent { event ->
                    if (event.type == KeyEventType.KeyDown && event.key == Key.Enter && !event.isShiftPressed) {
                        if (enabled && input.isNotBlank()) onSend()
                        true
                    } else false
                },
            textStyle = TextStyle(color = MiraTokens.textPrimary, fontSize = 15.sp, lineHeight = 22.sp),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
            keyboardActions = KeyboardActions(onSend = { if (enabled && input.isNotBlank()) onSend() }),
            maxLines = 6,
            decorationBox = { inner ->
                Box {
                    if (input.isEmpty()) Text("Message MIRA…", color = MiraTokens.textSecondary, fontSize = 15.sp)
                    inner()
                }
            }
        )
        Button(
            onClick = onSend,
            enabled = enabled && input.isNotBlank(),
            modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp),
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = MiraTokens.action,
                contentColor = MiraTokens.canvas,
                disabledContainerColor = MiraTokens.surfaceMuted,
                disabledContentColor = MiraTokens.textDisabled
            ),
            shape = RoundedCornerShape(8.dp)
        ) { Text("Send", fontSize = 13.sp, fontWeight = FontWeight.SemiBold) }
    }
}

@Composable
private fun VoiceScreen(
    modifier: Modifier = Modifier,
    state: VoiceState,
    error: String,
    transcript: String,
    onListen: () -> Unit,
    onCancel: () -> Unit
) {
    Column(
        modifier.fillMaxWidth().verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 26.dp),
        horizontalAlignment = Alignment.Start,
        verticalArrangement = Arrangement.spacedBy(18.dp)
    ) {
        SectionHeading("VOICE")
        Text(
            when (state) {
                VoiceState.Idle -> "Ready when you are."
                VoiceState.Listening -> "Listening…"
                VoiceState.Processing -> "Processing…"
                VoiceState.Speaking -> "Speaking…"
                VoiceState.Error -> "Voice input unavailable."
            },
            color = MiraTokens.textPrimary, fontSize = 25.sp, fontWeight = FontWeight.Medium,
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
        )
        Box(Modifier.fillMaxWidth().height(190.dp), contentAlignment = Alignment.Center) {
            Box(Modifier.size(154.dp).border(1.dp, MiraTokens.system.copy(alpha = 0.65f), CircleShape), contentAlignment = Alignment.Center) {
                Box(Modifier.size(112.dp).border(1.dp, MiraTokens.system.copy(alpha = 0.8f), CircleShape), contentAlignment = Alignment.Center) {
                    Box(Modifier.size(68.dp).background(MiraTokens.surfaceRaised, CircleShape)
                        .border(1.dp, MiraTokens.system, CircleShape), contentAlignment = Alignment.Center) {
                        Text("MIC", color = MiraTokens.system, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
                    }
                }
            }
        }
        Row(
            Modifier.fillMaxWidth().height(32.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            listOf(10, 18, 25, 14, 30, 17, 9, 21, 13, 26, 12).forEach { height ->
                Box(Modifier.padding(horizontal = 3.dp).width(3.dp).height(height.dp).background(MiraTokens.system, CircleShape))
            }
        }
        Text(
            when (state) {
                VoiceState.Idle -> "Tap Start voice input to speak."
                VoiceState.Listening -> "Listening… Speak naturally."
                VoiceState.Processing -> "Working on your transcript."
                VoiceState.Speaking -> "MIRA is speaking."
                VoiceState.Error -> error.ifBlank { "Try starting voice input again." }
            },
            color = if (state == VoiceState.Error) MiraTokens.error else MiraTokens.textSecondary,
            fontSize = 14.sp
        )
        if (transcript.isNotBlank()) {
            Column(Modifier.fillMaxWidth().border(1.dp, MiraTokens.border, RoundedCornerShape(8.dp)).padding(14.dp)) {
                SectionHeading("TRANSCRIPT")
                Spacer(Modifier.height(7.dp))
                Text(transcript, color = MiraTokens.textPrimary, fontSize = 15.sp, lineHeight = 22.sp)
            }
        }
        Text("Microphone permission is needed for voice.", color = MiraTokens.textSecondary, fontSize = 12.sp)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(
                onClick = onListen,
                enabled = state != VoiceState.Listening && state != VoiceState.Processing,
                colors = ButtonDefaults.buttonColors(containerColor = MiraTokens.system, contentColor = MiraTokens.canvas),
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier.defaultMinSize(minHeight = 48.dp)
            ) { Text("Start voice input") }
            OutlinedButton(
                onClick = onCancel,
                enabled = state == VoiceState.Listening || state == VoiceState.Processing || state == VoiceState.Error,
                border = BorderStroke(1.dp, MiraTokens.border),
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier.defaultMinSize(minHeight = 48.dp)
            ) { Text("Cancel", color = MiraTokens.textPrimary) }
        }
    }
}

@Composable
private fun MoreScreen(
    modifier: Modifier = Modifier,
    micGranted: Boolean,
    notificationsGranted: Boolean,
    motionEnabled: Boolean,
    onMotionEnabledChange: (Boolean) -> Unit
) {
    LazyColumn(
        modifier.fillMaxWidth(),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 22.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        item { Text("MORE", color = MiraTokens.action, fontSize = 11.sp, letterSpacing = 1.8.sp) }
        item {
            Text("Settings and connected features.", color = MiraTokens.textPrimary, fontSize = 23.sp,
                fontWeight = FontWeight.Medium, modifier = Modifier.padding(bottom = 12.dp))
        }
        item { MoreFeatureRow("Automations", "Not available yet", "MIRA will ask before controlling your phone.") }
        item { MoreFeatureRow("Memory", "Not available yet", "Saved preferences will appear here when memory is implemented.") }
        item { MoreFeatureRow("Models", "Gemini Worker", "Model routing is handled by the connected backend.") }
        item { MoreFeatureRow("Privacy", "Permission overview", "Review what MIRA can access on this device.") }
        item { MoreFeatureRow("About", "MIRA · Version 0.1.0", "Made by Karan Kousik") }
        item {
            Row(
                Modifier.fillMaxWidth().padding(vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Dial motion", color = MiraTokens.textPrimary, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                    Text("Pause the rotating arc and capability reel.", color = MiraTokens.textSecondary, fontSize = 12.sp)
                }
                Switch(checked = motionEnabled, onCheckedChange = onMotionEnabledChange)
            }
            HorizontalDivider(color = MiraTokens.border, thickness = 0.7.dp)
        }
        item { Spacer(Modifier.height(10.dp)); SectionHeading("DEVICE PERMISSIONS") }
        item { PermissionRow("Microphone", "Voice input", if (micGranted) "Granted" else "Not granted", micGranted) }
        item { PermissionRow("Notifications", "Reminders and alerts", if (notificationsGranted) "Granted" else "Not enabled", notificationsGranted) }
        item { PermissionRow("Device control", "No device actions are connected.", "Disabled", false) }
    }
}

@Composable
private fun BottomNavigation(selected: MiraTab, onSelect: (MiraTab) -> Unit) {
    HorizontalDivider(color = MiraTokens.border, thickness = 0.7.dp)
    Row(
        Modifier.fillMaxWidth().heightIn(min = 60.dp).padding(horizontal = 8.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.CenterVertically
    ) {
        MiraTab.values().forEach { tab ->
            val active = selected == tab
            Column(
                Modifier.weight(1f).heightIn(min = 48.dp).miraFocusRing()
                    .clickable { onSelect(tab) }.focusable()
                    .semantics { contentDescription = tab.label },
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Box(Modifier.width(22.dp).height(2.dp).background(if (active) MiraTokens.action else Color.Transparent))
                Spacer(Modifier.height(6.dp))
                Text(tab.label, color = if (active) MiraTokens.action else MiraTokens.textSecondary,
                    fontSize = 12.sp, fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal)
            }
        }
    }
}

@Composable
private fun QuickAction(title: String, subtitle: String, tint: Color, modifier: Modifier, onClick: (() -> Unit)?) {
    Column(
        modifier.heightIn(min = 78.dp).border(1.dp, MiraTokens.border, RoundedCornerShape(8.dp))
            .miraFocusRing().then(if (onClick != null) Modifier.clickable { onClick() }.focusable() else Modifier).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Text(title, color = tint, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
        Text(subtitle, color = MiraTokens.textSecondary, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun StatusChip(label: String, active: Boolean) {
    Text(
        label,
        color = if (active) MiraTokens.system else MiraTokens.textSecondary,
        fontSize = 11.sp,
        modifier = Modifier.border(1.dp, MiraTokens.border, RoundedCornerShape(50))
            .padding(horizontal = 10.dp, vertical = 6.dp)
    )
}

@Composable
private fun SectionHeading(title: String) {
    Text(title, color = MiraTokens.textSecondary, fontSize = 10.sp,
        letterSpacing = 1.6.sp, fontWeight = FontWeight.SemiBold)
}

@Composable
private fun ListRow(title: String, subtitle: String, onClick: () -> Unit) {
    Column(Modifier.fillMaxWidth().miraFocusRing().clickable(onClick = onClick).focusable().padding(vertical = 11.dp)) {
        Text(title, color = MiraTokens.textPrimary, fontSize = 14.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.height(3.dp))
        Text(subtitle, color = MiraTokens.textSecondary, fontSize = 11.sp)
        Spacer(Modifier.height(10.dp))
        HorizontalDivider(color = MiraTokens.border, thickness = 0.7.dp)
    }
}

@Composable
private fun PermissionRow(title: String, scope: String, status: String, granted: Boolean) {
    Row(
        Modifier.fillMaxWidth().border(1.dp, MiraTokens.border, RoundedCornerShape(8.dp)).padding(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(title, color = MiraTokens.textPrimary, fontSize = 13.sp, fontWeight = FontWeight.Medium)
            Text(scope, color = MiraTokens.textSecondary, fontSize = 11.sp, lineHeight = 15.sp)
        }
        Text(status, color = if (granted) MiraTokens.system else MiraTokens.textSecondary, fontSize = 11.sp)
    }
}

@Composable
private fun MoreFeatureRow(title: String, status: String, description: String) {
    Column(Modifier.fillMaxWidth().padding(vertical = 12.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text(title, color = MiraTokens.textPrimary, fontSize = 15.sp, fontWeight = FontWeight.Medium)
            Text(status, color = MiraTokens.textSecondary, fontSize = 11.sp)
        }
        Spacer(Modifier.height(4.dp))
        Text(description, color = MiraTokens.textSecondary, fontSize = 12.sp, lineHeight = 17.sp)
        Spacer(Modifier.height(12.dp))
        HorizontalDivider(color = MiraTokens.border, thickness = 0.7.dp)
    }
}

@Composable
private fun Modifier.miraFocusRing(): Modifier {
    var focused by remember { mutableStateOf(false) }
    return this.onFocusChanged { focused = it.isFocused }
        .then(if (focused) Modifier.border(2.dp, MiraTokens.system, RoundedCornerShape(8.dp)) else Modifier)
}
