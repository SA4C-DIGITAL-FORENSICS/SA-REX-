package com.sa4c.sarex

import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts.CreateDocument
import androidx.activity.result.contract.ActivityResultContracts.OpenDocument
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

private val Blue = Color(0xFF3D8BFF)
private val Purple = Color(0xFFB14CFF)

class MainActivity : ComponentActivity() {
    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        if (state == null) cacheDir.listFiles()?.forEach { it.deleteRecursively() }
        val crash = File(filesDir, "crash.txt")
        if (crash.exists()) {
            val view = android.widget.TextView(this).apply {
                text = "আগেরবার অ্যাপ বন্ধ হয়েছিল। এই লেখাটি কপি করে পাঠান:\n\n" + crash.readText()
                setTextIsSelectable(true)
                setPadding(32, 96, 32, 96)
            }
            crash.delete()
            setContentView(android.widget.ScrollView(this).apply { addView(view) })
            return
        }
        setContent {
            MaterialTheme(darkColorScheme(primary = Blue, secondary = Purple,
                background = Color(0xFF070914), surface = Color(0xFF121627))) {
                Surface(Modifier.fillMaxSize()) { Box(Modifier.safeDrawingPadding()) { App() } }
            }
        }
    }
}

private val tools = listOf("📦 APK Analyzer", "🧩 DEX Classes", "🗂 APK Files", "🛡 Security Lab",
    "📄 Report Center", "📁 File Manager", "✏️ Smali Editor", "🎨 Resource Hub", "🔬 Binary Lab",
    "⚖️ Compare", "💻 Terminal", "🗄 Database")

@Composable
private fun App() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var result by remember { mutableStateOf<Result?>(null) }
    var screen by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("শুরু করতে একটি APK নির্বাচন করুন") }

    fun load(uri: Uri) = scope.launch {
        busy = true
        runCatching {
            withContext(Dispatchers.IO) {
                val file = File(context.cacheDir, "input.apk")
                context.contentResolver.openInputStream(uri)!!.use { i -> file.outputStream().use { i.copyLimited(it, 500L * 1024 * 1024) } }
                analyze(context, file)
            }
        }.onSuccess { result = it; screen = tools[0]; message = "Analysis সম্পন্ন" }
            .onFailure { result = null; message = "ব্যর্থ: ${it.message}" }
        busy = false
    }
    val pick = rememberLauncherForActivityResult(OpenDocument()) { it?.let(::load) }
    val save = rememberLauncherForActivityResult(CreateDocument("application/octet-stream")) { uri ->
        if (uri != null) scope.launch(Dispatchers.IO) {
            val ok = runCatching { context.contentResolver.openOutputStream(uri)!!.use { val r = result!!
                val name = android.provider.OpenableColumns.DISPLAY_NAME
                val file = context.contentResolver.query(uri, arrayOf(name), null, null, null)?.use { q -> if (q.moveToFirst()) q.getString(0) else "" }.orEmpty()
                it.write((if (file.endsWith(".html")) htmlReport(r) else if (file.endsWith(".json")) jsonReport(r) else r.report()).toByteArray()) } }.isSuccess
            withContext(Dispatchers.Main) { message = if (ok) "Report সংরক্ষণ হয়েছে" else "Report সংরক্ষণ ব্যর্থ" }
        }
    }
    LaunchedEffect(Unit) {
        (context as? ComponentActivity)?.intent?.getStringExtra("apk")?.let { load(Uri.fromFile(File(it))) }
    }
    BackHandler(screen != null) { screen = null }

    Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(screen ?: "SA REX Tools", fontSize = 26.sp, fontWeight = FontWeight.Black)
        Text(message, color = Purple)
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        val current = screen
        if (current == null) {
            Column(Modifier.fillMaxWidth().background(Brush.linearGradient(listOf(Color(0xFF102A66), Color(0xFF3B1266))),
                RoundedCornerShape(18.dp)).padding(18.dp)) {
                Text("Your Ultimate Reverse Engineering Workstation", fontSize = 18.sp, fontWeight = FontWeight.Bold)
                Button({ pick.launch(arrayOf("*/*")) }, enabled = !busy) { Text("APK নির্বাচন করুন") }
            }
            LazyVerticalGrid(GridCells.Fixed(3), horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(tools) { tool ->
                    val ready = tools.indexOf(tool) < 5 || tool in extraTools || tool == "💻 Terminal"
                    Card({ if (tool == "💻 Terminal") context.startActivity(android.content.Intent(context, TerminalActivity::class.java))
                        else if (result != null || tool in extraTools) screen = tool else message = "আগে একটি APK নির্বাচন করুন" },
                        Modifier.height(92.dp), enabled = ready) {
                        Box(Modifier.fillMaxSize().padding(6.dp), Alignment.Center) {
                            Text(if (ready) tool else "$tool\n(আসছে)", textAlign = TextAlign.Center, fontSize = 13.sp)
                        }
                    }
                }
            }
        } else if (current in extraTools) {
            ExtraTool(current, result)
            TextButton({ screen = null }) { Text("← Home") }
        } else result?.let { r ->
            val lines = remember(r, current) { when (tools.indexOf(current)) {
                0 -> r.summary + "— Manifest —" + r.manifest.lines() + "— Permissions —" + r.permissions + "— Components —" + r.components
                1 -> r.classes
                2 -> r.files
                3 -> r.findings.ifEmpty { listOf("এই সীমিত পরীক্ষায় কিছু পাওয়া যায়নি; এটি নিরাপত্তার নিশ্চয়তা নয়") } + "— URLs —" + r.urls
                else -> listOf("TXT, HTML বা JSON report সংরক্ষণ করুন")
            } }
            var selected by remember(current) { mutableStateOf<String?>(null) }
            var query by remember(current) { mutableStateOf("") }
            val shown = remember(lines, query) { lines.filter { it.contains(query, true) } }
            val chosen = selected
            if (chosen != null) CodeView(chosen) { selected = null }
            else {
            if (current == tools[4]) Row { listOf("txt", "html", "json").forEach { x -> TextButton({ save.launch("sa-rex-report.$x") }) { Text(x.uppercase()) } } }
            else OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth(), label = { Text("খুঁজুন") }, singleLine = true)
            Box(Modifier.weight(1f)) {
                LazyColumn { items(shown) { Text(it, Modifier.fillMaxWidth().clickable(enabled = current == tools[1]) { selected = it }.padding(vertical = 4.dp), fontSize = 13.sp) } }
            }
            }
            TextButton({ screen = null }) { Text("← Home") }
        }
    }
}
