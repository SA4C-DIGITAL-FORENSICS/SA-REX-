package com.sa4c.sarex

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.android.tools.smali.baksmali.Adaptors.ClassDefinition
import com.android.tools.smali.baksmali.BaksmaliOptions
import com.android.tools.smali.baksmali.formatter.BaksmaliWriter
import com.android.tools.smali.dexlib2.DexFileFactory
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.DexFile
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.*
import com.android.tools.smali.dexlib2.writer.io.FileDataStore
import com.android.tools.smali.dexlib2.writer.pool.DexPool
import com.android.tools.smali.smali.Smali
import com.android.tools.smali.smali.SmaliOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.StringWriter

private fun load(file: File): DexFile = DexFileFactory.loadDexFile(file, null)

private fun smaliOf(def: ClassDef): String {
    val out = StringWriter()
    BaksmaliWriter(out).use { ClassDefinition(BaksmaliOptions(), def).writeTo(it) }
    return out.toString()
}

// every (class -> method, referenced value) pair in the code
private fun refs(dex: DexFile): Sequence<Pair<String, Reference>> = sequence {
    for (c in dex.classes) for (m in c.methods) for (i in m.implementation?.instructions ?: emptyList()) {
        if (i is ReferenceInstruction) yield("${c.type}->${m.name}" to i.reference)
    }
}

private fun strings(dex: DexFile) = refs(dex).mapNotNull { (it.second as? StringReference)?.string }.distinct().sorted().toList()

private fun xref(dex: DexFile, target: String, isType: Boolean) = refs(dex).filter { (_, r) ->
    if (isType) (r as? TypeReference)?.type == target || (r as? MethodReference)?.definingClass == target ||
        (r as? FieldReference)?.definingClass == target
    else (r as? StringReference)?.string == target
}.map { it.first }.distinct().toList()

/** Assembles one edited class and writes the whole DEX again with it. */
private fun rebuild(dexFile: File, type: String, code: String, dir: File) {
    val source = File(dir, "one.smali").apply { writeText(code) }
    val one = File(dir, "one.dex")
    val options = SmaliOptions()
    options.outputDexFile = one.path
    options.apiLevel = 28
    val errors = java.io.ByteArrayOutputStream()
    val old = System.err
    val ok = try { System.setErr(java.io.PrintStream(errors)); Smali.assemble(options, listOf(source.path)) }
        finally { System.setErr(old) }
    require(ok) { "Smali error:\n" + errors.toString().take(1500) }
    val edited = load(one).classes.single()
    require(edited.type == type) { "class-এর নাম বদলানো যাবে না" }
    val original = load(dexFile)
    val pool = DexPool(original.opcodes)
    original.classes.forEach { if (it.type != type) pool.internClass(it) }
    pool.internClass(edited)
    val out = File(dir, "new.dex")
    pool.writeTo(FileDataStore(out))
    out.copyTo(dexFile, overwrite = true)
}

