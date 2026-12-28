package com.sa4c.sarex

import android.content.ComponentName
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.IBinder
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import rikka.shizuku.Shizuku

class ShizukuActivity : ComponentActivity() {
    private var service by mutableStateOf<IShellService?>(null)
    private var status by mutableStateOf("Shizuku app চালু করে \"সংযোগ\" চাপুন")
    private var bound = false

    private val args by lazy {
        Shizuku.UserServiceArgs(ComponentName(packageName, ShellService::class.java.name))
            .daemon(false).processNameSuffix("shell").version(1)
    }
    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName, binder: IBinder) {
            service = IShellService.Stub.asInterface(binder)
            status = "সংযুক্ত"
        }
        override fun onServiceDisconnected(name: ComponentName) {
            service = null
            status = "সংযোগ বিচ্ছিন্ন"
        }
    }
    private val permission = Shizuku.OnRequestPermissionResultListener { _, result ->
        if (result == PackageManager.PERMISSION_GRANTED) connect() else status = "অনুমতি দেওয়া হয়নি"
    }

    private fun connect() {
        runCatching {
            if (!Shizuku.pingBinder()) status = "Shizuku চালু নেই"
            else if (Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED) Shizuku.requestPermission(1)
            else {
                status = "সংযোগ হচ্ছে…"
                Shizuku.bindUserService(args, connection)
                bound = true
            }
        }.onFailure { status = "ব্যর্থ: ${it.message}" }
    }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        Shizuku.addRequestPermissionResultListener(permission)
        setContent { MaterialTheme(darkColorScheme()) { Surface(Modifier.fillMaxSize()) {
            val scope = rememberCoroutineScope()
            var command by remember { mutableStateOf("id") }
            var output by remember { mutableStateOf("") }
            var busy by remember { mutableStateOf(false) }
            var files by remember { mutableStateOf(false) }
            if (files) {
                Box(Modifier.safeDrawingPadding()) {
                    val shell = service
                    ProtectedFiles(shell?.let { s -> { cmd: String -> s.run(cmd) } },
                        java.io.File(intent.getStringExtra("folder") ?: "/sdcard/Download")) { files = false }
                }
                return@Surface
            }
            Column(Modifier.safeDrawingPadding().padding(12.dp)) {
                Text("Shizuku Shell")
                Text(status, fontSize = 12.sp)
                Button({ connect() }) { Text("সংযোগ") }
                Button({ files = true }) { Text("সুরক্ষিত ফোল্ডার (Shizuku / Root)") }
                OutlinedTextField(command, { command = it }, Modifier.fillMaxWidth(), label = { Text("command") })
                Button({
                    val shell = service!!
                    scope.launch {
                        busy = true
                        output = withContext(Dispatchers.IO) { runCatching { shell.run(command) }.getOrElse { "ব্যর্থ: ${it.message}" } }
                        busy = false
                    }
                }, enabled = service != null && !busy) { Text("চালান") }
                SelectionContainer(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                    Text(output, fontFamily = FontFamily.Monospace, fontSize = 11.sp)
                }
            }
        } } }
    }

    override fun onDestroy() {
        Shizuku.removeRequestPermissionResultListener(permission)
        if (bound) runCatching { Shizuku.unbindUserService(args, connection, true) }
        super.onDestroy()
    }
}
