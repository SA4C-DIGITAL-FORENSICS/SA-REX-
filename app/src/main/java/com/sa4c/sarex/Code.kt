package com.sa4c.sarex

import android.content.Context
import android.content.pm.PackageInfo
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.sp
import jadx.api.JadxArgs
import jadx.api.JadxDecompiler
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.xmlpull.v1.XmlPullParser
import java.io.File

fun manifestXml(c: Context, info: PackageInfo, apk: File): String {
    val app = info.applicationInfo!!
    app.sourceDir = apk.path
    app.publicSourceDir = apk.path
    val assets = c.packageManager.getResourcesForApplication(app).assets
    for (cookie in 1..64) {
        val xml = runCatching {
            assets.openXmlResourceParser(cookie, "AndroidManifest.xml").use { p ->
                val out = StringBuilder()
                var found: String? = null
                while (p.next() != XmlPullParser.END_DOCUMENT) {
                    val pad = "  ".repeat((p.depth - 1).coerceAtLeast(0))
                    if (p.eventType == XmlPullParser.START_TAG) {
                        if (p.name == "manifest") found = p.getAttributeValue(null, "package")
                        out.append(pad).append('<').append(p.name)
                        for (i in 0 until p.attributeCount)
                            out.append('\n').append(pad).append("    ").append(p.getAttributeName(i))
                                .append("=\"").append(p.getAttributeValue(i)).append('"')
                        out.append(">\n")
                    } else if (p.eventType == XmlPullParser.END_TAG) out.append(pad).append("</").append(p.name).append(">\n")
                }
                if (found == info.packageName) out.toString() else null
            }
        }.getOrNull()
        if (xml != null) return xml
    }
    return "Manifest পড়া যায়নি"
}

private object Decompiler {
    private var key = ""
    private var jadx: JadxDecompiler? = null

    @Synchronized
    fun code(apk: File, name: String, smali: Boolean): String {
        val now = "${apk.lastModified()}:${apk.length()}"
        if (now != key) {
            jadx?.close()
            jadx = null
            val args = JadxArgs()
            args.inputFiles.add(apk)
            args.isSkipResources = true
            args.threadsCount = 1
            jadx = JadxDecompiler(args).also { it.load() }
            key = now
        }
        val top = name.substringBefore('$')
        val cls = jadx!!.classes.firstOrNull { it.rawName == top } ?: error("Class পাওয়া যায়নি")
        return if (smali) cls.smali else cls.code
    }
}

@Composable
fun ColumnScope.CodeView(name: String, onBack: () -> Unit) {
    val c = LocalContext.current
    var smali by remember { mutableStateOf(false) }
    var code by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(name, smali) {
        code = null
        code = withContext(Dispatchers.Default) {
            try { Decompiler.code(File(c.cacheDir, "input.apk"), name, smali) }
            catch (e: OutOfMemoryError) { "Memory কম, এই APK decompile করা গেল না" }
            catch (e: Throwable) { "Decompile ব্যর্থ:\n" + e.stackTraceToString().take(4000) }
        }
    }
    Text(name, fontSize = 13.sp)
    Row {
        TextButton(onBack) { Text("← তালিকা") }
        TextButton({ smali = !smali }, enabled = code != null) { Text(if (smali) "Java দেখুন" else "Smali দেখুন") }
    }
    Text("Decompiled output, মূল source code নয়", fontSize = 11.sp)
    val text = code
    val rows = remember(text) { text?.lines().orEmpty() }
    if (text == null) LinearProgressIndicator(Modifier.fillMaxWidth())
    else SelectionContainer(Modifier.weight(1f)) {
        LazyColumn(Modifier.horizontalScroll(rememberScrollState())) {
            items(rows) { Text(it, fontFamily = FontFamily.Monospace, fontSize = 11.sp, softWrap = false) }
        }
    }
}

private fun sections(r: Result) = listOf("Summary" to r.summary, "Findings" to r.findings, "Permissions" to r.permissions,
    "Components" to r.components, "URLs" to r.urls, "Classes" to r.classes, "Files" to r.files)

fun jsonReport(r: Result): String {
    val o = org.json.JSONObject()
    sections(r).forEach { (t, l) -> o.put(t, org.json.JSONArray(l)) }
    return o.toString(2)
}

fun htmlReport(r: Result): String = "<!doctype html><meta charset=\"utf-8\"><meta http-equiv=\"Content-Security-Policy\" content=\"default-src 'none'\"><title>SA REX Report</title><h1>SA REX Report</h1>" +
    sections(r).joinToString("") { (t, l) ->
        "<h2>$t</h2><ul>" + l.joinToString("") { "<li>" + android.text.TextUtils.htmlEncode(it) + "</li>" } + "</ul>"
    }
