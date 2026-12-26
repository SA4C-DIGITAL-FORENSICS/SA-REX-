package com.sa4c.sarex

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.ComponentInfo
import android.content.pm.PackageManager
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import java.util.zip.ZipFile

data class Result(
    val summary: List<String>, val permissions: List<String>, val components: List<String>,
    val findings: List<String>, val classes: List<String>, val urls: List<String>, val files: List<String>, val manifest: String = ""
) {
    fun report() = listOf("SUMMARY" to summary, "FINDINGS" to findings, "PERMISSIONS" to permissions,
        "COMPONENTS" to components, "URLS" to urls, "CLASSES" to classes, "FILES" to files)
        .joinToString("\n\n") { (t, l) -> "== $t ==\n" + l.joinToString("\n") }
}

private const val MAX_DEX = 48L * 1024 * 1024
// size limit for untrusted input: protects storage and memory
fun java.io.InputStream.copyLimited(out: java.io.OutputStream, limit: Long) {
    val buf = ByteArray(65536)
    var total = 0L
    while (true) {
        val n = read(buf)
        if (n < 0) return
        total += n
        require(total <= limit) { "ফাইল অনুমোদিত সীমার চেয়ে বড়" }
        out.write(buf, 0, n)
    }
}

private fun ByteArray.hex() = joinToString("") { "%02x".format(it) }

@Suppress("DEPRECATION")
fun analyze(context: Context, apk: File): Result {
    val pm = context.packageManager
    val flags = PackageManager.GET_PERMISSIONS or PackageManager.GET_ACTIVITIES or PackageManager.GET_SERVICES or
        PackageManager.GET_RECEIVERS or PackageManager.GET_PROVIDERS or PackageManager.GET_SIGNING_CERTIFICATES
    val info = pm.getPackageArchiveInfo(apk.path, flags) ?: error("বৈধ APK নয়, অথবা এই ফোনে পড়া যাচ্ছে না")
    val app = info.applicationInfo ?: error("Application তথ্য পাওয়া যায়নি")

    val digest = MessageDigest.getInstance("SHA-256")
    apk.inputStream().use { s -> val b = ByteArray(65536); while (true) { val n = s.read(b); if (n < 0) break; digest.update(b, 0, n) } }
    val summary = mutableListOf("Package: ${info.packageName}", "Version: ${info.versionName}",
        "Min SDK: ${app.minSdkVersion}  |  Target SDK: ${app.targetSdkVersion}",
        "আকার: ${apk.length() / 1024} KB", "SHA-256: ${digest.digest().hex()}")
    info.signingInfo?.apkContentsSigners?.forEach {
        summary += "Certificate SHA-256: " + MessageDigest.getInstance("SHA-256").digest(it.toByteArray()).hex()
    }

    val components = mutableListOf<String>()
    var exported = 0
    // explicit ComponentInfo type: a mixed array list here failed ART verification
    fun addComponents(type: String, list: Array<out ComponentInfo>?) {
        if (list == null) return
        for (item: ComponentInfo in list) {
            if (item.exported) exported++
            components += "$type: ${item.name}" + if (item.exported) "  [exported]" else ""
        }
    }
    addComponents("Activity", info.activities)
    addComponents("Service", info.services)
    addComponents("Receiver", info.receivers)
    addComponents("Provider", info.providers)

    val findings = mutableListOf<String>()
    if (app.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0) findings += "সম্ভাব্য ঝুঁকি: debuggable চালু"
    if (app.flags and ApplicationInfo.FLAG_ALLOW_BACKUP != 0) findings += "পর্যালোচনা করুন: allowBackup চালু"
    if (app.flags and ApplicationInfo.FLAG_USES_CLEARTEXT_TRAFFIC != 0) findings += "সম্ভাব্য ঝুঁকি: cleartext traffic অনুমোদিত"
    if (exported > 0) findings += "পর্যালোচনা করুন: $exported টি exported component"

    val classes = mutableListOf<String>()
    val urls = sortedSetOf<String>()
    val files = mutableListOf<String>()
    val urlRegex = Regex("https?://[A-Za-z0-9._~:/?#@!&=%+-]{4,200}")
    ZipFile(apk).use { zip ->
        require(zip.size() <= 100_000) { "APK-তে অস্বাভাবিক বেশি ফাইল" }
        for (e in zip.entries()) {
            files += "${e.name}  (${e.size} B)"
            if (!e.name.matches(Regex("classes\\d*\\.dex"))) continue
            if (e.size > MAX_DEX) { findings += "${e.name} খুব বড়, বাদ দেওয়া হয়েছে"; continue }
            runCatching {
                val bytes = java.io.ByteArrayOutputStream().also { o -> zip.getInputStream(e).use { it.copyLimited(o, MAX_DEX) } }.toByteArray()
                classes += dexClasses(bytes)
                dexUrls(bytes, urlRegex, urls)
            }.onFailure { findings += "${e.name} পড়া যায়নি: ${it.message}" }
        }
    }
    val abis = files.filter { it.startsWith("lib/") }.map { it.split("/")[1] }.distinct()
    summary += "Native ABI: " + abis.joinToString().ifEmpty { "নেই" }
    summary += "Class: ${classes.size}  |  Component: ${components.size}"

    return Result(summary, info.requestedPermissions?.toList() ?: emptyList(), components, findings,
        classes.sorted(), urls.toList(), files.sorted(),
        runCatching { manifestXml(context, info, apk) }.getOrElse { "Manifest পড়া যায়নি: ${it.message}" })
}

private fun dexUrls(d: ByteArray, regex: Regex, out: MutableSet<String>) {
    val b = ByteBuffer.wrap(d).order(ByteOrder.LITTLE_ENDIAN)
    val table = b.getInt(0x3C)
    for (i in 0 until b.getInt(0x38)) {
        if (out.size >= 1000) return
        var p = b.getInt(table + i * 4)
        while (d[p++].toInt() and 0x80 != 0) { }
        if (p + 8 >= d.size || d[p] != 'h'.code.toByte() || d[p + 1] != 't'.code.toByte()) continue
        var end = p
        while (d[end] != 0.toByte()) end++
        regex.find(String(d, p, end - p, Charsets.UTF_8))?.let { out += it.value }
    }
}

private fun dexClasses(d: ByteArray): List<String> {
    val b = ByteBuffer.wrap(d).order(ByteOrder.LITTLE_ENDIAN)
    val strings = b.getInt(0x3C)
    val types = b.getInt(0x44)
    val count = b.getInt(0x60)
    val defs = b.getInt(0x64)
    return List(count) { i ->
        val type = b.getInt(defs + i * 32)
        var p = b.getInt(strings + b.getInt(types + type * 4) * 4)
        while (d[p++].toInt() and 0x80 != 0) { }
        var end = p
        while (d[end] != 0.toByte()) end++
        String(d, p, end - p, Charsets.UTF_8).removePrefix("L").removeSuffix(";").replace('/', '.')
    }
}
