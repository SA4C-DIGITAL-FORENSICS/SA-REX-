package com.sa4c.sarex

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import android.provider.DocumentsContract as D
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.OpenDocument
import androidx.activity.result.contract.ActivityResultContracts.OpenDocumentTree
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

private data class Entry(val id: String, val name: String, val dir: Boolean, val size: Long)

private fun copy(c: Context, uri: Uri, name: String) = File(c.cacheDir, name).also { f ->
    c.contentResolver.openInputStream(uri)!!.use { i -> f.outputStream().use { i.copyLimited(it, 500L * 1024 * 1024) } }
}

private fun hex(c: Context, uri: Uri): List<String> = c.contentResolver.openInputStream(uri)!!.use { s ->
    val buf = ByteArray(65536)
    var n = 0
    while (n < buf.size) { val r = s.read(buf, n, buf.size - n); if (r < 0) break; n += r }
    listOf("প্রথম $n byte") + buf.copyOf(n).toList().chunked(8).mapIndexed { i, row ->
        "%06X  ".format(i * 8) + row.joinToString(" ") { "%02X".format(it) }.padEnd(24) + " " +
            row.map { val ch = it.toInt().toChar(); if (ch in ' '..'~') ch else '.' }.joinToString("")
    }
}

private fun database(c: Context, uri: Uri): List<String> {
    val file = copy(c, uri, "view.db")
    return SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READONLY).use { db ->
        val names = db.rawQuery("SELECT name FROM sqlite_master WHERE type='table'", null).use { q ->
            buildList { while (q.moveToNext()) add(q.getString(0)) }
        }
        names.flatMap { table ->
            db.rawQuery("SELECT * FROM \"${table.replace("\"", "\"\"")}\" LIMIT 20", null).use { q ->
                buildList {
                    add("== $table ==")
                    add(q.columnNames.joinToString(" | "))
                    while (q.moveToNext()) add((0 until q.columnCount).joinToString(" | ") {
                        if (q.getType(it) == android.database.Cursor.FIELD_TYPE_BLOB) "<blob>" else q.getString(it).orEmpty().take(80)
                    })
                }
            }
        }
    }
}

private fun compare(a: Result, b: Result): List<String> {
    fun diff(title: String, x: List<String>, y: List<String>): List<String> {
        val old = x.toSet()
        val new = y.toSet()
        return listOf("== $title ==") + (new - old).map { "+ $it" } + (old - new).map { "- $it" }
    }
    return diff("Summary", a.summary, b.summary) + diff("Permissions", a.permissions, b.permissions) +
        diff("Components", a.components, b.components) + diff("Classes", a.classes, b.classes) +
        diff("Files (নাম ও আকার)", a.files, b.files)
}

private fun list(c: Context, tree: Uri, id: String): List<Entry> {
    val columns = arrayOf(D.Document.COLUMN_DOCUMENT_ID, D.Document.COLUMN_DISPLAY_NAME,
        D.Document.COLUMN_MIME_TYPE, D.Document.COLUMN_SIZE)
    return c.contentResolver.query(D.buildChildDocumentsUriUsingTree(tree, id), columns, null, null, null)!!.use { q ->
        buildList {
            while (q.moveToNext()) add(Entry(q.getString(0), q.getString(1), q.getString(2) == D.Document.MIME_TYPE_DIR, q.getLong(3)))
        }
    }.sortedWith(compareBy<Entry> { !it.dir }.thenBy { it.name.lowercase() })
}

val extraTools = listOf("📁 File Manager", "⚖️ Compare", "🔬 Binary Lab", "🗄 Database")

