package com.sa4c.sarex

import android.widget.MediaController
import android.widget.VideoView
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import java.io.File
import java.util.zip.ZipFile

val MEDIA_TYPES = listOf("mp3", "mp4", "mkv", "wav", "ogg", "m4a", "3gp", "webm")

@Composable
fun MediaDialog(file: File, onClose: () -> Unit) {
    AlertDialog(onDismissRequest = onClose, title = { Text(file.name) },
        text = { AndroidView({ context -> VideoView(context).apply {
            setMediaController(MediaController(context).also { it.setAnchorView(this) })
            setVideoPath(file.path)
            setOnPreparedListener { start() }
        } }, Modifier.fillMaxWidth().height(240.dp)) },
        confirmButton = { TextButton(onClose) { Text("বন্ধ") } })
}

/** .apks / .xapk / .apkm -> one signed APK beside it. */
fun mergeSplits(source: File, cache: File) {
    val out = File(source.parentFile, "${source.nameWithoutExtension}_merged.apk")
    require(!out.exists()) { "${out.name} আগে থেকেই আছে" }
    val folder = File(cache, "splits").apply { deleteRecursively(); mkdirs() }
    ZipFile(source).use { zip ->
        zip.entries().asSequence().filter { it.name.endsWith(".apk", true) }.forEach { e ->
            zip.getInputStream(e).use { input -> File(folder, File(e.name).name).outputStream().use { input.copyTo(it) } }
        }
    }
    require(!folder.list().isNullOrEmpty()) { "ভেতরে কোনো APK নেই" }
    val temp = File(cache, "merged.apk")
    ApkTools.merge(folder, temp)
    sign(temp, out)
    temp.delete()
    folder.deleteRecursively()
}
