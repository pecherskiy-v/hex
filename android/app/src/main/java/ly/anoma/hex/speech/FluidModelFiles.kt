package ly.anoma.hex.speech

import java.io.File
import java.io.FileInputStream
import java.security.MessageDigest

/** A download's files on disk, without any Android: the hash every file is verified with, where a .part file
 * resumes, and how much free space a download insists on. The service follows these rules; the tests check them. */
internal object FluidModelFiles {
    /** A file still being downloaded, and the directory the parts wait in until every file has verified. */
    const val PART = ".part"
    const val STAGING = FluidSpeechPro.DIR + ".download"

    /** A Fluid Speech Pro download needs about this much room — its files, and margin enough that moving them
     * into place never runs against a full disk. Never less than ~850 MB whatever the manifest says. */
    private const val MIN_FREE = 850L * 1024 * 1024
    private const val MARGIN = 50L * 1024 * 1024

    /** The free bytes a download of [bytes] insists on. */
    fun neededFree(bytes: Long): Long = maxOf(bytes + MARGIN, MIN_FREE)

    /** Whether [usable] free bytes are enough to download [bytes]. */
    fun spaceProblem(usable: Long, bytes: Long): Boolean = usable < neededFree(bytes)

    /** A file of a manifest the phone already holds under another model: the same name, size and SHA-256 among the
     * finished models beside [model] under [models] (the three GigaAM v4 variants share one encoder, and their
     * vocab.txt and config.json are the same too). Its path, for the download to copy in place of fetching; null
     * when no sibling has it, or when the one that looks like it hashes to something else. Only a finished model's
     * files count: each was verified when it downloaded, where a staging directory's parts were not. */
    fun alreadyOnPhone(models: File, model: String, name: String, size: Long, sha256: String): File? {
        val own = File(models, model)
        val siblings = models.listFiles()?.filter { it.isDirectory && it != own && !it.name.startsWith(STAGING) }
            ?: return null
        return siblings.asSequence().map { File(it, name) }
            .firstOrNull { it.isFile && it.length() == size && sha256(it) == sha256 }
    }

    /** A file's SHA-256 as 64 lowercase hex digits, streamed so a 750 MB file never sits in memory. */
    fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        FileInputStream(file).use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    /** Where a download of [size] bytes resumes its [part]: at the end of the bytes a network drop left, however
     * few; at 0 when there is no part worth keeping — none, unreadable, empty, or one already as long as the
     * whole file, which nothing more can be added to (the hash then decides whether it is kept or begun again). */
    fun resumeOffset(part: File, size: Long): Long {
        val length = part.length()
        return if (part.isFile && length > 0 && length < size) length else 0L
    }

    /** A download's whole progress line, "45 MB of 850 MB", for Settings and the notification. */
    fun progress(bytes: Long, of: Long): String {
        val done = String.format(java.util.Locale.ROOT, "%.0f MB", bytes / 1e6)
        val total = String.format(java.util.Locale.ROOT, "%.0f MB", of / 1e6)
        return "$done of $total"
    }

    /** A download's percent for the places that show one, 0 before the manifest has said how big it is. */
    fun percent(bytes: Long, of: Long): Int = if (of > 0) ((bytes * 100) / of).toInt().coerceIn(0, 100) else 0

}
