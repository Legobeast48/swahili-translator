package com.jlegg.sikiliza

import android.Manifest
import android.annotation.SuppressLint
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

private val Orange = Color(0xFFFF6D00)
private val Cyan = Color(0xFF00B8D4)
private val Green = Color(0xFF00C853)
private val Red = Color(0xFFD50000)
private val DeepBlue = Color(0xFF0D47A1)
private val Purple = Color(0xFF7B1FA2)
private val Yellow = Color(0xFFFFD600)

private val AppColors = lightColorScheme(
    primary = Orange,
    onPrimary = Color.White,
    secondary = Cyan,
    tertiary = Green,
    background = Color(0xFFFFF8F0),
    surface = Color.White,
    error = Red,
)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(colorScheme = AppColors) {
                App()
            }
        }
    }
}

@Composable
fun App() {
    var screen by rememberSaveable { mutableStateOf("main") }
    BackHandler(enabled = screen != "main") { screen = "main" }
    if (screen == "settings") {
        SettingsScreen(onBack = { screen = "main" })
    } else {
        MainScreen(onSettings = { screen = "settings" })
    }
}

private fun startTranslation(ctx: Context) {
    ContextCompat.startForegroundService(ctx, Intent(ctx, TranslateService::class.java))
}

private fun stopTranslation(ctx: Context) {
    ctx.startService(Intent(ctx, TranslateService::class.java).setAction(TranslateService.ACTION_STOP))
}

