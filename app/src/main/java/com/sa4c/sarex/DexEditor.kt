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
    var status by remember { mutableStateOf("") }

    fun work(block: () -> Unit) = scope.launch {
        status = "কাজ চলছে…"
        status = withContext(Dispatchers.Default) {
            try { block(); "" } catch (e: Throwable) { "ব্যর্থ: ${e.message ?: e}" }
        }
    }
    fun show(m: String) { mode = m; type = null; work { val d = load(dexFile)
        list = if (m == "Classes") d.classes.map { it.type }.sorted() else strings(d) } }
    LaunchedEffect(Unit) { show("Classes") }
    BackHandler { if (type != null) type = null else onClose() }

    Column(Modifier.fillMaxSize()) {
        Row { TextButton(onClose) { Text("✕") }
            TextButton({ show("Classes") }) { Text("Classes") }
            TextButton({ show("Strings") }) { Text("Strings") } }
        if (status.isNotEmpty()) Text(status, Modifier.heightIn(max = 160.dp), fontSize = 12.sp)
        val current = type
        if (current != null) {
            Text(current, fontSize = 12.sp)
            Row {
                TextButton({ type = null }) { Text("← তালিকা") }
                TextButton({ work { rebuild(dexFile, current, code, dir); onSave(dexFile.readBytes()) } }) { Text("💾 Save") }
                TextButton({ work { list = xref(load(dexFile), current, true); mode = "XREF"; type = null } }) { Text("XREF") }
            }
            OutlinedTextField(code, { code = it }, Modifier.fillMaxSize(), textStyle = LocalTextStyle.current.copy(fontSize = 11.sp))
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
                            type = name
                        }
                    }.padding(8.dp), fontSize = 12.sp)
                }
            }
        }
    }
}
