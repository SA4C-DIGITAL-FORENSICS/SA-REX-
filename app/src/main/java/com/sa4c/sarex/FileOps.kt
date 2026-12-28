package com.sa4c.sarex

import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** Batch copy, move, delete or zip. target is the folder that receives the result. */
fun batchFiles(op: String, files: List<File>, target: File?) {
    require(files.isNotEmpty()) { "আগে ফাইল বাছাই করুন" }
    if (op == "delete") {
        files.forEach { require(!it.exists() || it.deleteRecursively()) { "মোছা যায়নি: ${it.name}" } }
        return
    }
    requireNotNull(target) { "অন্য পাশে সাধারণ ফোল্ডার খুলুন" }
    if (op == "zip") {
        val out = File(target, "archive_${System.currentTimeMillis()}.zip")
        ZipOutputStream(out.outputStream().buffered()).use { zip ->
            val used = mutableSetOf<String>()
            for (root in files) root.walkTopDown().filter { it.isFile && it != out }.forEach { file ->
                val name = file.relativeTo(root.parentFile!!).invariantSeparatorsPath
                if (used.add(name)) {
                    zip.putNextEntry(ZipEntry(name))
                    file.inputStream().use { it.copyTo(zip) }
                    zip.closeEntry()
                }
            }
        }
        return
    }
    for (src in files) {
        val to = File(target, src.name)
        require(!to.exists()) { "একই নামে আছে: ${src.name}" }
        require(!(to.canonicalPath + "/").startsWith(src.canonicalPath + "/")) { "নিজের ভেতরে কপি করা যায় না" }
        src.copyRecursively(to)
        if (op == "move") require(src.deleteRecursively()) { "পুরোনোটি মোছা যায়নি: ${src.name}" }
    }
}

/** Matches file names, or text inside files up to 2 MB, in all subfolders. */
fun deepSearch(dir: File, query: String, inContent: Boolean): List<File> {
    require(query.isNotBlank()) { "খোঁজার লেখা দিন" }
    return dir.walkTopDown().onFail { _, _ -> }.filter { file ->
        if (!inContent) file != dir && file.name.contains(query, true)
        else file.isFile && file.length() <= 2_000_000 && runCatching { file.readText().contains(query, true) }.getOrDefault(false)
    }.take(500).toList()
}

/** Extracts a whole archive into a new folder; rejects entries that point outside it. */
fun unzipAll(archive: File, parent: File) {
    val target = File(parent, archive.nameWithoutExtension)
    require(!target.exists()) { "${target.name} আগে থেকেই আছে" }
    require(target.mkdirs()) { "ফোল্ডার তৈরি করা যায়নি" }
    val root = target.canonicalPath + "/"
    var total = 0L
    java.util.zip.ZipFile(archive).use { zip ->
        for (entry in zip.entries()) {
            val out = File(target, entry.name)
            require(out.canonicalPath.startsWith(root)) { "বিপজ্জনক path: ${entry.name}" }
            if (entry.isDirectory) { out.mkdirs(); continue }
            out.parentFile!!.mkdirs()
            zip.getInputStream(entry).use { input -> out.outputStream().use { output ->
                val buffer = ByteArray(65536)
                while (true) {
                    val n = input.read(buffer)
                    if (n < 0) break
                    total += n
                    require(total <= 2L * 1024 * 1024 * 1024) { "2 GB সীমা পার হয়েছে" }
                    output.write(buffer, 0, n)
                }
            } }
        }
    }
}
