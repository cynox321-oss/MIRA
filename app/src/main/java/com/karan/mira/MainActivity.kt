package com.karan.mira

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale

private const val MIRA_API_URL = "https://mira-ai-api.YOUR-SUBDOMAIN.workers.dev/chat"

private val Ink = Color(0xFF090B0E)
private val Panel = Color(0xFF15191F)
private val Muted = Color(0xFF929BA8)
private val Accent = Color(0xFF9BE7D2)

private data class MiraMessage(val role: String, val content: String)

class MainActivity : ComponentActivity() {
    private var speechResult by mutableStateOf("")

    private val microphonePermission = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted -> if (granted) startSpeechRecognition() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MiraApp(
                recognizedText = speechResult,
                onListen = {
                    if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO)
                        == PackageManager.PERMISSION_GRANTED) startSpeechRecognition()
                    else microphonePermission.launch(Manifest.permission.RECORD_AUDIO)
                },
                onRecognizedConsumed = { speechResult = "" }
            )
        }
    }

    private fun startSpeechRecognition() {
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            speechResult = "Speech recognition isn't available on this device."
            return
        }
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault())
            putExtra(RecognizerIntent.EXTRA_PROMPT, "Speak to MIRA")
        }
        try {
            startActivityForResult(intent, 41)
        } catch (_: Exception) {
            speechResult = "Couldn't open speech recognition."
        }
    }

    @Deprecated("Handled for compatibility with the system speech dialog")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == 41 && resultCode == RESULT_OK) {
            speechResult = data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
                ?.firstOrNull().orEmpty()
        }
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
            connection.outputStream.use { output ->
                output.write(payload.toString().toByteArray(Charsets.UTF_8))
            }

            val status = connection.responseCode
            val responseText = (if (status in 200..299) connection.inputStream else connection.errorStream)
                ?.bufferedReader()?.use { it.readText() }.orEmpty()
            val response = try {
                JSONObject(responseText)
            } catch (_: Exception) {
                throw IOException("MIRA received an unreadable response from its backend.")
            }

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
    onListen: () -> Unit,
    onRecognizedConsumed: () -> Unit
) {
    var input by remember { mutableStateOf("") }
    var selectedTab by remember { mutableStateOf("Home") }
    var isSending by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf("") }
    var activeModel by remember { mutableStateOf("") }
    val messages = remember { mutableStateListOf<MiraMessage>() }
    val scope = rememberCoroutineScope()

    LaunchedEffect(recognizedText) {
        if (recognizedText.isNotBlank()) {
            input = recognizedText
            onRecognizedConsumed()
        }
    }

    fun sendCurrentMessage() {
        val text = input.trim()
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

    MaterialTheme(colorScheme = darkColorScheme(
        background = Ink, surface = Panel, primary = Accent,
        onBackground = Color.White, onSurface = Color.White
    )) {
        Column(
            Modifier.fillMaxSize().background(
                Brush.verticalGradient(listOf(Color(0xFF111820), Ink, Ink))
            ).statusBarsPadding().navigationBarsPadding().padding(horizontal = 22.dp)
        ) {
            Row(Modifier.fillMaxWidth().padding(top = 18.dp, bottom = 26.dp),
                horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Column {
                    Text("MIRA", color = Color.White, fontSize = 25.sp, fontWeight = FontWeight.Bold, letterSpacing = 3.sp)
                    Text("YOUR PERSONAL AI", color = Muted, fontSize = 9.sp, letterSpacing = 2.sp)
                }
                Surface(color = Color(0xFF1C2928), shape = RoundedCornerShape(50)) {
                    Text("●  SYSTEM READY", color = Accent, fontSize = 10.sp, modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp))
                }
            }

            if (selectedTab == "Home" || selectedTab == "Chat") {
                LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    if (messages.isEmpty()) {
                        item {
                            Spacer(Modifier.height(8.dp))
                            Text("Good evening.", color = Muted, fontSize = 15.sp)
                            Text("What can I help\nwith today?", color = Color.White, fontSize = 34.sp,
                                lineHeight = 40.sp, fontWeight = FontWeight.SemiBold)
                            Spacer(Modifier.height(28.dp))
                            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                                Box(Modifier.size(190.dp).background(Color(0xFF152B2A), CircleShape), contentAlignment = Alignment.Center) {
                                    Box(Modifier.size(150.dp).background(Color(0xFF1C3B37), CircleShape), contentAlignment = Alignment.Center) {
                                        Box(Modifier.size(108.dp).background(Brush.radialGradient(listOf(Color(0xFFB9F5E5), Color(0xFF4D9B89))), CircleShape))
                                    }
                                }
                            }
                            Spacer(Modifier.height(18.dp))
                            Text("MIRA is ready when you are.", color = Muted, fontSize = 13.sp,
                                modifier = Modifier.fillMaxWidth(), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                            Spacer(Modifier.height(28.dp))
                            Text("QUICK ACTIONS", color = Muted, fontSize = 10.sp, letterSpacing = 2.sp)
                            Spacer(Modifier.height(12.dp))
                        }
                        items(listOf("Study assistant" to "Plan, revise and focus", "Device tools" to "Your phone, made simpler", "Research" to "Explore ideas and answers")) { item ->
                            Surface(color = Panel, shape = RoundedCornerShape(18.dp)) {
                                Row(Modifier.fillMaxWidth().padding(17.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Column(Modifier.weight(1f)) {
                                        Text(item.first, color = Color.White, fontWeight = FontWeight.Medium)
                                        Text(item.second, color = Muted, fontSize = 12.sp)
                                    }
                                    Text("↗", color = Accent, fontSize = 20.sp)
                                }
                            }
                        }
                    } else {
                        item {
                            Text("CONVERSATION", color = Muted, fontSize = 10.sp, letterSpacing = 2.sp)
                        }
                        items(messages) { message ->
                            val isUser = message.role == "user"
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = if (isUser) Arrangement.End else Arrangement.Start) {
                                Surface(
                                    color = if (isUser) Color(0xFF203B36) else Panel,
                                    shape = RoundedCornerShape(16.dp),
                                    modifier = Modifier.fillMaxWidth(0.92f)
                                ) {
                                    Column(Modifier.padding(14.dp)) {
                                        Text(if (isUser) "YOU" else "MIRA", color = Accent, fontSize = 9.sp, letterSpacing = 1.5.sp)
                                        Spacer(Modifier.height(5.dp))
                                        Text(message.content, color = Color.White, fontSize = 14.sp)
                                    }
                                }
                            }
                        }
                        if (isSending) {
                            item { Text("MIRA is thinking…", color = Accent, fontSize = 12.sp) }
                        }
                        if (errorMessage.isNotBlank()) {
                            item {
                                Surface(color = Color(0xFF382522), shape = RoundedCornerShape(12.dp)) {
                                    Text(errorMessage, color = Color(0xFFFFC1B8), fontSize = 12.sp,
                                        modifier = Modifier.fillMaxWidth().padding(12.dp))
                                }
                            }
                        }
                        if (activeModel.isNotBlank()) {
                            item { Text("Powered by $activeModel · Free-tier routing", color = Muted, fontSize = 10.sp) }
                        }
                    }
                }
            } else {
                Column(Modifier.weight(1f).fillMaxWidth(), verticalArrangement = Arrangement.Center) {
                    Text(selectedTab, color = Color.White, fontSize = 30.sp, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(8.dp))
                    Text("This area will be enabled in a future MIRA milestone.", color = Muted, fontSize = 14.sp)
                }
            }

            Surface(color = Panel, shape = RoundedCornerShape(22.dp), modifier = Modifier.fillMaxWidth().padding(bottom = 14.dp)) {
                Row(Modifier.padding(horizontal = 14.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    BasicTextField(value = input, onValueChange = { input = it },
                        modifier = Modifier.weight(1f).padding(vertical = 10.dp),
                        textStyle = androidx.compose.ui.text.TextStyle(color = Color.White, fontSize = 14.sp),
                        decorationBox = { inner ->
                            if (input.isEmpty()) Text("Ask MIRA anything...", color = Muted, fontSize = 14.sp)
                            inner()
                        })
                    TextButton(onClick = onListen, enabled = !isSending) { Text("🎙", fontSize = 19.sp) }
                    TextButton(onClick = { sendCurrentMessage() }, enabled = input.isNotBlank() && !isSending) {
                        Text(if (isSending) "…" else "↑", color = Accent, fontSize = 23.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }

            Row(Modifier.fillMaxWidth().padding(bottom = 10.dp), horizontalArrangement = Arrangement.SpaceAround) {
                listOf("Home", "Chat", "Activity", "Settings").forEach { tab ->
                    TextButton(onClick = { selectedTab = tab }) {
                        Text(tab, color = if (selectedTab == tab) Accent else Muted, fontSize = 12.sp)
                    }
                }
            }
        }
    }
}