@Composable
fun DexEditor(dexFile: File, onSave: (ByteArray) -> Unit, onClose: () -> Unit) {
    val dir = LocalContext.current.cacheDir
    val scope = rememberCoroutineScope()
    var list by remember { mutableStateOf(emptyList<String>()) }
    var mode by remember { mutableStateOf("Classes") }
    var query by remember { mutableStateOf("") }
    var type by remember { mutableStateOf<String?>(null) }
    var code by remember { mutableStateOf("") }
    var history by remember { mutableStateOf(History<String>()) }
    var status by remember { mutableStateOf("") }

    var dirty by remember { mutableStateOf(false) }
    var leaving by remember { mutableStateOf<(() -> Unit)?>(null) }
    fun guard(action: () -> Unit) { if (dirty && type != null) leaving = action else action() }
    fun work(block: () -> Unit) = scope.launch {
        status = "কাজ চলছে…"
        status = withContext(Dispatchers.Default) {
            try { block(); "" } catch (e: Throwable) { "ব্যর্থ: ${e.message ?: e}" }
        }
    }
    fun show(m: String) { mode = m; type = null; work { val d = load(dexFile)
        list = if (m == "Classes") d.classes.map { it.type }.sorted() else strings(d) } }
    LaunchedEffect(Unit) { show("Classes") }
    BackHandler { if (type != null) guard { dirty = false; type = null } else onClose() }
    leaving?.let { go ->
        AlertDialog(onDismissRequest = { leaving = null }, title = { Text("পরিবর্তন সেভ করবেন?") },
            confirmButton = { TextButton({ leaving = null; val current = type!!
                work { rebuild(dexFile, current, code, dir); onSave(dexFile.readBytes()); dirty = false; go() } }) { Text("সেভ ও বের হোন") } },
            dismissButton = { TextButton({ leaving = null; dirty = false; go() }) { Text("বাদ দিন") } })
    }

    Column(Modifier.fillMaxSize()) {
        Row { TextButton({ guard(onClose) }) { Text("✕") }
            TextButton({ guard { dirty = false; show("Classes") } }) { Text("Classes") }
            TextButton({ guard { dirty = false; show("Strings") } }) { Text("Strings") } }
        if (status.isNotEmpty()) Text(status, Modifier.heightIn(max = 160.dp), fontSize = 12.sp)
        val current = type
        if (current != null) {
            Text(current, fontSize = 12.sp)
            Row {
                TextButton({ guard { dirty = false; type = null } }) { Text("← তালিকা") }
                TextButton({ history.undo(code)?.let { code = it; dirty = true } }) { Text("↶") }
                TextButton({ history.redo(code)?.let { code = it; dirty = true } }) { Text("↷") }
                TextButton({ work { rebuild(dexFile, current, code, dir); onSave(dexFile.readBytes()); dirty = false } }) { Text("💾 Save") }
                TextButton({ work { list = xref(load(dexFile), current, true); mode = "XREF"; type = null } }) { Text("XREF") }
            }
            OutlinedTextField(code, { if (it != code) { history.record(code); dirty = true }; code = it }, Modifier.fillMaxSize(), visualTransformation = CodeColors, textStyle = LocalTextStyle.current.copy(fontSize = 11.sp))
        } else {
            OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth(), label = { Text("$mode: খুঁজুন (${list.size})") }, singleLine = true)
            val shown = remember(list, query) { list.filter { it.contains(query, true) } }
            LazyColumn(Modifier.weight(1f)) {
                items(shown) { row ->
                    Text(row.take(300), Modifier.fillMaxWidth().clickable {
                        if (mode == "Strings") work { list = xref(load(dexFile), row, false); mode = "XREF"; query = "" }
                        else work {
                            val name = row.substringBefore("->")
                            val text = smaliOf(load(dexFile).classes.first { it.type == name })
                            require(text.length <= 200_000) { "Class-টি editor-এর জন্য বড়" }
                            code = text
                            history = History()
                            type = name
                        }
                    }.padding(8.dp), fontSize = 12.sp)
                }
            }
        }
    }
}

// the same escaping baksmali uses inside const-string quotes
private fun escape(s: String) = buildString {
    for (ch in s) when (ch) {
        '\n' -> append("\\n")
        '\r' -> append("\\r")
        '\t' -> append("\\t")
        '"', '\'', '\\' -> append('\\').append(ch)
        in ' '..'~' -> append(ch)
        else -> append("\\u%04x".format(ch.code))
    }
}

