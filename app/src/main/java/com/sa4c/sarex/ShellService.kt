package com.sa4c.sarex

import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import kotlin.system.exitProcess

// runs inside the Shizuku process, with shell (or root) permission
class ShellService : IShellService.Stub() {
    override fun destroy() {
        exitProcess(0)
    }

    override fun run(command: String): String {
        val process = ProcessBuilder("/system/bin/sh", "-c", command).redirectErrorStream(true).start()
        val watchdog = thread { if (!process.waitFor(30, TimeUnit.SECONDS)) process.destroyForcibly() }
        val out = StringBuilder()
        process.inputStream.bufferedReader().use { reader ->
            val buffer = CharArray(4096)
            while (out.length < 100_000) {
                val n = reader.read(buffer)
                if (n < 0) break
                out.append(buffer, 0, n)
            }
        }
        process.destroy()
        watchdog.join(1000)
        return out.toString()
    }
}
