package dev.rikumi.flymemod

internal fun runRoot(command: String): String? = runCatching {
    val process = ProcessBuilder("su", "-c", command).redirectErrorStream(true).start()
    val output = process.inputStream.bufferedReader().use { it.readText() }
    if (process.waitFor() == 0) output else null
}.getOrNull()
