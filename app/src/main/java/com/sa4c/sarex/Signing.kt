package com.sa4c.sarex

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.android.apksig.ApkSigner
import com.android.apksig.ApkVerifier
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.security.KeyStore
import java.security.MessageDigest
import java.security.PrivateKey
import java.security.cert.X509Certificate

/** Signs with the user's own PKCS12 or BKS keystore. The password is never saved. */
private fun signWith(apk: File, store: File, password: CharArray, wantedAlias: String, v1: Boolean, v2: Boolean, v3: Boolean): File {
    require(v1 || v2) { "v1 বা v2 অন্তত একটি দিন" }
    val type = if (store.extension.equals("bks", true)) "BKS" else "PKCS12"
    val keys = KeyStore.getInstance(type)
    store.inputStream().use { keys.load(it, password) }
    val alias = wantedAlias.ifBlank { keys.aliases().toList().firstOrNull { keys.isKeyEntry(it) } ?: error("key নেই") }
    val key = keys.getKey(alias, password) as? PrivateKey ?: error("এই alias-এ private key নেই")
    val chain = keys.getCertificateChain(alias).map { it as X509Certificate }
    val out = File(apk.parentFile, "${apk.nameWithoutExtension}_signed.apk")
    require(!out.exists()) { "${out.name} আগে থেকেই আছে" }
    ApkSigner.Builder(listOf(ApkSigner.SignerConfig.Builder("CERT", key, chain).build()))
        .setInputApk(apk).setOutputApk(out).setMinSdkVersion(24)
        .setV1SigningEnabled(v1).setV2SigningEnabled(v2).setV3SigningEnabled(v3 && v2).build().sign()
    return out
}

private fun verify(apk: File): String {
    val result = ApkVerifier.Builder(apk).setMinCheckedPlatformVersion(24).build().verify()
    val certificates = result.signerCertificates.joinToString("\n") { cert ->
        cert.subjectX500Principal.name + "\nSHA-256: " +
            MessageDigest.getInstance("SHA-256").digest(cert.encoded).joinToString("") { "%02x".format(it) }
    }
    return "Signature " + (if (result.isVerified) "সঠিক" else "সঠিক নয়") +
        "\nv1: ${result.isVerifiedUsingV1Scheme}  v2: ${result.isVerifiedUsingV2Scheme}  v3: ${result.isVerifiedUsingV3Scheme}\n" +
        certificates + result.errors.take(5).joinToString("") { "\n$it" }
}

@Composable
fun SignScreen(apk: File, folder: File, onClose: () -> Unit) {
    val scope = rememberCoroutineScope()
    val stores = remember { folder.listFiles().orEmpty().filter { it.extension.lowercase() in listOf("p12", "pfx", "bks", "keystore") } }
    var store by remember { mutableStateOf(stores.firstOrNull()) }
    var password by remember { mutableStateOf("") }
    var alias by remember { mutableStateOf("") }
    var v1 by remember { mutableStateOf(true) }
    var v2 by remember { mutableStateOf(true) }
    var v3 by remember { mutableStateOf(true) }
    var status by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    fun work(block: () -> String) = scope.launch {
        busy = true
        status = "কাজ চলছে…"
        status = withContext(Dispatchers.IO) { try { block() } catch (e: Throwable) { "ব্যর্থ: ${e.message ?: e}" } }
        busy = false
    }
    BackHandler { if (!busy) onClose() }

    Column(Modifier.fillMaxSize().padding(12.dp).verticalScroll(rememberScrollState())) {
        TextButton(onClose, enabled = !busy) { Text("✕ বন্ধ") }
        Text(apk.name)
        Button({ work { verify(apk) } }, enabled = !busy) { Text("বর্তমান signature যাচাই") }
        Text("Keystore (অন্য পাশের ফোল্ডার থেকে):")
        if (stores.isEmpty()) Text("কোনো .p12 / .pfx / .bks / .keystore ফাইল নেই", fontSize = 12.sp)
        stores.forEach { file ->
            Row(verticalAlignment = Alignment.CenterVertically) { RadioButton(store == file, { store = file }); Text(file.name) }
        }
        OutlinedTextField(password, { password = it }, label = { Text("Password") }, singleLine = true,
            visualTransformation = PasswordVisualTransformation())
        OutlinedTextField(alias, { alias = it }, label = { Text("Alias (খালি রাখলে প্রথমটি)") }, singleLine = true)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Checkbox(v1, { v1 = it }); Text("v1")
            Checkbox(v2, { v2 = it }); Text("v2")
            Checkbox(v3, { v3 = it }); Text("v3")
        }
        Button({
            val file = store!!
            work {
                val out = signWith(apk, file, password.toCharArray(), alias.trim(), v1, v2, v3)
                "তৈরি: ${out.name}\n" + verify(out)
            }
        }, enabled = !busy && store != null) { Text("Sign করুন") }
        if (status.isNotEmpty()) Text(status, fontSize = 12.sp)
    }
}
