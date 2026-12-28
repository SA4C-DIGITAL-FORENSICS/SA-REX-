package com.sa4c.sarex

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.drawable.toBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/** Time stamp of an untouched working copy; any repack changes it. */
const val CLEAN_STAMP = 1000L
val IMAGE_TYPES = listOf("png", "jpg", "jpeg", "webp", "gif", "bmp")

private fun style(name: String, folder: Boolean): Pair<String, Color> = if (folder) "📁" to Color(0xFFFFD54F) else
    when (name.substringAfterLast('.', "").lowercase()) {
        "apk", "apks", "xapk" -> "🤖" to Color(0xFF81C784)
        "zip", "jar", "rar", "7z", "tar", "gz" -> "📦" to Color(0xFFFFB74D)
        "dex", "smali", "so" -> "⚙️" to Color(0xFF4DD0E1)
        "xml", "arsc", "json", "java", "kt", "js", "sh", "html", "py" -> "🧩" to Color(0xFF64B5F6)
        in IMAGE_TYPES -> "🖼️" to Color(0xFFF48FB1)
        "mp3", "mp4", "mkv", "wav", "ogg", "m4a", "3gp" -> "🎬" to Color(0xFFCE93D8)
        "pdf" -> "📕" to Color(0xFFE57373)
        else -> "📄" to Color(0xFFE0E0E0)
    }

private fun sizeText(n: Long) = when {
    n < 0 -> ""
    n < 1024 -> "$n B"
    n < 1024 * 1024 -> "${n / 1024} KB"
    else -> "%.1f MB".format(n / 1048576.0)
}

@Composable
fun FileRow(name: String, folder: Boolean, size: Long, file: File?, selected: Boolean, modifier: Modifier) {
    val pm = LocalContext.current.packageManager
    val (emoji, color) = style(name, folder)
    val icon by produceState<androidx.compose.ui.graphics.ImageBitmap?>(null, file?.path, size) {
        value = if (file == null || folder || !name.endsWith(".apk", true)) null else withContext(Dispatchers.IO) {
            runCatching {
                val app = pm.getPackageArchiveInfo(file.path, 0)!!.applicationInfo!!
                app.sourceDir = file.path
                app.publicSourceDir = file.path
                app.loadIcon(pm).toBitmap(96, 96).asImageBitmap()
            }.getOrNull()
        }
    }
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        val image = icon
        if (selected) Text("✅", Modifier.width(28.dp))
        else if (image != null) Image(image, null, Modifier.size(28.dp))
        else Text(emoji, Modifier.width(28.dp), fontSize = 18.sp)
        Spacer(Modifier.width(6.dp))
        Column {
            Text(name, fontSize = 12.sp, color = color, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (!folder) Text(sizeText(size), fontSize = 10.sp, color = Color.Gray)
        }
    }
}

/** Shown when leaving an APK that has unsaved changes. */
@Composable
fun ExitApkDialog(onAuto: () -> Unit, onOwnKey: () -> Unit, onDiscard: () -> Unit, onStay: () -> Unit) {
    AlertDialog(onDismissRequest = onStay, title = { Text("APK বদলেছে") },
        text = { Column {
            Button(onAuto, Modifier.fillMaxWidth()) { Text("সেভ ও বের হোন (Auto sign)") }
            Button(onOwnKey, Modifier.fillMaxWidth()) { Text("সেভ, নিজের key দিয়ে sign") }
            OutlinedButton(onDiscard, Modifier.fillMaxWidth()) { Text("সেভ না করে বের হোন") }
        } },
        confirmButton = { TextButton(onStay) { Text("থাকুন") } })
}

@Composable
fun ImageViewer(name: String, data: ByteArray, onClose: () -> Unit) {
    val image = remember {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(data, 0, data.size, o)
        o.inSampleSize = 1
        while (maxOf(o.outWidth, o.outHeight) / o.inSampleSize > 2048) o.inSampleSize *= 2
        o.inJustDecodeBounds = false
        BitmapFactory.decodeByteArray(data, 0, data.size, o)?.asImageBitmap()
    }
    AlertDialog(onDismissRequest = onClose, title = { Text(name, fontSize = 14.sp) },
        text = { Column(Modifier.verticalScroll(rememberScrollState())) {
            if (image == null) Text("ছবিটি খোলা গেল না") else Image(image, name, Modifier.fillMaxWidth())
        } },
        confirmButton = { TextButton(onClose) { Text("বন্ধ") } })
}
