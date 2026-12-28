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
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.TimeUnit

private fun quote(s: String) = "'" + s.replace("'", "'\\''") + "'"

private fun process(vararg command: String): String {
    val p = ProcessBuilder(*command).redirectErrorStream(true).start()
    kotlin.concurrent.thread { if (!p.waitFor(30, TimeUnit.SECONDS)) p.destroyForcibly() }
    val out = p.inputStream.bufferedReader().use { it.readText().take(100_000) }
    require(p.waitFor() == 0) { out.ifBlank { "command ব্যর্থ" } }
    return out
}

/** Browses protected folders through Root (su) or a connected Shizuku service. */
@Composable
fun ProtectedFiles(shizuku: ((String) -> String)?, shared: File, onClose: () -> Unit) {
    val scope = rememberCoroutineScope()
    var root by remember { mutableStateOf(shizuku == null) }
    var path by remember { mutableStateOf("/") }
    var rows by remember { mutableStateOf(emptyList<String>()) }
    var picked by remember { mutableStateOf<String?>(null) }
    var status by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf(false) }

    fun sh(command: String): String {
        if (root) return process("su", "-c", command)
        val out = requireNotNull(shizuku) { "আগে Shizuku সংযোগ করুন" }("$command 2>&1; echo \"#rc=$?\"")
        require(out.trimEnd().endsWith("#rc=0")) { out.take(500) }
        return out.substringBeforeLast("#rc=")
    }
    fun work(block: () -> Unit) = scope.launch {
        status = "কাজ চলছে…"
        status = withContext(Dispatchers.IO) { runCatching(block).fold({ "" }, { "ব্যর্থ: ${it.message}" }) }
    }
    fun open(to: String) = work {
        rows = sh("ls -1Ap ${quote(to)}").lines().filter { it.isNotEmpty() }
        path = to
    }
    BackHandler { if (path == "/") onClose() else open(path.trimEnd('/').substringBeforeLast('/') + "/") }

    Column(Modifier.fillMaxSize()) {
        Row {
            TextButton(onClose) { Text("✕") }
            TextButton({ root = !root; rows = emptyList() }) { Text(if (root) "Root" else "Shizuku") }
            TextButton({ open(path) }) { Text("খুলুন") }
        }
        OutlinedTextField(path, { path = it }, Modifier.fillMaxWidth(), singleLine = true)
        Text(status, fontSize = 12.sp)
        TextButton({ work {
            sh("cp -r ${quote(shared.path)}/. ${quote(path)}")
        } }) { Text("⬇ ${shared.name} ফোল্ডারের সব এখানে কপি করুন") }
        LazyColumn(Modifier.weight(1f)) {
            items(rows) { name ->
                Row {
                    Text(name, Modifier.weight(1f).clickable {
                        if (name.endsWith("/")) open(path.trimEnd('/') + "/" + name) else { picked = name; confirm = false }
                    }.padding(10.dp))
                    TextButton({ picked = name; confirm = false }) { Text("⋮") }
                }
            }
        }
    }
    picked?.let { name ->
        val full = path.trimEnd('/') + "/" + name.trimEnd('/')
        AlertDialog(onDismissRequest = { picked = null }, title = { Text(name) },
            text = { Column {
                TextButton({ picked = null; work {
                    require(!File(shared, name.trimEnd('/')).exists()) { "একই নামে আছে" }
                    sh("cp -r ${quote(full)} ${quote(shared.path)}/")
                } }) { Text("কপি করুন → ${shared.name}") }
                TextButton({
                    if (!confirm) confirm = true else { picked = null; work {
                        sh("rm -rf ${quote(full)}")
                        rows = rows - name
                    } }
                }) { Text(if (confirm) "নিশ্চিত? সিস্টেম নষ্ট হতে পারে" else "Delete") }
            } },
            confirmButton = { TextButton({ picked = null }) { Text("বাতিল") } })
    }
}

/** A plugin is a shell script in SA-REX/plugins. It runs with this app's own permission only. */
@Composable
fun Plugins(folder: File, target: File, onClose: () -> Unit) {
    val scope = rememberCoroutineScope()
    val scripts = remember { folder.apply { mkdirs() }.listFiles().orEmpty().filter { it.extension == "sh" }.sortedBy { it.name } }
    var picked by remember { mutableStateOf<File?>(null) }
    var output by remember { mutableStateOf("") }
    BackHandler(onBack = onClose)

    Column(Modifier.fillMaxSize().padding(8.dp)) {
        TextButton(onClose) { Text("✕ বন্ধ") }
        Text("Plugin ফোল্ডার: ${folder.path}\n\$1 = ${target.path}", fontSize = 12.sp)
        if (scripts.isEmpty()) Text("কোনো .sh plugin নেই")
        scripts.forEach { TextButton({ picked = it }) { Text(it.name) } }
        LazyColumn(Modifier.weight(1f)) { items(output.lines()) { Text(it, fontSize = 11.sp) } }
    }
    picked?.let { script ->
        AlertDialog(onDismissRequest = { picked = null }, title = { Text("${script.name} চালাবেন?") },
            text = { LazyColumn(Modifier.heightIn(max = 260.dp)) {
                items(script.readText().take(4000).lines()) { Text(it, fontSize = 11.sp) }
            } },
            confirmButton = { TextButton({
                picked = null
                output = "চলছে…"
                scope.launch {
                    output = withContext(Dispatchers.IO) {
                        runCatching { process("/system/bin/sh", script.path, target.path) }.getOrElse { "ব্যর্থ: ${it.message}" }
                    }
                }
            }) { Text("চালান") } },
            dismissButton = { TextButton({ picked = null }) { Text("বাতিল") } })
    }
}

