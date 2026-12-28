package com.sa4c.sarex

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private class Result_(val result: kotlin.Result<Values>)

@Composable
fun XmlEditor(load: () -> Values, onSave: (ByteArray) -> Unit, onClose: () -> Unit) {
    val scope = rememberCoroutineScope()
    var parsed by remember { mutableStateOf<Result_?>(null) }
    LaunchedEffect(Unit) { parsed = withContext(Dispatchers.Default) { Result_(runCatching(load)) } }
    var query by remember { mutableStateOf("") }
    var version by remember { mutableIntStateOf(0) }
    var picked by remember { mutableStateOf<Int?>(null) }
    var value by remember { mutableStateOf("") }
    var status by remember { mutableStateOf("") }
    var changed by remember { mutableStateOf(false) }
    BackHandler(onBack = onClose)

    val xml = parsed?.result?.getOrNull()
    Column(Modifier.fillMaxSize()) {
        Row {
            TextButton(onClose) { Text("✕ বন্ধ") }
            TextButton({
                scope.launch {
                    status = "কাজ চলছে…"
                    status = withContext(Dispatchers.IO) {
                        runCatching { onSave(xml!!.bytes()) }.fold({ "সংরক্ষণ হয়েছে" }, { "ব্যর্থ: ${it.message}" })
                    }
                    if (status == "সংরক্ষণ হয়েছে") changed = false
                }
            }, enabled = xml != null && changed) { Text("💾 Save") }
        }
        if (status.isNotEmpty()) Text(status, fontSize = 12.sp)
        if (xml == null) {
            Text(parsed?.let { "ব্যর্থ: ${it.result.exceptionOrNull()?.message}" } ?: "পড়া হচ্ছে…")
            return@Column
        }
        OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth(), label = { Text("খুঁজুন") }, singleLine = true)
        val rows = remember(xml, query, version) { (0 until xml.size()).map { it to xml.label(it) }.filter { it.second.contains(query, true) } }
        LazyColumn(Modifier.weight(1f)) {
            items(rows) { (index, label) ->
                Text(label, Modifier.fillMaxWidth().clickable {
                    if (xml.editable(index)) { picked = index; value = xml.value(index).orEmpty() }
                    else status = "এটি resource reference; বদলাতে ARSC Editor লাগবে"
                }.padding(8.dp), fontSize = 12.sp)
            }
        }
    }

    picked?.let { index ->
        AlertDialog(onDismissRequest = { picked = null }, title = { Text("মান বদলান") },
            text = { OutlinedTextField(value, { value = it }) },
            confirmButton = { TextButton({
                runCatching { xml!!.set(index, value) }
                    .onSuccess { version++; changed = true; status = "" }
                    .onFailure { status = "ব্যর্থ: ${it.message}" }
                picked = null
            }) { Text("ঠিক আছে") } },
            dismissButton = { TextButton({ picked = null }) { Text("বাতিল") } })
    }
}
