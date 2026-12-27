package com.macky.ai

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.launch
import java.util.Locale

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(
                colorScheme = darkColorScheme(
                    primary = Color(0xFF00E5FF),
                    background = Color(0xFF050B14),
                    surface = Color(0xFF0C1A2B)
                )
            ) {
                ChatScreen()
            }
        }
    }
}

data class Msg(val fromUser: Boolean, val text: String)

@Composable
fun Orb(active: Boolean) {
    val transition = rememberInfiniteTransition(label = "orb")
    val pulse by transition.animateFloat(
        initialValue = 0.9f,
        targetValue = if (active) 1.12f else 1.0f,
        animationSpec = infiniteRepeatable(tween(900), RepeatMode.Reverse),
        label = "pulse"
    )
    Canvas(Modifier.size(150.dp).graphicsLayer { scaleX = pulse; scaleY = pulse }) {
        drawCircle(brush = Brush.radialGradient(
            colors = listOf(Color(0xFF9CF6FF), Color(0xFF00A8E8), Color.Transparent),
            radius = size.minDimension / 2f
        ))
        drawCircle(color = Color(0xFF00E5FF), radius = size.minDimension / 4f, style = Stroke(width = 4f))
    }
}

@Composable
fun ChatScreen() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val messages = remember {
        mutableStateListOf(
            Msg(false, "Hello, I'm MACKY. Type or tap Mic. Time, date and simple math work offline. " +
                "Add a Gemini API key in Settings for full answers.")
        )
    }
    var input by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var listening by remember { mutableStateOf(false) }
    var speakOn by remember { mutableStateOf(true) }
    var showSettings by remember { mutableStateOf(false) }
    val listState = rememberLazyListState()

    val ttsRef = remember { arrayOfNulls<TextToSpeech>(1) }
    DisposableEffect(Unit) {
        ttsRef[0] = TextToSpeech(ctx) { _ -> }
        onDispose { ttsRef[0]?.shutdown() }
    }

    val recognizer = remember {
        if (SpeechRecognizer.isRecognitionAvailable(ctx)) SpeechRecognizer.createSpeechRecognizer(ctx) else null
    }
    DisposableEffect(Unit) { onDispose { recognizer?.destroy() } }

    fun reply(text: String) {
        messages.add(Msg(false, text))
        if (speakOn) ttsRef[0]?.let {
            it.language = if (Settings.hindi(ctx)) Locale.forLanguageTag("hi-IN") else Locale.US
            it.speak(text, TextToSpeech.QUEUE_FLUSH, null, "macky")
        }
    }

    fun send(text: String) {
        val q = text.trim()
        if (q.isEmpty() || busy) return
        messages.add(Msg(true, q))
        input = ""
        Commands.route(ctx, q)?.let { reply(it); return }
        Offline.answer(q)?.let { reply(it); return }
        val key = Settings.apiKey(ctx)
        if (key.isBlank()) {
            reply("No Gemini API key yet. Open Settings to add one for full answers.")
            return
        }
        val history = messages.dropWhile { !it.fromUser }.map { (if (it.fromUser) "user" else "model") to it.text }
        busy = true
        scope.launch {
            val out = runCatching { Gemini.ask(key, Settings.model(ctx), history, Settings.hindi(ctx)) }
            busy = false
            reply(out.getOrElse { "Gemini couldn't answer (${it.message ?: "unknown error"}). Check your key, model and connection." })
        }
    }

    fun startListening() {
        val r = recognizer
        if (r == null) {
            reply("Speech recognition is not available on this device.")
            return
        }
        r.setRecognitionListener(object : RecognitionListener {
            override fun onResults(results: Bundle?) {
                listening = false
                val text = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
                if (text.isNotBlank()) send(text)
            }
            override fun onError(error: Int) {
                listening = false
                reply("I didn't catch that (error $error). Try again or type your message.")
            }
            override fun onReadyForSpeech(params: Bundle?) {}
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() {}
            override fun onPartialResults(partialResults: Bundle?) {}
            override fun onEvent(eventType: Int, params: Bundle?) {}
        })
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE, if (Settings.hindi(ctx)) "hi-IN" else "en-US")
        listening = true
        r.startListening(intent)
    }

    val micPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) startListening()
        else reply("Microphone permission was denied. You can still type to me.")
    }

    LaunchedEffect(messages.size) {
        if (messages.isNotEmpty()) listState.animateScrollToItem(messages.size - 1)
    }

    Column(
        Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(Color(0xFF050B14), Color(0xFF0A1F33))))
            .padding(12.dp)
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("MACKY AI", style = MaterialTheme.typography.titleLarge, color = Color(0xFF00E5FF))
            Spacer(Modifier.weight(1f))
            TextButton(onClick = { speakOn = !speakOn }) { Text(if (speakOn) "Voice: on" else "Voice: off") }
            TextButton(onClick = { showSettings = true }) { Text("Settings") }
        }
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            Orb(active = listening || busy)
            Text(
                when { listening -> "Listening…"; busy -> "Thinking…"; else -> "Ready" },
                style = MaterialTheme.typography.bodySmall
            )
        }

        LazyColumn(
            state = listState,
            modifier = Modifier.weight(1f).fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(messages) { m ->
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = if (m.fromUser) Arrangement.End else Arrangement.Start
                ) {
                    Surface(
                        color = if (m.fromUser) Color(0xFF0E3A52) else Color(0xFF0C1A2B),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth(0.85f)
                    ) {
                        Text(m.text, Modifier.padding(12.dp))
                    }
                }
            }
        }

        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = input,
                onValueChange = { input = it },
                modifier = Modifier.weight(1f),
                placeholder = { Text("Ask MACKY…") },
                singleLine = true
            )
            Spacer(Modifier.width(6.dp))
            Button(onClick = { send(input) }) { Text("Send") }
        }
        Row(Modifier.fillMaxWidth().padding(top = 6.dp)) {
            OutlinedButton(
                onClick = {
                    val granted = ContextCompat.checkSelfPermission(ctx, Manifest.permission.RECORD_AUDIO) ==
                        PackageManager.PERMISSION_GRANTED
                    if (granted) startListening() else micPermission.launch(Manifest.permission.RECORD_AUDIO)
                },
                enabled = !listening
            ) { Text("Mic (speak)") }
        }
    }

    if (showSettings) {
        var key by remember { mutableStateOf(Settings.apiKey(ctx)) }
        var model by remember { mutableStateOf(Settings.model(ctx)) }
        var hindi by remember { mutableStateOf(Settings.hindi(ctx)) }
        AlertDialog(
            onDismissRequest = { showSettings = false },
            title = { Text("MACKY settings") },
            text = {
                Column {
                    OutlinedTextField(
                        value = key,
                        onValueChange = { key = it },
                        label = { Text("Gemini API key") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation()
                    )
                    OutlinedTextField(
                        value = model,
                        onValueChange = { model = it },
                        label = { Text("Gemini model") },
                        singleLine = true
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Hindi replies and speech")
                        Spacer(Modifier.weight(1f))
                        Switch(checked = hindi, onCheckedChange = { hindi = it })
                    }
                    Text(
                        "The key is stored encrypted on this device. Get a key at aistudio.google.com. " +
                            "Chats stay in memory and are cleared when the app closes.",
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    Settings.setApiKey(ctx, key)
                    Settings.setModel(ctx, model)
                    Settings.setHindi(ctx, hindi)
                    showSettings = false
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { showSettings = false }) { Text("Cancel") } }
        )
    }
}
