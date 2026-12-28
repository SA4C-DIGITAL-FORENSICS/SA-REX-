package com.sa4c.sarex

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.net.URLEncoder

/** SMB (smb://host/share/) and WebDAV (https://host/path/). */
@Composable
fun NetScreen(smb: Boolean, folder: File, upload: List<File>, onClose: () -> Unit) {
    val scope = rememberCoroutineScope()
    var url by remember { mutableStateOf(if (smb) "smb://" else "https://") }
    var user by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var status by remember { mutableStateOf("") }
    var files by remember { mutableStateOf(emptyList<String>()) }
    var busy by remember { mutableStateOf(false) }
    BackHandler { if (!busy) onClose() }

    fun child(name: String) = url.trimEnd('/') + "/" +
        if (smb) name else URLEncoder.encode(name.trimEnd('/'), "UTF-8").replace("+", "%20") + if (name.endsWith("/")) "/" else ""

    fun work(target: String, action: () -> Unit) = scope.launch {
        busy = true
        status = "কাজ চলছে…"
        runCatching { withContext(Dispatchers.IO) {
            action()
            if (smb) Net.smbList(target, user, password) else Net.davList(target, user, password)
        } }.onSuccess { list -> files = list.sortedBy { !it.endsWith("/") }; url = target; status = "${list.size} টি" }
            .onFailure { status = "ব্যর্থ: ${it.message}" }
        busy = false
    }

    Column(Modifier.fillMaxSize().padding(8.dp)) {
        Row {
            TextButton(onClose, enabled = !busy) { Text("✕ বন্ধ") }
            TextButton({ work(url) {} }, enabled = !busy) { Text("Connect") }
            TextButton({ work(url.trimEnd('/').substringBeforeLast('/') + "/") {} }, enabled = !busy) { Text("↑") }
            TextButton({ work(url) { upload.filter { it.isFile }.forEach {
                if (smb) Net.smbPut(child(it.name), user, password, it) else Net.davPut(child(it.name), user, password, it)
            } } }, enabled = !busy && upload.isNotEmpty()) { Text("Upload (${upload.size})") }
        }
        OutlinedTextField(url, { url = it }, Modifier.fillMaxWidth(), label = { Text("URL") }, singleLine = true)
        Row {
            OutlinedTextField(user, { user = it }, Modifier.weight(1f), label = { Text("User") }, singleLine = true)
            OutlinedTextField(password, { password = it }, Modifier.weight(1f), label = { Text("Password") },
                singleLine = true, visualTransformation = PasswordVisualTransformation())
        }
        Text(status)
        LazyColumn(Modifier.weight(1f)) {
            items(files) { name ->
                Text((if (name.endsWith("/")) "📁 " else "📄 ") + name, Modifier.fillMaxWidth().clickable(enabled = !busy) {
                    if (name.endsWith("/")) work(child(name)) {}
                    else work(url) {
                        val out = File(folder, File(name).name)
                        if (smb) Net.smbGet(child(name), user, password, out) else Net.davGet(child(name), user, password, out)
                    }
                }.padding(10.dp))
            }
        }
    }
}
