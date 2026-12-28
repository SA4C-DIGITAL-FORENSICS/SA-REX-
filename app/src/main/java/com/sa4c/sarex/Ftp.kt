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
import org.apache.commons.net.ftp.FTP
import org.apache.commons.net.ftp.FTPClient
import java.io.File

/** Plain FTP (not encrypted). Every action uses its own connection. */
@Composable
fun FtpScreen(folder: File, upload: List<File>, onClose: () -> Unit) {
    val scope = rememberCoroutineScope()
    var host by remember { mutableStateOf("") }
    var port by remember { mutableStateOf("21") }
    var user by remember { mutableStateOf("anonymous") }
    var password by remember { mutableStateOf("") }
    var path by remember { mutableStateOf("/") }
    var status by remember { mutableStateOf("FTP-তে password এনক্রিপ্ট হয় না") }
    var files by remember { mutableStateOf(emptyList<Pair<String, Boolean>>()) }
    var busy by remember { mutableStateOf(false) }
    BackHandler { if (!busy) onClose() }

    fun run(target: String, action: (FTPClient) -> Unit) = scope.launch {
        busy = true
        status = "কাজ চলছে…"
        runCatching { withContext(Dispatchers.IO) {
            val ftp = FTPClient()
            ftp.controlEncoding = "UTF-8"
            ftp.connectTimeout = 15000
            ftp.defaultTimeout = 15000
            try {
                ftp.connect(host.trim(), port.toInt())
                require(ftp.login(user, password)) { "login হয়নি" }
                ftp.enterLocalPassiveMode()
                ftp.setFileType(FTP.BINARY_FILE_TYPE)
                action(ftp)
                require(ftp.changeWorkingDirectory(target)) { "ফোল্ডার খোলা যায়নি" }
                ftp.listFiles().filter { it.name != "." && it.name != ".." }
                    .map { it.name to it.isDirectory }.sortedBy { !it.second }
            } finally {
                runCatching { ftp.disconnect() }
            }
        } }.onSuccess { files = it; path = target; status = "${it.size} টি" }
            .onFailure { status = "ব্যর্থ: ${it.message}" }
        busy = false
    }

    fun child(name: String) = path.trimEnd('/') + "/" + name

    Column(Modifier.fillMaxSize().padding(8.dp)) {
        Row {
            TextButton(onClose, enabled = !busy) { Text("✕ বন্ধ") }
            TextButton({ run(path) {} }, enabled = !busy) { Text("Connect") }
            TextButton({ run(path.trimEnd('/').substringBeforeLast('/').ifEmpty { "/" }) {} }, enabled = !busy) { Text("↑") }
            TextButton({ run(path) { ftp -> upload.filter { it.isFile }.forEach { f ->
                require(ftp.listNames(child(f.name)).isNullOrEmpty()) { "${f.name} server-এ আছে" }
                f.inputStream().use { require(ftp.storeFile(child(f.name), it)) { "upload হয়নি" } }
            } } }, enabled = !busy && upload.isNotEmpty()) { Text("Upload (${upload.size})") }
        }
        Row {
            OutlinedTextField(host, { host = it }, Modifier.weight(3f), label = { Text("Host") }, singleLine = true)
            OutlinedTextField(port, { port = it }, Modifier.weight(1f), label = { Text("Port") }, singleLine = true)
        }
        Row {
            OutlinedTextField(user, { user = it }, Modifier.weight(1f), label = { Text("User") }, singleLine = true)
            OutlinedTextField(password, { password = it }, Modifier.weight(1f), label = { Text("Password") },
                singleLine = true, visualTransformation = PasswordVisualTransformation())
        }
        Text("$path — $status")
        LazyColumn(Modifier.weight(1f)) {
            items(files) { (name, isFolder) ->
                Text((if (isFolder) "📁 " else "📄 ") + name, Modifier.fillMaxWidth().clickable(enabled = !busy) {
                    if (isFolder) run(child(name)) {}
                    else run(path) { ftp ->
                        val out = File(folder, File(name).name)
                        require(!out.exists()) { "${out.name} আগে থেকেই আছে" }
                        val ok = out.outputStream().use { ftp.retrieveFile(child(name), it) }
                        if (!ok) out.delete()
                        require(ok) { "download হয়নি" }
                    }
                }.padding(10.dp))
            }
        }
    }
}
