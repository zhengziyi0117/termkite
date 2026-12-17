package io.github.zhengziyi0117.termkite.data

import java.io.DataInputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest

internal class FontTooLarge : IOException()
internal class InvalidFont : IOException()

/** Only touches app-owned files; SAF names are display strings, never path components. */
internal object TerminalFontFiles {
    const val MAX_MIB = 32
    private val managedName = Regex("terminal-[0-9a-f]{64}\\.(ttf|otf)")

    fun displayName(raw: String?, fallback: String): String =
        raw?.substringAfterLast('/')?.substringAfterLast('\\')
            ?.filterNot { it.isISOControl() || Character.getType(it) == Character.FORMAT.toInt() }
            ?.trim()?.take(100)?.takeIf { it.isNotBlank() } ?: fallback

    /** Validate unreferenced bytes first. A changed font gets a different Compose/typeface cache key. */
    fun install(
        dir: File,
        input: InputStream,
        limit: Long = MAX_MIB * 1024L * 1024L,
        canLoad: (File) -> Boolean,
    ): File {
        if (!dir.isDirectory && !dir.mkdirs()) throw IOException("Font directory unavailable")
        val stage = File.createTempFile("pending-", ".tmp", dir)
        try {
            val digest = MessageDigest.getInstance("SHA-256")
            stage.outputStream().use { output ->
                val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                var size = 0L
                while (true) {
                    val n = input.read(buffer)
                    if (n < 0) break
                    if (n == 0) throw IOException("Font stream stalled")
                    size += n
                    if (size > limit) throw FontTooLarge()
                    digest.update(buffer, 0, n)
                    output.write(buffer, 0, n)
                }
                output.fd.sync()
            }
            if (stage.length() < 12) throw InvalidFont()
            val suffix = when (DataInputStream(stage.inputStream()).use { it.readInt() }) {
                0x00010000, 0x74727565 -> "ttf"
                0x4f54544f -> "otf"
                else -> throw InvalidFont()
            }
            if (!canLoad(stage)) throw InvalidFont()
            val key = digest.digest().joinToString("") { "%02x".format(it) }
            val file = File(dir, "terminal-$key.$suffix")
            Files.move(stage.toPath(), file.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
            return file
        } finally {
            stage.delete()
        }
    }

    /** Called only under the import lock. Never remove an active or persisted selection or a legacy file. */
    fun prune(dir: File, keepPaths: Set<String?>) {
        dir.listFiles()?.filter { file ->
            file.isFile && file.absolutePath !in keepPaths &&
                (managedName.matches(file.name) || (file.name.startsWith("pending-") && file.name.endsWith(".tmp")))
        }?.forEach { it.delete() }
    }
}