@Composable
fun ColumnScope.ExtraTool(tool: String, base: Result?) {
    val c = LocalContext.current
    val scope = rememberCoroutineScope()
    var lines by remember { mutableStateOf(emptyList<String>()) }
    var entries by remember { mutableStateOf(emptyList<Entry>()) }
    var tree by remember { mutableStateOf<Uri?>(null) }
    var path by remember { mutableStateOf(emptyList<String>()) }
    var busy by remember { mutableStateOf(false) }
    var target by remember { mutableStateOf<Entry?>(null) }
    var newName by remember { mutableStateOf("") }
    var confirmDelete by remember { mutableStateOf(false) }

    fun run(block: () -> List<String>) = scope.launch {
        busy = true
        lines = withContext(Dispatchers.IO) { runCatching(block).getOrElse { listOf("ব্যর্থ: ${it.message}") } }
        busy = false
    }
    fun open(t: Uri, ids: List<String>) = scope.launch {
        runCatching { withContext(Dispatchers.IO) { list(c, t, ids.last()) } }
            .onSuccess { entries = it; path = ids; lines = emptyList() }
            .onFailure { lines = listOf("ফোল্ডার খোলা যায়নি: ${it.message}") }
    }
    val pickFile = rememberLauncherForActivityResult(OpenDocument()) { uri ->
        if (uri != null) run {
            when (tool) {
                extraTools[1] -> compare(base!!, analyze(c, copy(c, uri, "other.apk")))
                extraTools[2] -> hex(c, uri)
                else -> database(c, uri)
            }
        }
    }
    val pickTree = rememberLauncherForActivityResult(OpenDocumentTree()) { uri ->
        if (uri != null) { tree = uri; open(uri, listOf(D.getTreeDocumentId(uri))) }
    }

    if (tool == extraTools[0]) Button({ pickTree.launch(null) }) { Text("ফোল্ডার নির্বাচন") }
    else if (tool == extraTools[1] && base == null) Text("আগে Home থেকে প্রথম APK নির্বাচন করুন")
    else Button({ pickFile.launch(arrayOf("*/*")) }, enabled = !busy) { Text("ফাইল নির্বাচন করুন") }
    if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
    if (path.size > 1) TextButton({ open(tree!!, path.dropLast(1)) }) { Text("⬆ উপরের ফোল্ডার") }

    fun change(block: () -> Any?) = scope.launch {
        val ok = withContext(Dispatchers.IO) { runCatching { block() != null }.getOrDefault(false) }
        target = null
        open(tree!!, path).join()
        if (!ok) lines = listOf("কাজটি করা যায়নি")
    }
    if (tool == extraTools[0] && tree != null) TextButton({ target = Entry("", "", true, 0); newName = "" }) { Text("+ নতুন ফোল্ডার") }
    target?.let { e ->
        val uri = D.buildDocumentUriUsingTree(tree!!, e.id.ifEmpty { path.last() })
        AlertDialog(onDismissRequest = { target = null },
            title = { Text(if (e.id.isEmpty()) "নতুন ফোল্ডার" else e.name) },
            text = { OutlinedTextField(newName, { newName = it }, label = { Text("নাম") }) },
            confirmButton = { TextButton({
                change { if (e.id.isEmpty()) D.createDocument(c.contentResolver, uri, D.Document.MIME_TYPE_DIR, newName)
                    else D.renameDocument(c.contentResolver, uri, newName) }
            }, enabled = newName.isNotBlank()) { Text("সংরক্ষণ") } },
            dismissButton = { if (e.id.isNotEmpty()) TextButton({
                if (confirmDelete) change { if (D.deleteDocument(c.contentResolver, uri)) true else null }
                else confirmDelete = true
            }) { Text(if (confirmDelete) "নিশ্চিত? স্থায়ীভাবে মুছুন" else "মুছুন") } })
    }

    LazyColumn(Modifier.weight(1f)) {
        items(lines) { Text(it, fontFamily = FontFamily.Monospace, fontSize = 11.sp) }
        if (lines.isEmpty()) items(entries) { e ->
            Text((if (e.dir) "📁 " else "📄 ") + e.name + if (e.dir) "" else "  (${e.size} B)",
                Modifier.fillMaxWidth().clickable {
                    val t = tree!!
                    if (e.dir) open(t, path + e.id) else run { hex(c, D.buildDocumentUriUsingTree(t, e.id)) }
                }.padding(vertical = 10.dp))
            TextButton({ target = e; newName = e.name; confirmDelete = false }) { Text("⋮ Rename / Delete") }
        }
    }
    if (tool == extraTools[0] && lines.isNotEmpty()) TextButton({ lines = emptyList() }) { Text("ফাইল তালিকায় ফিরুন") }
}
