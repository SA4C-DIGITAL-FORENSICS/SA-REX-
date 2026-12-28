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
    var edit by remember { mutableStateOf<Triple<Int, String, ByteArray>?>(null) } // pane, name, content
    var input by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    var hidden by remember { mutableStateOf(false) }
    var info by remember { mutableStateOf("") }
    var dex by remember { mutableStateOf<Pair<Int, String>?>(null) }
    var chooser by remember { mutableStateOf<Pair<Int, Item>?>(null) }
    var hexMode by remember { mutableStateOf(false) }
    var axml by remember { mutableStateOf<Triple<Int, String, ByteArray>?>(null) }
    var valueMode by remember { mutableStateOf("axml") }
    var language by remember { mutableStateOf("bn") }
    var searchApk by remember { mutableStateOf<File?>(null) }
    var showApps by remember { mutableStateOf(false) }
    var tool by remember { mutableStateOf("") }
    var deep by remember { mutableStateOf(false) }
    var inContent by remember { mutableStateOf(false) }
    var hits by remember { mutableStateOf(emptyList<File>()) }
    var signApk by remember { mutableStateOf<File?>(null) }
    var selecting by remember { mutableStateOf(false) }
    val selected = remember { mutableStateListOf<String>() }
    var sort by remember { mutableIntStateOf(0) }
    val prefs = remember { c.getSharedPreferences("explorer", 0) }
    var marks by remember { mutableStateOf(prefs.getStringSet("marks", emptySet())!!.toList().sorted()) }
    var showMarks by remember { mutableStateOf(false) }
    var askDelete by remember { mutableStateOf(false) }
    val sessions = remember { mutableStateMapOf<Int, File>() } // pane -> original APK
    var leaving by remember { mutableStateOf<Pair<Int, Loc>?>(null) }
    var picture by remember { mutableStateOf<Pair<String, ByteArray>?>(null) }
    var renaming by remember { mutableStateOf(false) }
    var media by remember { mutableStateOf<File?>(null) }
    var cloning by remember { mutableStateOf<File?>(null) }
    var newId by remember { mutableStateOf("") }
    var mode by remember { mutableStateOf("644") }
    val tabs = remember { mutableStateListOf(Loc(root) to Loc(root)) }
    var tab by remember { mutableIntStateOf(0) }
    var pattern by remember { mutableStateOf("file_{n}") }
    fun dirty(i: Int) = sessions[i] != null && panes[i].zip?.lastModified() != CLEAN_STAMP
    fun nav(i: Int, to: Loc) {
        active = i
        if (sessions[i] != null && to.zip != panes[i].zip) {
            if (dirty(i)) { leaving = i to to; return }
            sessions.remove(i)
        }
        panes[i] = to
    }
    fun saveMarks(list: List<String>) { marks = list.distinct().sorted(); prefs.edit().putStringSet("marks", marks.toSet()).apply() }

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
        if (l.zip == null && file.extension.lowercase() in MEDIA_TYPES) { media = file; return }
        if (l.zip == null && file.extension.lowercase() in listOf("zip", "jar", "apks", "xapk", "apkm")) { panes[i] = l.copy(zip = file); return }
        chooser = i to item
    }
    fun editApk(i: Int, file: File) = work {
        val copy = File(c.cacheDir, "work$i/${file.nameWithoutExtension.removeSuffix("_mod")}_mod.apk")
        copy.parentFile!!.mkdirs()
        file.copyTo(copy, overwrite = true)
        copy.setLastModified(CLEAN_STAMP)
        sessions[i] = file
        panes[i] = panes[i].copy(zip = copy, inner = "")
    }
    fun leaveSaving(ownKey: Boolean) {
        val (i, to) = leaving ?: return
        leaving = null
        val original = sessions[i] ?: return
        val copy = panes[i].zip ?: return
        scope.launch {
            message = "সেভ হচ্ছে…"
            runCatching { withContext(Dispatchers.IO) {
                File(original.parentFile, copy.name).also { copy.copyTo(it, overwrite = true) }
            } }.onSuccess {
                sessions.remove(i); panes[i] = to; changed++
                message = "সেভ হয়েছে: ${it.name}"
                if (ownKey) signApk = it else apk = it // apk dialog offers INSTALL
            }.onFailure { message = "সেভ ব্যর্থ: ${it.message}" }
        }
    }
    fun showTab(n: Int) {
        if (sessions.isNotEmpty()) { message = "আগে APK থেকে বের হন"; return }
        tabs[tab] = panes[0] to panes[1]
        tab = n
        panes[0] = tabs[n].first
        panes[1] = tabs[n].second
        selected.clear()
    }
    leaving?.let { (i, to) ->
        ExitApkDialog(onAuto = { leaveSaving(false) }, onOwnKey = { leaveSaving(true) },
            onDiscard = { sessions.remove(i); panes[i] = to; leaving = null }, onStay = { leaving = null })
    }
    media?.let { MediaDialog(it) { media = null } }
    cloning?.let { file ->
        AlertDialog(onDismissRequest = { cloning = null }, title = { Text("APK Clone") },
            text = { OutlinedTextField(newId, { newId = it.trim() }, label = { Text("নতুন package ID") }) },
            confirmButton = { TextButton({ cloning = null; work {
                val out = File(file.parentFile, "${file.nameWithoutExtension}_clone.apk")
                require(!out.exists()) { "${out.name} আগে থেকেই আছে" }
                val temp = File(c.cacheDir, "clone.apk")
                ApkTools.cloneApk(file, temp, newId)
                sign(temp, out); temp.delete()
            } }) { Text("Clone") } },
            dismissButton = { TextButton({ cloning = null }) { Text("বাতিল") } })
    }
    picture?.let { (name, data) -> ImageViewer(name, data) { picture = null } }
    fun openAs(i: Int, item: Item, kind: String) {
        chooser = null
        val l = panes[i]
        val limit = when (kind) { "arsc", "translate" -> 30L * 1024 * 1024; "axml" -> 4L * 1024 * 1024; "dex" -> 48L * 1024 * 1024; "hex" -> 8L * 1024 * 1024; "image" -> 16L * 1024 * 1024; else -> 3L * 1024 * 1024 }
        if (item.size > limit) { message = "এই editor-এর জন্য ফাইলটি বড় (সীমা ${limit / 1024} KB)"; return }
        work {
            val bytes = if (l.zip == null) File(l.dir, item.name).readBytes()
                else ZipFile(l.zip).use { z -> z.getInputStream(z.getEntry(l.inner + item.name)).use { s ->
                    java.io.ByteArrayOutputStream().also { s.copyLimited(it, limit) }.toByteArray() } }
            if (kind == "axml" || kind == "arsc" || kind == "translate") {
                valueMode = kind
                axml = Triple(i, item.name, bytes)
            } else if (kind == "dex") {
                require(bytes.size > 112 && String(bytes, 0, 4, Charsets.ISO_8859_1) == "dex\n") { "এটি DEX ফাইল নয়" }
                File(c.cacheDir, "edit.dex").writeBytes(bytes)
                dex = i to item.name
            } else if (kind == "image") {
                picture = item.name to bytes
            } else {
                if (kind == "text") {
                    require(0.toByte() !in bytes) { "Binary ফাইল। Hex Editor বেছে নিন" }
                    require(String(bytes, Charsets.UTF_8).toByteArray().contentEquals(bytes)) { "UTF-8 text নয়। Hex Editor বেছে নিন" }
                }
                hexMode = kind == "hex"
                edit = Triple(i, item.name, bytes)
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

    axml?.let { (i, name, data) ->
        XmlEditor({ when (valueMode) { "arsc" -> Arsc(data); "translate" -> Translation(data, language.trim()); else -> Axml(data) } }, onSave = { bytes ->
            val l = panes[i]
            if (l.zip == null) File(l.dir, File(name).nameWithoutExtension.removeSuffix("_mod") + "_mod." + File(name).extension).writeBytes(bytes)
            else panes[i] = l.copy(zip = repack(l.zip, l.inner + name, bytes, c.cacheDir))
            changed++
        }, onClose = { axml = null })
        return
    }

    if (tool == "plugins") {
        val chosen = selected.firstOrNull()?.let { File(it) } ?: panes[active].dir
        Plugins(File(root, "SA-REX/plugins"), chosen) { tool = ""; changed++ }
        return
    }
    if (tool == "remote") {
        Remote(panes[active].dir) { tool = ""; changed++ }
        return
    }

    if (tool == "ftp") {
        FtpScreen(panes[active].dir, selected.map { File(it) }) { tool = ""; changed++ }
        return
    }

    if (tool == "smb" || tool == "dav") {
        NetScreen(tool == "smb", panes[active].dir, selected.map { File(it) }) { tool = ""; changed++ }
        return
    }

    if (showApps) {
        InstalledApps(panes[active].dir) { showApps = false; changed++ }
        return
    }

    searchApk?.let { file ->
        DexSearch(file) { searchApk = null; changed++ }
        return
    }

    signApk?.let { file ->
        SignScreen(file, panes[1 - active].dir) { signApk = null; changed++ }
        return
    }

    edit?.let { (i, name, data) ->
        val save: (ByteArray) -> Unit = { bytes ->
            val l = panes[i]
            if (l.zip == null) File(l.dir, name).writeBytes(bytes)
            else panes[i] = l.copy(zip = repack(l.zip, l.inner + name, bytes, c.cacheDir))
            changed++
        }
        if (hexMode) HexEditor(data, save) { edit = null } else TextEditor(data, save) { edit = null }
        return
    }

    BackHandler(panes[active] != Loc(root) || dirty(0) || dirty(1)) {
        if (panes[active] != Loc(root)) nav(active, panes[active].up()) else active = 1 - active
    }
    Column(Modifier.fillMaxSize()) {
        Row { Text("SA REX v0.25", Modifier.weight(1f).padding(12.dp))
            TextButton({ c.startActivity(Intent(c, ShizukuActivity::class.java).putExtra("folder", panes[active].dir.path)) }) { Text("Root/Shizuku") }
            TextButton({ c.startActivity(Intent(c, TerminalActivity::class.java)) }) { Text("Terminal") }
            TextButton({ c.startActivity(Intent(c, MainActivity::class.java)) }) { Text("Tools") } }
        Text(panes[active].title.let { if (it.length > 48) "…" + it.takeLast(47) else it }, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 8.dp))
        if (message.isNotEmpty()) Text(message, fontSize = 12.sp, color = MaterialTheme.colorScheme.primary)
        Row(Modifier.horizontalScroll(rememberScrollState())) {
            tabs.indices.forEach { n ->
                FilterChip(n == tab, { showTab(n) }, { Text("Tab ${n + 1}") }, Modifier.padding(horizontal = 4.dp))
            }
            TextButton({ if (sessions.isEmpty()) { tabs.add(panes[0] to panes[1]); showTab(tabs.lastIndex) } else message = "আগে APK থেকে বের হন" }) { Text("+") }
            if (tabs.size > 1) TextButton({
                if (sessions.isEmpty()) {
                    tabs.removeAt(tab); tab = minOf(tab, tabs.lastIndex)
                    panes[0] = tabs[tab].first; panes[1] = tabs[tab].second; selected.clear()
                } else message = "আগে APK থেকে বের হন"
            }) { Text("✕") }
        }
        Row {
            OutlinedTextField(query, { query = it }, Modifier.weight(1f), label = { Text("এই ফোল্ডারে খুঁজুন") }, singleLine = true)
            TextButton({ hidden = !hidden }) { Text(if (hidden) "Hidden ✓" else "Hidden") }
        }
        Row(Modifier.horizontalScroll(rememberScrollState())) {
            fun batch(op: String) = work {
                val there = panes[1 - active]
                val here = panes[active]
                val target = if (op == "zip") here.dir.takeIf { here.zip == null } else there.dir.takeIf { there.zip == null }
                batchFiles(op, selected.map { File(it) }, target)
                selected.clear()
            }
            TextButton({ selecting = !selecting; selected.clear() }) { Text(if (selecting) "বাছাই ✓ (${selected.size})" else "বাছাই") }
            if (selecting) {
                TextButton({
                    val here = panes[active]
                    if (here.zip == null) {
                        val all = here.dir.listFiles().orEmpty().filter { hidden || !it.name.startsWith(".") }.map { it.path }
                        val rest = all - selected.toSet()
                        selected.clear(); selected.addAll(if (rest.isEmpty()) emptyList() else all)
                    }
                }) { Text("সব") }
                TextButton({ batch("copy") }) { Text("Copy →") }
                TextButton({ batch("move") }) { Text("Move →") }
                TextButton({ batch("zip") }) { Text("ZIP") }
                TextButton({ if (selected.isNotEmpty()) askDelete = true }) { Text("Delete") }
                TextButton({ if (selected.isNotEmpty()) renaming = true }) { Text("Rename") }
            }
            TextButton({ sort = (sort + 1) % 3 }) { Text("Sort: " + listOf("নাম", "আকার", "ধরন")[sort]) }
            TextButton({ showMarks = true }) { Text("★ Bookmark") }
            TextButton({ showApps = true }) { Text("Apps") }
            TextButton({ deep = true; hits = emptyList() }, enabled = panes[active].zip == null) { Text("গভীর সার্চ") }
            TextButton({ tool = "plugins" }) { Text("Plugins") }
            TextButton({ tool = "remote" }) { Text("SFTP") }
            TextButton({ tool = "ftp" }) { Text("FTP") }
            TextButton({ tool = "smb" }) { Text("SMB") }
            TextButton({ tool = "dav" }) { Text("WebDAV") }
            if (selecting && selected.size == 2) TextButton({
                val (a, b) = selected.map { File(it) }
                scope.launch { info = withContext(Dispatchers.IO) { runCatching { compareFiles(a, b) }.getOrElse { "ব্যর্থ: ${it.message}" } } }
            }) { Text("তুলনা") }
            if (panes[active].zip != null) TextButton({
                val here = panes[active]
                val target = panes[1 - active]
                work {
                    require(target.zip == null) { "অন্য পাশে সাধারণ ফোল্ডার খুলুন" }
                    ZipFile(here.zip!!).use { z ->
                        z.entries().asSequence().filter { !it.isDirectory && it.name.startsWith(here.inner) }.forEach { e ->
                            val out = File(target.dir, e.name.removePrefix(here.inner))
                            require(out.canonicalPath.startsWith(target.dir.canonicalPath + "/") && !out.exists()) { "রাখা যাবে না: ${out.name}" }
                            out.parentFile!!.mkdirs()
                            z.getInputStream(e).use { s -> out.outputStream().use { s.copyLimited(it, 500L * 1024 * 1024) } }
                        }
                    }
                }
            }) { Text("এই ফোল্ডার Extract →") }
        }
        if (askDelete) AlertDialog(onDismissRequest = { askDelete = false },
            title = { Text("${selected.size} টি স্থায়ীভাবে মুছবেন?") },
            text = { Text(selected.joinToString("\n") { File(it).name }, Modifier.heightIn(max = 240.dp).verticalScroll(rememberScrollState())) },
            confirmButton = { TextButton({ askDelete = false; work { batchFiles("delete", selected.map { File(it) }, null); selected.clear() } }) { Text("মুছুন") } },
            dismissButton = { TextButton({ askDelete = false }) { Text("বাতিল") } })
        if (renaming) AlertDialog(onDismissRequest = { renaming = false }, title = { Text("Batch rename (${selected.size})") },
            text = { OutlinedTextField(pattern, { pattern = it }, label = { Text("{n} = ক্রম, {name} = পুরোনো নাম") }) },
            confirmButton = { TextButton({ renaming = false; work {
                require('/' !in pattern && ("{n}" in pattern || "{name}" in pattern)) { "{n} বা {name} দিন" }
                val plan = selected.map { File(it) }.mapIndexed { n, f ->
                    val ext = if (f.isFile && f.extension.isNotEmpty()) "." + f.extension else ""
                    val old = if (ext.isEmpty()) f.name else f.nameWithoutExtension
                    f to File(f.parentFile, pattern.replace("{n}", "${n + 1}").replace("{name}", old) + ext)
                }
                require(plan.map { it.second.path }.toSet().size == plan.size && plan.none { it.second.exists() }) { "নাম মিলে যাচ্ছে" }
                plan.forEach { (from, to) -> require(from.renameTo(to)) { "${from.name} rename হয়নি" } }
                selected.clear()
            } }) { Text("Rename") } },
            dismissButton = { TextButton({ renaming = false }) { Text("বাতিল") } })
        if (showMarks) AlertDialog(onDismissRequest = { showMarks = false }, title = { Text("Bookmark") },
            text = { Column(Modifier.verticalScroll(rememberScrollState())) {
                marks.forEach { path -> Row {
                    TextButton({ nav(active, Loc(File(path))); showMarks = false }, Modifier.weight(1f)) { Text(path) }
                    TextButton({ saveMarks(marks - path) }) { Text("✕") }
                } }
            } },
            confirmButton = { TextButton({ saveMarks(marks + panes[active].dir.path) }) { Text("এই ফোল্ডার যোগ করুন") } })
        Row(Modifier.weight(1f)) {
            for (i in 0..1) {
                val l = panes[i]
                val items by produceState(emptyList<Item>(), l, changed, refresh) {
                    value = withContext(Dispatchers.IO) { runCatching { list(l) }.getOrDefault(emptyList()) }
                }
                LazyColumn(Modifier.weight(1f).fillMaxHeight().border(1.dp,
                    if (i == active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface)) {
                    item { Text("📁 ..", Modifier.fillMaxWidth().clickable { nav(i, l.up()) }.padding(10.dp)) }
                    val visible = items.filter { (hidden || !it.name.startsWith(".")) && (i != active || it.name.contains(query, true)) }
                    val ordered = when (sort) {
                        1 -> visible.sortedWith(compareBy<Item> { !it.folder }.thenByDescending { it.size })
                        2 -> visible.sortedWith(compareBy<Item> { !it.folder }.thenBy { it.name.substringAfterLast('.', "").lowercase() })
                        else -> visible
                    }
                    items(ordered) { f ->
                        val path = File(l.dir, f.name).path
                        FileRow(f.name, f.folder, f.size, if (l.zip == null) File(path) else null, l.zip == null && path in selected, Modifier.fillMaxWidth()
                            .combinedClickable(onClick = {
                                if (selecting && l.zip == null) { active = i; if (!selected.remove(path)) selected.add(path) } else open(i, f)
                            }, onLongClick = { active = i; input = f.name; confirm = false; menu = i to f })
                            .padding(8.dp))
                        HorizontalDivider()
                    }
                }
            }
        }
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceEvenly) {
            TextButton({ nav(active, panes[active].up()) }) { Text("↑ উপরে") }
            TextButton({ input = ""; menu = active to Item("", true, 0) }) { Text("+ নতুন") }
            TextButton({
                val from = active
                nav(1 - from, if (sessions[from] != null) Loc(panes[from].dir) else panes[from])
                active = from
            }) { Text("⇄ Sync") }
        }
    }

    apk?.let { file ->
        AlertDialog(onDismissRequest = { apk = null }, title = { Text(file.name) },
            text = { Column(Modifier.verticalScroll(rememberScrollState())) {
                Text("আকার: ${file.length() / 1024} KB", fontSize = 12.sp)
                @Composable fun option(label: String, action: () -> Unit) =
                    FilledTonalButton({ apk = null; action() }, Modifier.fillMaxWidth()) { Text(label) }
                option("📂 VIEW / EDIT") { editApk(active, file) }
                option("📲 INSTALL") { runCatching { installApk(c, file) }.onFailure { message = "ব্যর্থ: ${it.message}" } }
                option("🧬 CLONE") { newId = ""; cloning = file }
                option("🔏 SIGN") { signApk = file }
                option("🔍 DEX SEARCH / REPLACE") { searchApk = file }
                option("📊 ANALYZE") { c.startActivity(Intent(c, MainActivity::class.java).putExtra("apk", file.path)) }
            } },
            confirmButton = { TextButton({ apk = null }) { Text("বাতিল") } })
    }

    if (info.isNotEmpty()) AlertDialog(onDismissRequest = { info = "" },
        text = { androidx.compose.foundation.text.selection.SelectionContainer { Text(info) } },
        confirmButton = { TextButton({ info = "" }) { Text("ঠিক আছে") } })

    // result goes beside the file, or to the other pane when the DEX is inside an APK
    fun convert(i: Int, f: Item, toJar: Boolean) {
        chooser = null
        work {
            val l = panes[i]
            val folder = if (l.zip == null) l.dir else panes[1 - i].also { require(it.zip == null) { "অন্য পাশে সাধারণ ফোল্ডার খুলুন" } }.dir
            require(f.size <= 48L * 1024 * 1024) { "DEX ফাইলটি বড়" }
            val bytes = if (l.zip == null) File(l.dir, f.name).readBytes()
                else ZipFile(l.zip).use { z -> z.getInputStream(z.getEntry(l.inner + f.name)).use { s ->
                    java.io.ByteArrayOutputStream().also { s.copyLimited(it, 48L * 1024 * 1024) }.toByteArray() } }
            val name = File(f.name).nameWithoutExtension
            val out = File(folder, if (toJar) "$name.jar" else "${name}_repaired.dex")
            require(!out.exists()) { "${out.name} আগে থেকেই আছে" }
            if (toJar) DexTools.toJar(bytes, out) else out.writeBytes(DexTools.repair(bytes))
        }
    }
    chooser?.let { (i, f) ->
        AlertDialog(onDismissRequest = { chooser = null }, title = { Text("Open with… ${f.name}") },
            text = { Column {
                TextButton({ openAs(i, f, "axml") }) { Text("Manifest / Binary XML Editor") }
                TextButton({ openAs(i, f, "arsc") }) { Text("ARSC Editor (string/color/array/style)") }
                if (f.name.endsWith(".arsc", true)) {
                    OutlinedTextField(language, { language = it }, label = { Text("ভাষার code (bn, hi, en)") }, singleLine = true)
                    TextButton({ openAs(i, f, "translate") }) { Text("Translation mode") }
                }
                TextButton({ openAs(i, f, "text") }) { Text("Text Editor") }
                if (f.name.substringAfterLast('.').lowercase() in IMAGE_TYPES)
                    TextButton({ openAs(i, f, "image") }) { Text("Image Viewer") }
                TextButton({ openAs(i, f, "hex") }) { Text("Hex Editor") }
                TextButton({ openAs(i, f, "dex") }) { Text("Dex / Smali Editor") }
                if (f.name.endsWith(".dex", true)) {
                    TextButton({ convert(i, f, false) }) { Text("DEX Repair (header)") }
                    TextButton({ convert(i, f, true) }) { Text("DEX → JAR") }
                }
            } },
            confirmButton = { TextButton({ chooser = null }) { Text("বাতিল") } })
    }

    if (deep) AlertDialog(onDismissRequest = { deep = false }, title = { Text("সব subfolder-এ খুঁজুন") },
        text = { Column {
            OutlinedTextField(query, { query = it }, singleLine = true)
            Row { Checkbox(inContent, { inContent = it }); Text("ফাইলের ভেতরের লেখা", Modifier.padding(top = 12.dp)) }
            if (message.isNotEmpty()) Text(message, fontSize = 12.sp)
            LazyColumn(Modifier.heightIn(max = 280.dp)) {
                items(hits) { hit ->
                    Text(hit.path, Modifier.fillMaxWidth().clickable {
                        nav(active, Loc(hit.parentFile!!))
                        query = hit.name
                        deep = false
                    }.padding(6.dp), fontSize = 12.sp)
                }
            }
        } },
        confirmButton = { TextButton({
            val dir = panes[active].dir
            work { hits = deepSearch(dir, query, inContent) }
        }) { Text("খুঁজুন") } },
        dismissButton = { TextButton({ deep = false }) { Text("বন্ধ") } })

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
        AlertDialog(onDismissRequest = { menu = null }, title = { Text(f.name.ifEmpty { "নতুন" }) },
            text = { Column(Modifier.verticalScroll(rememberScrollState())) {
                if (l.zip == null) {
                    OutlinedTextField(input, { input = it }, label = { Text("নাম") })
                    TextButton({ done {
                        val to = File(l.dir, input)
                        require(input.isNotBlank() && '/' !in input && !to.exists()) { "এই নাম ব্যবহার করা যাবে না" }
                        require(if (f.name.isEmpty()) to.mkdir() else src.renameTo(to)) { "করা যায়নি" }
                    } }) { Text(if (f.name.isEmpty()) "তৈরি করুন" else "Rename") }
                }
                if (f.name.isEmpty() && l.zip == null) TextButton({ done {
                    require(input.isNotBlank() && '/' !in input && File(l.dir, input).createNewFile()) { "ফাইল তৈরি হয়নি" }
                } }) { Text("নতুন ফাইল") }
                if (l.zip != null && (f.name.isEmpty() || !f.folder)) {
                    if (f.name.isNotEmpty()) OutlinedTextField(input, { input = it }, label = { Text("নতুন নাম") })
                    else OutlinedTextField(input, { input = it }, label = { Text("ফোল্ডারের নাম") })
                    TextButton({ done {
                        require(input.isNotBlank() && '/' !in input && input != "..") { "এই নাম ব্যবহার করা যাবে না" }
                        val extra = if (f.name.isEmpty()) mapOf("${l.inner}$input/" to ByteArray(0))
                            else mapOf(l.inner + input to ZipFile(l.zip).use { z -> z.getInputStream(z.getEntry(l.inner + f.name)).use { it.readBytes() } })
                        panes[i] = l.copy(zip = repack(l.zip, if (f.name.isEmpty()) "" else l.inner + f.name, null, c.cacheDir, extra))
                    } }) { Text(if (f.name.isEmpty()) "ভেতরে ফোল্ডার তৈরি" else "Rename") }
                }
                if (f.name.isNotEmpty()) {
                    TextButton({
                        c.getSystemService(android.content.ClipboardManager::class.java)
                            .setPrimaryClip(android.content.ClipData.newPlainText("path", if (l.zip == null) src.path else l.inner + f.name))
                        menu = null
                    }) { Text("Path কপি") }
                    if (l.zip == null && !f.folder) Row {
                        fun send(action: String) {
                            menu = null
                            runCatching {
                                val uri = androidx.core.content.FileProvider.getUriForFile(c, c.packageName + ".files", src)
                                val type = android.webkit.MimeTypeMap.getSingleton().getMimeTypeFromExtension(src.extension.lowercase()) ?: "*/*"
                                val intent = Intent(action)
                                if (action == Intent.ACTION_SEND) intent.setType(type).putExtra(Intent.EXTRA_STREAM, uri)
                                else intent.setDataAndType(uri, type)
                                c.startActivity(Intent.createChooser(intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), f.name))
                            }.onFailure { message = "ব্যর্থ: ${it.message}" }
                        }
                        TextButton({ send(Intent.ACTION_VIEW) }) { Text("অন্য app-এ খুলুন") }
                        TextButton({ send(Intent.ACTION_SEND) }) { Text("Share") }
                    }
                    if (l.zip == null && !f.folder && src.extension.lowercase() in listOf("zip", "apk", "jar", "apks", "xapk"))
                        TextButton({ done { unzipAll(src, panes[1 - i].also { require(it.zip == null) { "অন্য পাশে সাধারণ ফোল্ডার খুলুন" } }.dir) } }) { Text("সব Extract →") }
                    if (l.zip == null && !f.folder && src.extension.lowercase() in listOf("apks", "xapk", "apkm", "zip"))
                        TextButton({ done { mergeSplits(src, c.cacheDir) } }) { Text("Split APK merge") }
                    if (l.zip == null) Row {
                        OutlinedTextField(mode, { mode = it }, Modifier.width(100.dp), label = { Text("chmod") }, singleLine = true)
                        TextButton({ done { android.system.Os.chmod(src.path, mode.toInt(8)) } }) { Text("Permission বদলান") }
                    }
                    if (l.zip == null && f.folder && panes[1 - i].zip != null) TextButton({ done {
                        val other = panes[1 - i]
                        val files = src.walkTopDown().filter { it.isFile }.toList()
                        require(files.isNotEmpty() && files.sumOf { it.length() } <= 50L * 1024 * 1024) { "ফোল্ডার খালি বা 50 MB-র বেশি" }
                        val extra = files.associate { other.inner + it.relativeTo(src.parentFile!!).invariantSeparatorsPath to it.readBytes() }
                        panes[1 - i] = other.copy(zip = repack(other.zip!!, "", null, c.cacheDir, extra))
                    } }) { Text("ফোল্ডার APK/ZIP-এ যোগ করুন →") }
                    if (l.zip == null && !f.folder && panes[1 - i].zip != null) TextButton({ done {
                        val other = panes[1 - i]
                        require(src.length() <= 50L * 1024 * 1024) { "50 MB-র বেশি ফাইল যোগ করা যাবে না" }
                        val entry = other.inner + f.name
                        ZipFile(other.zip!!).use { require(it.getEntry(entry) == null) { "একই নামে ফাইল আছে" } }
                        panes[1 - i] = other.copy(zip = repack(other.zip!!, entry, src.readBytes(), c.cacheDir))
                    } }) { Text("APK/ZIP-এ যোগ করুন →") }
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

private fun compareFiles(a: File, b: File): String {
    require(a.isFile && b.isFile && a.length() <= 2_000_000 && b.length() <= 2_000_000) { "2 MB পর্যন্ত দুটি ফাইল বাছুন" }
    val x = a.readBytes()
    val y = b.readBytes()
    if (x.contentEquals(y)) return "দুটি ফাইল হুবহু এক"
    val first = String(x).lines()
    val second = String(y).lines()
    val different = (0 until maxOf(first.size, second.size)).filter { first.getOrNull(it) != second.getOrNull(it) }
    return "${different.size} টি লাইন আলাদা\n" + different.take(30).joinToString("\n") {
        "${it + 1}: - ${first.getOrNull(it)?.take(80) ?: ""}\n${it + 1}: + ${second.getOrNull(it)?.take(80) ?: ""}"
    }
}
