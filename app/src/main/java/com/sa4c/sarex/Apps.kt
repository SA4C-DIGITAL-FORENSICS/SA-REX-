package com.sa4c.sarex

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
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
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** Opens Android's own installer; the user still confirms there. */
fun installApk(context: Context, apk: File) {
    val uri = FileProvider.getUriForFile(context, context.packageName + ".files", apk)
    context.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive")
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
}

private data class InstalledApp(val name: String, val info: ApplicationInfo)

private fun export(app: InstalledApp, folder: File): String {
    val id = app.info.packageName
    val splits = app.info.splitSourceDirs.orEmpty()
    // split apps need every part, so they go into their own folder
    val target = if (splits.isEmpty()) File(folder, "$id.apk") else File(folder, id)
    require(!target.exists()) { "${target.name} আগে থেকেই আছে" }
    if (splits.isEmpty()) File(app.info.sourceDir).copyTo(target)
    else (listOf(app.info.sourceDir) + splits).forEach { File(it).copyTo(File(target, File(it).name)) }
    return "তৈরি: ${target.name}"
}

@Composable
fun InstalledApps(folder: File, onClose: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var apps by remember { mutableStateOf(emptyList<InstalledApp>()) }
    var query by remember { mutableStateOf("") }
    var system by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("পড়া হচ্ছে…") }
    LaunchedEffect(Unit) {
        val pm = context.packageManager
        apps = withContext(Dispatchers.IO) {
            pm.getInstalledApplications(0).map { InstalledApp(pm.getApplicationLabel(it).toString(), it) }.sortedBy { it.name.lowercase() }
        }
        status = "চাপ দিলে APK কপি হবে: ${folder.path}"
    }
    BackHandler(onBack = onClose)

    Column(Modifier.fillMaxSize()) {
        Row {
            TextButton(onClose) { Text("✕ বন্ধ") }
            TextButton({ system = !system }) { Text(if (system) "System ✓" else "System") }
        }
        Text(status, fontSize = 12.sp)
        OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth(), label = { Text("app খুঁজুন") }, singleLine = true)
        val rows = apps.filter {
            (system || it.info.flags and ApplicationInfo.FLAG_SYSTEM == 0) &&
                (it.name.contains(query, true) || it.info.packageName.contains(query, true))
        }
        LazyColumn(Modifier.weight(1f)) {
            items(rows) { app ->
                Text("${app.name}\n${app.info.packageName}", Modifier.fillMaxWidth().clickable {
                    scope.launch {
                        status = "কপি হচ্ছে…"
                        status = withContext(Dispatchers.IO) { runCatching { export(app, folder) }.getOrElse { "ব্যর্থ: ${it.message}" } }
                    }
                }.padding(8.dp), fontSize = 13.sp)
            }
        }
    }
}
