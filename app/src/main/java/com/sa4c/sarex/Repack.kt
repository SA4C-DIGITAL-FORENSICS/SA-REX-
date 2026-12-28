package com.sa4c.sarex

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import com.android.apksig.ApkSigner
import java.io.File
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.PrivateKey
import java.security.cert.X509Certificate
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

private val SIGNATURE = Regex("META-INF/([^/]+\\.(SF|RSA|DSA|EC)|MANIFEST\\.MF)")

// signing key is created on this phone and never leaves AndroidKeyStore
fun sign(input: File, output: File) {
    val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
    if (!store.containsAlias("sarex-sign")) {
        KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_RSA, "AndroidKeyStore").apply {
            initialize(KeyGenParameterSpec.Builder("sarex-sign", KeyProperties.PURPOSE_SIGN).setKeySize(2048)
                .setDigests(KeyProperties.DIGEST_SHA256, KeyProperties.DIGEST_SHA512)
                .setSignaturePaddings(KeyProperties.SIGNATURE_PADDING_RSA_PKCS1).build())
        }.generateKeyPair()
    }
    val signer = ApkSigner.SignerConfig.Builder("SAREX", store.getKey("sarex-sign", null) as PrivateKey,
        listOf(store.getCertificate("sarex-sign") as X509Certificate)).build()
    ApkSigner.Builder(listOf(signer)).setInputApk(input).setOutputApk(output).setMinSdkVersion(24)
        .setV1SigningEnabled(false).setV2SigningEnabled(true).build().sign()
}

/** Writes a changed copy (the original stays). data == null deletes the entry. */
fun repack(source: File, name: String, data: ByteArray?, temp: File, extra: Map<String, ByteArray> = emptyMap()): File {
    val apk = source.extension.equals("apk", true)
    val out = if (source.nameWithoutExtension.endsWith("_mod")) source
        else File(source.parentFile, "${source.nameWithoutExtension}_mod.${source.extension}")
    val unsigned = File(temp, "unsigned.zip")
    ZipFile(source).use { zip ->
        ZipOutputStream(unsigned.outputStream().buffered()).use { z ->
            for (old in zip.entries()) {
                if (apk && SIGNATURE.matches(old.name)) continue
                if (old.name == name && data == null) continue
                val replaced = if (old.name == name) data else null
                val entry = ZipEntry(old.name)
                if (old.method == ZipEntry.STORED) {
                    entry.method = ZipEntry.STORED
                    entry.size = replaced?.size?.toLong() ?: old.size
                    entry.compressedSize = entry.size
                    entry.crc = replaced?.let { CRC32().apply { update(it) }.value } ?: old.crc
                }
                z.putNextEntry(entry)
                if (replaced != null) z.write(replaced) else zip.getInputStream(old).use { it.copyTo(z) }
                z.closeEntry()
            }
            for ((path, bytes) in extra) {
                require(zip.getEntry(path) == null) { "একই নামে ফাইল আছে: $path" }
                z.putNextEntry(ZipEntry(path)); z.write(bytes); z.closeEntry()
            }
            if (data != null && zip.getEntry(name) == null) {
                z.putNextEntry(ZipEntry(name))
                z.write(data)
                z.closeEntry()
            }
        }
    }
    val done = File(temp, "done.zip")
    done.delete()
    if (apk) sign(unsigned, done) else unsigned.copyTo(done)
    done.copyTo(out, overwrite = true)
    unsigned.delete()
    done.delete()
    return out
}
