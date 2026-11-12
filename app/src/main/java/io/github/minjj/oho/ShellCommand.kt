package io.github.minjj.oho

import java.util.concurrent.TimeUnit

internal fun command(vararg arguments: String): String {
    val process = ProcessBuilder(*arguments).redirectErrorStream(true).start()
    try {
        check(process.waitFor(2, TimeUnit.SECONDS)) { "Android command timed out" }
        val output = process.inputStream.bufferedReader().use { it.readText() }.trim()
        check(process.exitValue() == 0) { "Android command failed: ${arguments[0]}" }
        return output
    } finally {
        if (process.isAlive) process.destroyForcibly()
    }
}
