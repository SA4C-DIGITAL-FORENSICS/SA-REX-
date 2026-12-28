package com.sa4c.sarex

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
private fun Toolbar(status: String, onSave: () -> Unit, onClose: () -> Unit) {
    Row {
        TextButton(onClose) { Text("✕ বন্ধ") }
        TextButton(onSave) { Text("💾 Save") }
    }
    if (status.isNotEmpty()) Text(status, fontSize = 12.sp)
}

@Composable
fun TextEditor(data: ByteArray, onSave: (ByteArray) -> Unit, onClose: () -> Unit) {
    val scope = rememberCoroutineScope()
    val lines = remember { mutableStateListOf<String>().apply { addAll(String(data, Charsets.UTF_8).split("\n")) } }
    val list = rememberLazyListState()
    var find by remember { mutableStateOf("") }
    var replace by remember { mutableStateOf("") }
    var found by remember { mutableIntStateOf(-1) }
    var picked by remember { mutableStateOf<Int?>(null) }
    var line by remember { mutableStateOf("") }
    var status by remember { mutableStateOf("") }
    var dirty by remember { mutableStateOf(false) }
    var leaving by remember { mutableStateOf(false) }
    val history = remember { History<List<String>>() }
    fun restore(old: List<String>?) {
        if (old == null) { status = "আর কিছু নেই"; return }
        lines.clear()
        lines.addAll(old)
        found = -1
        dirty = true
    }
    fun close() { if (dirty) leaving = true else onClose() }
    BackHandler { close() }

    Column(Modifier.fillMaxSize()) {
        Toolbar(status, onSave = {
            val output = lines.joinToString("\n").toByteArray()
            scope.launch {
                status = withContext(Dispatchers.IO) { runCatching { onSave(output) }.fold({ "সংরক্ষণ হয়েছে" }, { "ব্যর্থ: ${it.message}" }) }
                if (status == "সংরক্ষণ হয়েছে") dirty = false
            }
        }, onClose = { close() })
        Row {
            OutlinedTextField(find, { find = it }, Modifier.weight(1f), label = { Text("খুঁজুন") }, singleLine = true)
            OutlinedTextField(replace, { replace = it }, Modifier.weight(1f), label = { Text("বদলে") }, singleLine = true)
        }
        Row {
            TextButton({ restore(history.undo(lines.toList())) }) { Text("↶ Undo") }
            TextButton({ restore(history.redo(lines.toList())) }) { Text("↷ Redo") }
            TextButton({
                val n = find.toIntOrNull()
                if (n == null || n !in 1..lines.size) status = "'খুঁজুন' ঘরে লাইন নম্বর লিখুন (১-${lines.size})"
                else scope.launch { list.scrollToItem(n - 1) }
            }) { Text("লাইনে যান") }
        }
        Row {
            TextButton({
                val next = (1..lines.size).map { (found + it) % lines.size }.firstOrNull { find.isNotEmpty() && lines[it].contains(find) }
                if (next == null) status = "পাওয়া যায়নি" else { found = next; status = "লাইন ${next + 1}"; scope.launch { list.scrollToItem(next) } }
            }) { Text("পরের") }
            TextButton({
                var count = 0
                val before = lines.toList()
                if (find.isNotEmpty()) for (i in lines.indices) if (lines[i].contains(find)) {
                    count += lines[i].split(find).size - 1
                    lines[i] = lines[i].replace(find, replace)
                }
                if (count > 0) { history.record(before); dirty = true }
                status = "$count টি বদলানো হয়েছে"
            }) { Text("সব বদলান") }
        }
        LazyColumn(Modifier.weight(1f), state = list) {
            items(lines.size) { i ->
                Text(highlight("${i + 1}  ${lines[i].take(500)}"), Modifier.fillMaxWidth().clickable { picked = i; line = lines[i] }.padding(2.dp),
                    fontFamily = FontFamily.Monospace, fontSize = 12.sp,
                    color = if (i == found) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface)
            }
        }
    }

    picked?.let { i ->
        AlertDialog(onDismissRequest = { picked = null }, title = { Text("লাইন ${i + 1}") },
            text = { OutlinedTextField(line, { line = it }, Modifier.heightIn(max = 260.dp)) },
            confirmButton = { TextButton({
                val parts = line.split("\n")
                history.record(lines.toList())
                lines[i] = parts.first()
                lines.addAll(i + 1, parts.drop(1))
                dirty = true
                picked = null
            }) { Text("ঠিক আছে") } },
            dismissButton = { TextButton({
                history.record(lines.toList())
                if (lines.size > 1) lines.removeAt(i) else lines[i] = ""
                found = -1
                dirty = true
                picked = null
            }) { Text("লাইন মুছুন") } })
    }
    if (leaving) Discard({ leaving = false; scope.launch {
        runCatching { withContext(Dispatchers.IO) { onSave(lines.joinToString("\n").toByteArray()) } }
            .onSuccess { onClose() }.onFailure { status = "ব্যর্থ: ${it.message}" }
    } }, onClose) { leaving = false }
}

