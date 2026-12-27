package com.sa4c.sarex

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.*
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.*
import java.io.File
import java.util.zip.ZipFile

private data class Loc(val dir: File, val zip: File? = null, val inner: String = "") {
    val title get() = zip?.let { "${it.name}/$inner" } ?: dir.path
    fun up() = when {
        zip == null -> copy(dir = dir.parentFile?.takeIf { it.canRead() } ?: dir)
        inner.isEmpty() -> Loc(dir)
        else -> copy(inner = inner.dropLast(1).substringBeforeLast('/', "").let { if (it.isEmpty()) "" else "$it/" })
    }
}
private data class Item(val name: String, val folder: Boolean, val size: Long)

private fun list(l: Loc): List<Item> = (if (l.zip == null)
    l.dir.listFiles().orEmpty().map { Item(it.name, it.isDirectory, it.length()) }
else ZipFile(l.zip).use { z ->
    z.entries().asSequence().filter { it.name.startsWith(l.inner) && it.name != l.inner }.map {
        val rest = it.name.removePrefix(l.inner)
        Item(rest.substringBefore('/'), '/' in rest, it.size)
    }.distinctBy { it.name }.toList()
}).sortedWith(compareBy<Item> { !it.folder }.thenBy { it.name.lowercase() })

class ExplorerActivity : ComponentActivity() {
    private var refresh by mutableIntStateOf(0)

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        if (File(filesDir, "crash.txt").exists()) startActivity(Intent(this, MainActivity::class.java))
        if (Build.VERSION.SDK_INT < 30) requestPermissions(arrayOf(Manifest.permission.WRITE_EXTERNAL_STORAGE), 1)
        setContent { MaterialTheme(darkColorScheme()) { Surface(Modifier.fillMaxSize()) {
            Box(Modifier.safeDrawingPadding()) { Explorer(refresh) }
        } } }
    }

    override fun onResume() { super.onResume(); refresh++ }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Explorer(refresh: Int) {
    val c = LocalContext.current
    val scope = rememberCoroutineScope()
    val root = Environment.getExternalStorageDirectory()
    val panes = remember { mutableStateListOf(Loc(root), Loc(root)) }
    var active by remember { mutableIntStateOf(0) }
    var changed by remember { mutableIntStateOf(0) }
    var message by remember { mutableStateOf("") }
    var menu by remember { mutableStateOf<Pair<Int, Item>?>(null) }
    var apk by remember { mutableStateOf<File?>(null) }
    var edit by remember { mutableStateOf<Pair<Int, String>?>(null) } // pane, entry or file name
    var text by remember { mutableStateOf("") }
    var input by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    var hidden by remember { mutableStateOf(false) }
    var info by remember { mutableStateOf("") }
    var dex by remember { mutableStateOf<Pair<Int, String>?>(null) }
    var chooser by remember { mutableStateOf<Pair<Int, Item>?>(null) }
    var hexMode by remember { mutableStateOf(false) }

    fun work(block: () -> Unit) = scope.launch {
        message = "কাজ চলছে…"
        message = withContext(Dispatchers.IO) { runCatching(block).fold({ "" }, { "ব্যর্থ: ${it.message}" }) }
        changed++
    }
    fun open(i: Int, item: Item) {
        active = i
        val l = panes[i]
        val file = File(l.dir, item.name)
        if (item.folder) { panes[i] = if (l.zip == null) Loc(file) else l.copy(inner = l.inner + item.name + "/"); return }
        if (l.zip == null && file.extension.lowercase() == "apk") { apk = file; return }
        if (l.zip == null && file.extension.lowercase() in listOf("zip", "jar", "apks", "xapk")) { panes[i] = l.copy(zip = file); return }
        chooser = i to item
    }
    fun openAs(i: Int, item: Item, kind: String) {
        chooser = null
        val l = panes[i]
        val limit = when (kind) { "dex" -> 48L * 1024 * 1024; "hex" -> 32_768L; else -> 300_000L }
        if (item.size > limit) { message = "এই editor-এর জন্য ফাইলটি বড় (সীমা ${limit / 1024} KB)"; return }
        work {
            val bytes = if (l.zip == null) File(l.dir, item.name).readBytes()
                else ZipFile(l.zip).use { z -> z.getInputStream(z.getEntry(l.inner + item.name)).use { s ->
                    java.io.ByteArrayOutputStream().also { s.copyLimited(it, limit) }.toByteArray() } }
            if (kind == "dex") {
                require(bytes.size > 112 && String(bytes, 0, 4, Charsets.ISO_8859_1) == "dex\n") { "এটি DEX ফাইল নয়" }
                File(c.cacheDir, "edit.dex").writeBytes(bytes)
                dex = i to item.name
            } else {
                if (kind == "hex") {
                    text = bytes.toList().chunked(8).joinToString("\n") { row -> row.joinToString(" ") { "%02X".format(it) } }
                } else {
                    require(0.toByte() !in bytes) { "Binary ফাইল। Hex Editor বেছে নিন" }
                    text = bytes.toString(Charsets.UTF_8)
                    require(text.toByteArray().contentEquals(bytes)) { "UTF-8 text নয়। Hex Editor বেছে নিন" }
                }
                hexMode = kind == "hex"
                edit = i to item.name
            }
        }
    }

    if (Build.VERSION.SDK_INT >= 30 && refresh >= 0 && !Environment.isExternalStorageManager()) {
        Column(Modifier.padding(24.dp)) {
            Text("File manager চালাতে \"All files access\" অনুমতি দরকার।")
            Button({ c.startActivity(Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:${c.packageName}"))) }) { Text("অনুমতি দিন") }
        }
        return
    }

    dex?.let { (i, name) ->
        DexEditor(File(c.cacheDir, "edit.dex"), onSave = { bytes ->
            val l = panes[i]
            if (l.zip == null) File(l.dir, name.removeSuffix(".dex").removeSuffix("_mod") + "_mod.dex").writeBytes(bytes)
            else panes[i] = l.copy(zip = repack(l.zip, l.inner + name, bytes, c.cacheDir))
            changed++
        }, onClose = { dex = null })
        return
    }

    val editing = edit
    if (editing != null) {
        BackHandler { edit = null }
        Column(Modifier.fillMaxSize()) {
            Row { TextButton({ edit = null }) { Text("✕ বন্ধ") }
                TextButton({
                    val (i, name) = editing
                    val l = panes[i]
                    work {
                        val data = if (hexMode) {
                            val digits = text.filterNot { it.isWhitespace() }
                            require(digits.length % 2 == 0 && digits.all { Character.digit(it, 16) >= 0 }) { "ভুল hex: প্রতি byte-এ দুটি অক্ষর (0-9, A-F)" }
                            digits.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
                        } else text.toByteArray()
                        if (l.zip == null) File(l.dir, name).writeBytes(data)
                        else panes[i] = l.copy(zip = repack(l.zip, l.inner + name, data, c.cacheDir))
                        edit = null
                    }
                }) { Text("💾 Save") } }
            Text("${editing.second}  $message", fontSize = 12.sp)
            OutlinedTextField(text, { text = it }, Modifier.fillMaxSize())
        }
        return
    }

    BackHandler(panes[active] != Loc(root)) { panes[active] = panes[active].up() }
    Column(Modifier.fillMaxSize()) {
        Row { Text("SA REX v0.8", Modifier.weight(1f).padding(12.dp))
            TextButton({ c.startActivity(Intent(c, TerminalActivity::class.java)) }) { Text("Terminal") }
            TextButton({ c.startActivity(Intent(c, MainActivity::class.java)) }) { Text("Tools") } }
        Text(panes[active].title.let { if (it.length > 48) "…" + it.takeLast(47) else it }, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 8.dp))
        if (message.isNotEmpty()) Text(message, fontSize = 12.sp, color = MaterialTheme.colorScheme.primary)
        Row {
            OutlinedTextField(query, { query = it }, Modifier.weight(1f), label = { Text("এই ফোল্ডারে খুঁজুন") }, singleLine = true)
            TextButton({ hidden = !hidden }) { Text(if (hidden) "Hidden ✓" else "Hidden") }
        }
        Row(Modifier.weight(1f)) {
            for (i in 0..1) {
                val l = panes[i]
                val items by produceState(emptyList<Item>(), l, changed, refresh) {
                    value = withContext(Dispatchers.IO) { runCatching { list(l) }.getOrDefault(emptyList()) }
                }
                LazyColumn(Modifier.weight(1f).fillMaxHeight().border(1.dp,
                    if (i == active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface)) {
                    item { Text("📁 ..", Modifier.fillMaxWidth().clickable { active = i; panes[i] = l.up() }.padding(10.dp)) }
                    items(items.filter { (hidden || !it.name.startsWith(".")) && (i != active || it.name.contains(query, true)) }) { f ->
                        Text((if (f.folder) "📁 " else "📄 ") + f.name, fontSize = 12.sp, maxLines = 2, modifier = Modifier.fillMaxWidth()
                            .combinedClickable(onClick = { open(i, f) }, onLongClick = { active = i; input = f.name; confirm = false; menu = i to f })
                            .padding(8.dp))
                    }
                }
            }
        }
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceEvenly) {
            TextButton({ panes[active] = panes[active].up() }) { Text("↑ উপরে") }
            TextButton({ input = ""; menu = active to Item("", true, 0) }, enabled = panes[active].zip == null) { Text("+ ফোল্ডার") }
            TextButton({ panes[1 - active] = panes[active] }) { Text("⇄ Sync") }
        }
    }

    apk?.let { file ->
        AlertDialog(onDismissRequest = { apk = null }, title = { Text(file.name) },
            text = { Text("আকার: ${file.length() / 1024} KB\nভেতরের ফাইল বদলালে _mod.apk নামে নতুন signed কপি হবে।") },
            confirmButton = { TextButton({ panes[active] = panes[active].copy(zip = file); apk = null }) { Text("VIEW / EDIT") } },
            dismissButton = { TextButton({ c.startActivity(Intent(c, MainActivity::class.java).putExtra("apk", file.path)); apk = null }) { Text("ANALYZE") } })
    }

    if (info.isNotEmpty()) AlertDialog(onDismissRequest = { info = "" },
        text = { androidx.compose.foundation.text.selection.SelectionContainer { Text(info) } },
        confirmButton = { TextButton({ info = "" }) { Text("ঠিক আছে") } })

    chooser?.let { (i, f) ->
        AlertDialog(onDismissRequest = { chooser = null }, title = { Text("Open with… ${f.name}") },
            text = { Column {
                TextButton({ openAs(i, f, "text") }) { Text("Text Editor") }
                TextButton({ openAs(i, f, "hex") }) { Text("Hex Editor") }
                TextButton({ openAs(i, f, "dex") }) { Text("Dex / Smali Editor") }
            } },
            confirmButton = { TextButton({ chooser = null }) { Text("বাতিল") } })
    }

    menu?.let { (i, f) ->
        val l = panes[i]
        val src = File(l.dir, f.name)
        fun done(block: () -> Unit) { menu = null; work(block) }
        fun transfer(move: Boolean) = done {
            val to = File(panes[1 - i].dir, f.name)
            require(panes[1 - i].zip == null) { "অন্য পাশে সাধারণ ফোল্ডার খুলুন" }
            require(!to.exists()) { "একই নামে ফাইল আছে" }
            require(!(to.canonicalPath + "/").startsWith(src.canonicalPath + "/")) { "নিজের ভেতরে কপি করা যায় না" }
            src.copyRecursively(to)
            if (move) require(src.deleteRecursively()) { "পুরোনোটি মোছা যায়নি" }
        }
        AlertDialog(onDismissRequest = { menu = null }, title = { Text(f.name.ifEmpty { "নতুন ফোল্ডার" }) },
            text = { Column {
                if (l.zip == null) {
                    OutlinedTextField(input, { input = it }, label = { Text("নাম") })
                    TextButton({ done {
                        val to = File(l.dir, input)
                        require(input.isNotBlank() && '/' !in input && !to.exists()) { "এই নাম ব্যবহার করা যাবে না" }
                        require(if (f.name.isEmpty()) to.mkdir() else src.renameTo(to)) { "করা যায়নি" }
                    } }) { Text(if (f.name.isEmpty()) "তৈরি করুন" else "Rename") }
                }
                if (f.name.isNotEmpty()) {
                    if (l.zip != null && !f.folder) TextButton({ done {
                        require(panes[1 - i].zip == null) { "অন্য পাশে সাধারণ ফোল্ডার খুলুন" }
                        val to = File(panes[1 - i].dir, File(f.name).name)
                        require(f.name != ".." && !to.exists()) { "এই নামে রাখা যাবে না" }
                        ZipFile(l.zip).use { z -> z.getInputStream(z.getEntry(l.inner + f.name)).use { s ->
                            to.outputStream().use { s.copyLimited(it, 500L * 1024 * 1024) } } }
                    } }) { Text("Extract →") }
                    if (l.zip == null && !f.folder) TextButton({
                        menu = null
                        scope.launch {
                            info = withContext(Dispatchers.IO) { runCatching {
                                val md = java.security.MessageDigest.getInstance("SHA-256")
                                src.inputStream().use { s -> val b = ByteArray(65536); while (true) { val n = s.read(b); if (n < 0) break; md.update(b, 0, n) } }
                                "${src.path}\n${src.length()} byte\n${java.util.Date(src.lastModified())}\nSHA-256: " +
                                    md.digest().joinToString("") { "%02x".format(it) }
                            }.getOrElse { "পড়া যায়নি: ${it.message}" } }
                        }
                    }) { Text("তথ্য / SHA-256") }
                    if (l.zip == null) Row { TextButton({ transfer(false) }) { Text("Copy →") }
                        TextButton({ transfer(true) }) { Text("Move →") } }
                    if (l.zip == null || !f.folder) TextButton({
                        if (!confirm) confirm = true else done {
                            if (l.zip == null) require(src.deleteRecursively()) { "মোছা যায়নি" }
                            else panes[i] = l.copy(zip = repack(l.zip, l.inner + f.name, null, c.cacheDir))
                        }
                    }) { Text(if (confirm) "নিশ্চিত? মুছুন" else "Delete") }
                }
            } },
            confirmButton = { TextButton({ menu = null }) { Text("বাতিল") } })
    }
}