/** SFTP file transfer with a server the user chooses. */
@Composable
fun Remote(folder: File, onClose: () -> Unit) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("sftp", 0) }
    val scope = rememberCoroutineScope()
    var host by remember { mutableStateOf(prefs.getString("host", "")!!) }
    var port by remember { mutableStateOf("22") }
    var user by remember { mutableStateOf(prefs.getString("user", "")!!) }
    var password by remember { mutableStateOf("") }
    var client by remember { mutableStateOf<Sftp?>(null) }
    var path by remember { mutableStateOf(".") }
    var rows by remember { mutableStateOf(emptyList<String>()) }
    var unknown by remember { mutableStateOf<String?>(null) }
    var status by remember { mutableStateOf("") }
    var uploading by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    DisposableEffect(Unit) { onDispose { client?.let { kotlin.concurrent.thread { it.close() } } } }
    BackHandler(onBack = onClose)

    fun work(block: () -> String) = scope.launch {
        busy = true
        status = "কাজ চলছে…"
        status = withContext(Dispatchers.IO) {
            try { block() } catch (e: Sftp.Unknown) { unknown = e.fingerprint; "server key যাচাই করুন" }
            catch (e: Exception) { "ব্যর্থ: ${e.message}" }
        }
        busy = false
    }
    fun show(to: String) { rows = client!!.list(to); path = to }
    fun connect() = work {
        val key = "key:$host:$port"
        client?.close()
        client = Sftp(host.trim(), port.toInt(), user, password, prefs.getString(key, "")!!)
        prefs.edit().putString("host", host).putString("user", user).apply()
        show(".")
        "সংযুক্ত"
    }

    Column(Modifier.fillMaxSize().padding(8.dp)) {
        Row { TextButton(onClose) { Text("✕ বন্ধ") }
            TextButton({ uploading = !uploading }, enabled = client != null) { Text(if (uploading) "Server তালিকা" else "Upload") } }
        if (client == null) {
            OutlinedTextField(host, { host = it }, label = { Text("Host") }, singleLine = true)
            OutlinedTextField(port, { port = it }, label = { Text("Port") }, singleLine = true)
            OutlinedTextField(user, { user = it }, label = { Text("Username") }, singleLine = true)
            OutlinedTextField(password, { password = it }, label = { Text("Password") }, singleLine = true,
                visualTransformation = PasswordVisualTransformation())
            Button({ connect() }, enabled = !busy) { Text("SFTP সংযোগ") }
        }
        Text("$status  $path", fontSize = 12.sp)
        LazyColumn(Modifier.weight(1f)) {
            if (uploading) items(folder.listFiles().orEmpty().filter { it.isFile }) { file ->
                Text("⬆ ${file.name}", Modifier.fillMaxWidth().clickable(enabled = !busy) {
                    work {
                        val name = file.name
                        require(name !in client!!.list(path)) { "server-এ একই নামে আছে" }
                        client!!.upload(file.path, "$path/$name")
                        show(path)
                        "Upload হয়েছে: $name"
                    }
                }.padding(10.dp))
            } else if (client != null) {
                item { TextButton({ work { show("$path/.."); "" } }) { Text("📁 ..") } }
                items(rows) { name ->
                    Text(name, Modifier.fillMaxWidth().clickable(enabled = !busy) {
                        work {
                            if (name.endsWith("/")) { show("$path/${name.dropLast(1)}"); "" }
                            else {
                                val out = File(folder, File(name).name)
                                require(!out.exists()) { "ফোল্ডারে একই নামে আছে" }
                                client!!.download("$path/$name", out.path)
                                "Download হয়েছে: ${out.name}"
                            }
                        }
                    }.padding(10.dp))
                }
            }
        }
    }
    unknown?.let { key ->
        AlertDialog(onDismissRequest = { unknown = null }, title = { Text("Server key বিশ্বাস করবেন?") },
            text = { Text("SHA-256:\n$key\n\nServer-এর আসল key-এর সঙ্গে না মিলিয়ে গ্রহণ করবেন না।") },
            confirmButton = { TextButton({ prefs.edit().putString("key:$host:$port", key).apply(); unknown = null; connect() }) { Text("বিশ্বাস করি") } },
            dismissButton = { TextButton({ unknown = null }) { Text("বাতিল") } })
    }
}