@Composable
private fun Discard(onSave: () -> Unit, onDiscard: () -> Unit, onStay: () -> Unit) {
    AlertDialog(onDismissRequest = onStay, title = { Text("পরিবর্তন সেভ করবেন?") },
        confirmButton = { Row { TextButton(onDiscard) { Text("বাদ দিন") }; TextButton(onSave) { Text("সেভ ও বের হোন") } } },
        dismissButton = { TextButton(onStay) { Text("থাকুন") } })
}

private const val PAGE = 512

private fun page(data: ByteArray, start: Int) = data.copyOfRange(start, minOf(start + PAGE, data.size))
    .toList().chunked(8).joinToString("\n") { row -> row.joinToString(" ") { "%02X".format(it) } }

@Composable
fun HexEditor(initial: ByteArray, onSave: (ByteArray) -> Unit, onClose: () -> Unit) {
    val scope = rememberCoroutineScope()
    var data by remember { mutableStateOf(initial) }
    var start by remember { mutableIntStateOf(0) }
    var text by remember { mutableStateOf(page(initial, 0)) }
    var find by remember { mutableStateOf("") }
    var asHex by remember { mutableStateOf(false) }
    var from by remember { mutableIntStateOf(0) }
    var status by remember { mutableStateOf("") }
    var dirty by remember { mutableStateOf(false) }
    var leaving by remember { mutableStateOf(false) }

    // writes the visible page back into the file; false if the hex is invalid
    fun apply(): Boolean = runCatching {
        if (text != page(data, start)) {
            data = Bytes.splice(data, start, minOf(start + PAGE, data.size), Bytes.parse(text))
            text = page(data, start)
            dirty = true
        }
    }.onFailure { status = "ব্যর্থ: ${it.message}" }.isSuccess
    fun show(offset: Int) {
        start = (offset.coerceIn(0, maxOf(data.size - 1, 0)) / PAGE) * PAGE
        text = page(data, start)
    }
    fun close() { if (dirty || text != page(data, start)) leaving = true else onClose() }
    BackHandler { close() }

    Column(Modifier.fillMaxSize()) {
        Toolbar(status, onSave = {
            if (apply()) {
                val output = data
                scope.launch {
                    status = withContext(Dispatchers.IO) { runCatching { onSave(output) }.fold({ "সংরক্ষণ হয়েছে" }, { "ব্যর্থ: ${it.message}" }) }
                    if (status == "সংরক্ষণ হয়েছে") dirty = false
                }
            }
        }, onClose = { close() })
        Row {
            OutlinedTextField(find, { find = it; from = 0 }, Modifier.weight(1f),
                label = { Text(if (asHex) "hex খুঁজুন" else "text খুঁজুন") }, singleLine = true)
            TextButton({ asHex = !asHex; from = 0 }) { Text(if (asHex) "HEX" else "TEXT") }
        }
        Row {
            TextButton({
                if (apply()) runCatching { if (asHex) Bytes.parse(find) else find.toByteArray() }.onSuccess { what ->
                    var at = Bytes.find(data, what, from)
                    if (at < 0) at = Bytes.find(data, what, 0)
                    if (at < 0) status = "পাওয়া যায়নি" else { show(at); from = at + 1; status = "offset 0x%X".format(at) }
                }.onFailure { status = "ব্যর্থ: ${it.message}" }
            }) { Text("পরের") }
            TextButton({ find.removePrefix("0x").toIntOrNull(16)?.let { if (apply()) show(it) } }) { Text("offset-এ যান") }
        }
        Row {
            TextButton({ if (apply()) show(start - PAGE) }) { Text("◀") }
            Text("0x%X  /  0x%X".format(start, data.size), Modifier.padding(12.dp), fontSize = 12.sp)
            TextButton({ if (apply() && start + PAGE < data.size) show(start + PAGE) }) { Text("▶") }
        }
        OutlinedTextField(text, { text = it }, Modifier.fillMaxWidth().weight(1f),
            textStyle = LocalTextStyle.current.copy(fontFamily = FontFamily.Monospace, fontSize = 13.sp))
    }
    if (leaving) Discard({ leaving = false; if (apply()) scope.launch {
        val output = data
        runCatching { withContext(Dispatchers.IO) { onSave(output) } }
            .onSuccess { onClose() }.onFailure { status = "ব্যর্থ: ${it.message}" }
    } }, onClose) { leaving = false }
}