private fun shareTranscript(ctx: Context, entries: List<Entry>) {
    val text = entries.filter { it.error == null }
        .joinToString("\n\n") { "SW: ${it.swahili}\nEN: ${it.english}" }
    if (text.isBlank()) return
    val send = Intent(Intent.ACTION_SEND)
        .setType("text/plain")
        .putExtra(Intent.EXTRA_SUBJECT, "Sikiliza transcript")
        .putExtra(Intent.EXTRA_TEXT, text)
    ctx.startActivity(Intent.createChooser(send, "Share transcript"))
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainScreen(onSettings: () -> Unit) {
    val ctx = LocalContext.current
    val running by LiveState.running.collectAsStateWithLifecycle()
    val level by LiveState.level.collectAsStateWithLifecycle()
    val status by LiveState.status.collectAsStateWithLifecycle()
    val pending by LiveState.pending.collectAsStateWithLifecycle()
    val entries by LiveState.entries.collectAsStateWithLifecycle()

    var output by remember { mutableStateOf(AudioRoute.label(ctx)) }
    LaunchedEffect(Unit) {
        while (true) {
            output = AudioRoute.label(ctx)
            delay(2000)
        }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { granted ->
        if (granted[Manifest.permission.RECORD_AUDIO] == true) {
            startTranslation(ctx)
        } else {
            LiveState.status.value = "Sikiliza needs microphone permission to listen"
        }
    }

    val listState = rememberLazyListState()
    LaunchedEffect(entries.size) {
        if (entries.isNotEmpty()) listState.animateScrollToItem(entries.size - 1)
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Sikiliza", fontWeight = FontWeight.Bold, fontSize = 24.sp) },
                actions = {
                    IconButton(onClick = { shareTranscript(ctx, entries) }) {
                        Icon(Icons.Filled.Share, contentDescription = "Share transcript")
                    }
                    IconButton(onClick = { if (!running) LiveState.clear() }) {
                        Icon(Icons.Filled.Delete, contentDescription = "Clear screen")
                    }
                    IconButton(onClick = onSettings) {
                        Icon(Icons.Filled.Settings, contentDescription = "Settings")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = Orange,
                    titleContentColor = Color.White,
                    actionIconContentColor = Color.White,
                ),
            )
        },
        containerColor = MaterialTheme.colorScheme.background,
    ) { padding ->
        Column(
            Modifier
                .padding(padding)
                .fillMaxSize()
        ) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .background(DeepBlue)
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("🎧 $output", color = Color.White, fontSize = 16.sp, modifier = Modifier.weight(1f))
                if (pending > 0) {
                    Text("Translating $pending…", color = Yellow, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                }
            }

            if (entries.isEmpty()) {
                Box(
                    Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(24.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        "Connect your Bluetooth headphones, then press START.\n\n" +
                            "Sikiliza listens through the phone's microphone and speaks the " +
                            "English translation into your headphones after each pause.",
                        fontSize = 18.sp,
                        textAlign = TextAlign.Center,
                        color = Color(0xFF455A64),
                    )
                }
            } else {
                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    contentPadding = PaddingValues(12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    items(entries, key = { it.id }) { EntryCard(it) }
                }
            }

            LinearProgressIndicator(
                progress = { level },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(10.dp),
                color = Green,
                trackColor = Color(0xFFE0E0E0),
            )
            Text(
                status,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                fontSize = 16.sp,
                textAlign = TextAlign.Center,
                color = if (status.startsWith("Listening")) Green else Color(0xFF37474F),
                fontWeight = FontWeight.Medium,
            )
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Button(
                    onClick = {
                        if (running) {
                            stopTranslation(ctx)
                        } else if (!AppSettings.load(ctx).hasKey()) {
                            LiveState.status.value = "Add your API key in Settings first"
                            onSettings()
                        } else {
                            val perms = mutableListOf(Manifest.permission.RECORD_AUDIO)
                            if (Build.VERSION.SDK_INT >= 33) perms.add(Manifest.permission.POST_NOTIFICATIONS)
                            permissionLauncher.launch(perms.toTypedArray())
                        }
                    },
                    modifier = Modifier
                        .weight(2f)
                        .height(76.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = if (running) Red else Green),
                ) {
                    Text(if (running) "STOP" else "START", fontSize = 26.sp, fontWeight = FontWeight.Bold)
                }
                OutlinedButton(
                    onClick = { LiveState.commands.tryEmit(LiveState.Command.REPEAT_LAST) },
                    enabled = running && entries.any { it.error == null },
                    modifier = Modifier
                        .weight(1f)
                        .height(76.dp),
                ) {
                    Text("Repeat", fontSize = 18.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@Composable
fun EntryCard(e: Entry) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = if (e.error != null) Color(0xFFFFEBEE) else Color.White
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 3.dp),
    ) {
        Column(Modifier.padding(14.dp)) {
            if (e.error != null) {
                Text("⚠ ${e.error}", color = Red, fontSize = 16.sp)
            } else {
                Text(e.swahili, fontSize = 16.sp, color = Purple, fontStyle = FontStyle.Italic)
                Spacer(Modifier.height(6.dp))
                Text(e.english, fontSize = 22.sp, color = DeepBlue, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

// ---------------------------------------------------------------- Settings

@Composable
private fun SectionTitle(text: String) {
    Spacer(Modifier.height(18.dp))
    Text(text, fontSize = 20.sp, fontWeight = FontWeight.Bold, color = Orange)
    Spacer(Modifier.height(6.dp))
}

@Composable
private fun Hint(text: String) {
    Text(text, fontSize = 14.sp, color = Color(0xFF546E7A))
}

@Composable
private fun RadioRow(label: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = onClick)
        Text(label, fontSize = 17.sp)
    }
}

@Composable
private fun KeyField(label: String, value: String, onChange: (String) -> Unit) {
    OutlinedTextField(
        value = value,
        onValueChange = { onChange(it.trim()) },
        label = { Text(label) },
        singleLine = true,
        visualTransformation = PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
        modifier = Modifier.fillMaxWidth(),
    )
}

@SuppressLint("BatteryLife")
private fun requestIgnoreBatteryOptimisation(ctx: Context) {
    try {
        ctx.startActivity(
            Intent(android.provider.Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:${ctx.packageName}"))
        )
    } catch (e: Exception) {
        openAppDetails(ctx)
    }
}

private fun openHuaweiAppLaunch(ctx: Context) {
    val candidates = listOf(
        ComponentName("com.huawei.systemmanager", "com.huawei.systemmanager.startupmgr.ui.StartupNormalAppListActivity"),
        ComponentName("com.huawei.systemmanager", "com.huawei.systemmanager.optimize.process.ProtectActivity"),
    )
    for (c in candidates) {
        try {
            ctx.startActivity(Intent().setComponent(c).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            return
        } catch (e: Exception) {
            // try the next one
        }
    }
    openAppDetails(ctx)
}

private fun openAppDetails(ctx: Context) {
    try {
        ctx.startActivity(
            Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${ctx.packageName}"))
        )
    } catch (e: Exception) {
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current
    var s by remember { mutableStateOf(AppSettings.load(ctx)) }
    val update: (AppSettings) -> Unit = { n ->
        s = n
        AppSettings.save(ctx, n)
    }
    val tester = remember { Speaker(ctx) }
    DisposableEffect(Unit) {
        onDispose { tester.shutdown() }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Settings", fontWeight = FontWeight.Bold, fontSize = 22.sp) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = Orange,
                    titleContentColor = Color.White,
                    navigationIconContentColor = Color.White,
                ),
            )
        },
        containerColor = MaterialTheme.colorScheme.background,
    ) { padding ->
        Column(
            Modifier
                .padding(padding)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp)
        ) {
            Hint("Changes take effect the next time you press START.")

            SectionTitle("Translation service")
            RadioRow("Google Gemini (free, no card needed)", s.provider == Provider.GEMINI) {
                update(s.copy(provider = Provider.GEMINI))
            }
            RadioRow("Google Cloud Speech + Translate", s.provider == Provider.GOOGLE) {
                update(s.copy(provider = Provider.GOOGLE))
            }
            RadioRow("OpenAI", s.provider == Provider.OPENAI) {
                update(s.copy(provider = Provider.OPENAI))
            }
            Spacer(Modifier.height(8.dp))

            if (s.provider == Provider.GEMINI) {
                KeyField("Gemini API key", s.geminiKey) { update(s.copy(geminiKey = it)) }
                Spacer(Modifier.height(4.dp))
                Hint("Free key from aistudio.google.com (Get API key). The free tier has a daily limit.")
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = s.geminiModel,
                    onValueChange = { update(s.copy(geminiModel = it.trim())) },
                    label = { Text("Gemini model") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            } else if (s.provider == Provider.GOOGLE) {
                KeyField("Google Cloud API key", s.googleKey) { update(s.copy(googleKey = it)) }
                Spacer(Modifier.height(4.dp))
                Hint("The key needs the Cloud Speech-to-Text API and Cloud Translation API switched on.")
                SectionTitle("Swahili spoken in")
                RadioRow("Tanzania (sw-TZ)", s.swahiliLocale == "sw-TZ") { update(s.copy(swahiliLocale = "sw-TZ")) }
                RadioRow("Kenya (sw-KE)", s.swahiliLocale == "sw-KE") { update(s.copy(swahiliLocale = "sw-KE")) }
            } else {
                KeyField("OpenAI API key", s.openAiKey) { update(s.copy(openAiKey = it)) }
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = s.openAiTranscribeModel,
                    onValueChange = { update(s.copy(openAiTranscribeModel = it.trim())) },
                    label = { Text("Speech-to-text model") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = s.openAiTranslateModel,
                    onValueChange = { update(s.copy(openAiTranslateModel = it.trim())) },
                    label = { Text("Translation model") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            SectionTitle("English voice")
            RadioRow("British English", s.englishVoice == "en-GB") { update(s.copy(englishVoice = "en-GB")) }
            RadioRow("American English", s.englishVoice == "en-US") { update(s.copy(englishVoice = "en-US")) }
            Text("Speaking speed: ${"%.1f".format(s.speechRate)}×", fontSize = 17.sp)
            Slider(
                value = s.speechRate,
                onValueChange = { update(s.copy(speechRate = (it * 10).roundToInt() / 10f)) },
                valueRange = 0.7f..1.6f,
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Speak translations aloud", fontSize = 17.sp, modifier = Modifier.weight(1f))
                Switch(checked = s.speakAloud, onCheckedChange = { update(s.copy(speakAloud = it)) })
            }
            Spacer(Modifier.height(8.dp))
            Button(
                onClick = {
                    tester.configure(s.englishVoice, s.speechRate)
                    tester.speak("This is how the translations will sound in your headphones.")
                },
                colors = ButtonDefaults.buttonColors(containerColor = Cyan),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(56.dp),
            ) {
                Text("Test voice", fontSize = 18.sp, fontWeight = FontWeight.Bold)
            }

            SectionTitle("Listening")
            Text("Pause before translating: ${s.pauseMs} ms", fontSize = 17.sp)
            Slider(
                value = s.pauseMs.toFloat(),
                onValueChange = { update(s.copy(pauseMs = ((it / 50f).roundToInt() * 50))) },
                valueRange = 400f..1500f,
            )
            Hint("Shorter gives faster translations but may cut sentences in half.")
            Spacer(Modifier.height(10.dp))
            Text("Microphone sensitivity: ${(s.sensitivity * 100).roundToInt()}%", fontSize = 17.sp)
            Slider(
                value = s.sensitivity,
                onValueChange = { update(s.copy(sensitivity = (it * 20).roundToInt() / 20f)) },
                valueRange = 0f..1f,
            )
            Hint("Higher picks up quieter or more distant voices, but also more background noise.")

            SectionTitle("Huawei battery settings")
            Hint(
                "Huawei phones stop apps running in the background. Do both of these once, " +
                    "or translation will cut out when the screen turns off. In App launch, switch " +
                    "Sikiliza to 'Manage manually' and turn on all three options."
            )
            Spacer(Modifier.height(8.dp))
            Button(
                onClick = { requestIgnoreBatteryOptimisation(ctx) },
                modifier = Modifier.fillMaxWidth().height(52.dp),
            ) { Text("1. Allow background running", fontSize = 17.sp) }
            Spacer(Modifier.height(8.dp))
            Button(
                onClick = { openHuaweiAppLaunch(ctx) },
                modifier = Modifier.fillMaxWidth().height(52.dp),
            ) { Text("2. Open Huawei App launch", fontSize = 17.sp) }

            Spacer(Modifier.height(18.dp))
            HorizontalDivider()
            Spacer(Modifier.height(8.dp))
            Hint(
                "Transcripts are saved on the phone in Android/data/com.jlegg.sikiliza/files/transcripts " +
                    "(visible when the phone is connected to a laptop by USB)."
            )
            Spacer(Modifier.height(24.dp))
        }
    }
}