/** Replaces one whole const-string value in every class of a DEX file; returns the number of places. */
private fun replaceString(dexFile: File, old: String, new: String, dir: File): Int {
    val original = load(dexFile)
    val types = xref(original, old, false).map { it.substringBefore("->") }.toSet()
    if (types.isEmpty()) return 0
    val line = Regex("""^(\s*const-string(?:/jumbo)? [vp]\d+, )"${Regex.escape(escape(old))}"$""", RegexOption.MULTILINE)
    var count = 0
    val sources = original.classes.filter { it.type in types }.mapIndexed { i, def ->
        val code = line.replace(smaliOf(def)) { count++; it.groupValues[1] + "\"" + escape(new) + "\"" }
        File(dir, "replace$i.smali").apply { writeText(code) }.path
    }
    val part = File(dir, "part.dex")
    val options = SmaliOptions()
    options.outputDexFile = part.path
    options.apiLevel = 28
    require(Smali.assemble(options, sources)) { "Smali assemble ব্যর্থ" }
    val pool = DexPool(original.opcodes)
    original.classes.forEach { if (it.type !in types) pool.internClass(it) }
    load(part).classes.forEach { pool.internClass(it) }
    val out = File(dir, "replaced.dex")
    pool.writeTo(FileDataStore(out))
    out.copyTo(dexFile, overwrite = true)
    sources.forEach { File(it).delete() }
    return count
}

@Composable
fun DexSearch(apk: File, onClose: () -> Unit) {
    val dir = LocalContext.current.cacheDir
    val scope = rememberCoroutineScope()
    var source by remember { mutableStateOf(apk) }
    var all by remember { mutableStateOf(emptyMap<String, List<String>>()) } // string -> DEX names
    var query by remember { mutableStateOf("") }
    var picked by remember { mutableStateOf<String?>(null) }
    var replacement by remember { mutableStateOf("") }
    var status by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }

    fun extract(name: String): File {
        val out = File(dir, "search_$name")
        java.util.zip.ZipFile(source).use { z -> z.getInputStream(z.getEntry(name)).use { s ->
            out.outputStream().use { s.copyLimited(it, 48L * 1024 * 1024) } } }
        return out
    }
    fun scan() {
        val names = java.util.zip.ZipFile(source).use { z ->
            z.entries().asSequence().map { it.name }.filter { it.matches(Regex("classes\\d*\\.dex")) }.toList()
        }
        val found = sortedMapOf<String, MutableList<String>>()
        for (name in names) strings(load(extract(name))).forEach { found.getOrPut(it) { mutableListOf() }.add(name) }
        all = found
    }
    fun work(block: () -> String) = scope.launch {
        busy = true
        status = "কাজ চলছে…"
        status = withContext(Dispatchers.Default) { try { block() } catch (e: Throwable) { "ব্যর্থ: ${e.message ?: e}" } }
        busy = false
    }
    LaunchedEffect(Unit) { work { scan(); "" } }
    BackHandler { if (!busy) onClose() }

    Column(Modifier.fillMaxSize()) {
        TextButton(onClose, enabled = !busy) { Text("✕ বন্ধ") }
        Text(source.name, fontSize = 12.sp)
        if (status.isNotEmpty()) Text(status, fontSize = 12.sp)
        OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth(), label = { Text("সব DEX-এ string খুঁজুন") }, singleLine = true)
        val rows = remember(all, query) { all.keys.filter { it.contains(query, true) } }
        Text("${rows.size} টি", fontSize = 12.sp)
        LazyColumn(Modifier.weight(1f)) {
            items(rows) { value ->
                Text("${value.take(200)}\n${all[value]?.joinToString()}",
                    Modifier.fillMaxWidth().clickable(enabled = !busy) { picked = value; replacement = value }.padding(8.dp), fontSize = 12.sp)
            }
        }
    }

    picked?.let { old ->
        AlertDialog(onDismissRequest = { picked = null }, title = { Text("পুরো string বদলান") },
            text = { OutlinedTextField(replacement, { replacement = it }, Modifier.heightIn(max = 240.dp)) },
            confirmButton = { TextButton({
                picked = null
                val new = replacement
                work {
                    var total = 0
                    var current = source
                    for (name in all[old].orEmpty()) {
                        val dex = extract(name)
                        val count = replaceString(dex, old, new, dir)
                        if (count > 0) current = repack(current, name, dex.readBytes(), dir).also { source = it }
                        total += count
                    }
                    scan()
                    "$total জায়গায় বদলেছে: ${current.name}"
                }
            }, enabled = replacement != old) { Text("সব DEX-এ বদলান") } },
            dismissButton = { TextButton({ picked = null }) { Text("বাতিল") } })
    }
}
