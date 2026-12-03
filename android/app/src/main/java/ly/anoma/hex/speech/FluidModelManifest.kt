package ly.anoma.hex.speech

import java.net.URI
import ly.anoma.hex.words.Json
import ly.anoma.hex.words.StrictJson

/** Fluid Speech Pro's download manifest: the JSON a source serves at the address Settings › Dictation names —
 * Hugging Face by default, a person's own computer if they set one — read with the words file's strict parser
 * (org.json is lenient, and neither it nor android.util.JsonReader runs in JVM unit tests). Plain Kotlin, so
 * everything here is tested: what a manifest must look like, and where each of its files downloads from. */
internal object FluidModelManifest {
    /** Where the files come from unless Settings names another source: the manifest beside them. */
    const val DEFAULT_URL = "https://huggingface.co/Valeriy-P/fluid-speech-pro-onnx/resolve/main/manifest.json"

    /** One file of the model: its name in models/fluid-speech-pro, its exact size, its SHA-256 as 64 hex digits,
     * and the address it downloads from when the manifest gives one of its own (else its name, against the
     * manifest's address). */
    data class File(val name: String, val size: Long, val sha256: String, val url: String?)

    data class Manifest(val version: String, val files: List<File>) {
        val bytes: Long get() = files.sumOf { it.size }
    }

    /** A plain file name — a letter or digit, then letters, digits, dots, hyphens and underscores — so a manifest
     * can never reach out of the model's own directory with ../ or a nested path. */
    private val NAME = Regex("[A-Za-z0-9][A-Za-z0-9._-]{0,127}")
    private val SHA256 = Regex("[0-9a-f]{64}")
    /** The one type of a person's own model Hex runs today: onnx-asr's NeMo Conformer TDT, Fluid Speech Pro's layout. */
    const val CUSTOM_TYPE = "nemo-conformer-tdt"
    /** More files than any model has, and fewer than a damaged manifest can list. */
    private const val MAX_FILES = 64

    /** Reads a manifest. Null when it isn't one Hex can take: not JSON, a field of the wrong shape, a name that
     * isn't a plain file name, a checksum that isn't 64 hex digits, a size that isn't a whole positive number,
     * no files, a name twice, or a model that isn't Fluid Speech Pro. Fields Hex doesn't know are left alone, so
     * a manifest may grow. */
    fun parse(text: String, model: String = FluidSpeechPro.DIR): Manifest? = runCatching {
        val root = StrictJson.parse(text) as? Json.Obj ?: return null
        // A person's own model names itself as it likes; what it must say is its type, which Hex can run.
        if (model == CustomTdt.DIR) {
            if ((root.members["type"] as? Json.Str)?.value != CUSTOM_TYPE) return null
        } else if ((root.members["model"] as? Json.Str)?.value != model) return null
        val version = (root.members["version"] as? Json.Str)?.value?.takeIf(String::isNotEmpty) ?: return null
        val files = (root.members["files"] as? Json.Arr)?.items?.map { entry ->
            val file = entry as? Json.Obj ?: return null
            val name = (file.members["name"] as? Json.Str)?.value ?: return null
            if (!NAME.matches(name)) return null
            val size = (file.members["size"] as? Json.Num)?.text?.toLongOrNull() ?: return null
            if (size <= 0) return null
            val sha256 = (file.members["sha256"] as? Json.Str)?.value?.lowercase() ?: return null
            if (!SHA256.matches(sha256)) return null
            FluidModelManifest.File(name, size, sha256, (file.members["url"] as? Json.Str)?.value?.takeIf(String::isNotEmpty))
        } ?: return null
        if (files.isEmpty() || files.size > MAX_FILES || files.map { it.name }.distinct().size != files.size) return null
        Manifest(version, files)
    }.getOrNull()

    /** The address a file downloads from: its own when the manifest gives one (absolute, whatever it names), else
     * its name resolved against the manifest's address, so a manifest lists bare names beside itself. Null when
     * either address is too broken to resolve. */
    fun url(manifestUrl: String, file: File): String? = runCatching {
        URI(manifestUrl).resolve(URI(file.url ?: file.name)).toString()
    }.getOrNull()

    /** The host (with its port) an address names, for the line under Settings' Model source field. */
    fun host(url: String): String? = runCatching { URI(url).authority }.getOrNull()
}
