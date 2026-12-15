package ly.anoma.hex.speech

import android.content.Context
import ly.anoma.hex.R

/** What Settings › Dictation's model list says about a model's size: the files' footprint once they are on the
 * phone, else the manifest's sum rounded to the nearest 10 MB — and for a GigaAM variant whose encoder a sibling
 * already holds, only the bytes still to fetch. */
internal sealed interface ModelSize {
    /** The model's files are on the phone: [bytes] is their combined footprint. */
    data class OnPhone(val bytes: Long) : ModelSize
    /** A download ahead: [bytes] from the manifest, and [left] when a sibling GigaAM already holds the shared
     * encoder — what is still to fetch (else null, and the whole model is the download). */
    data class Ahead(val bytes: Long, val left: Long?) : ModelSize
    /** Nothing to say: no bundled manifest, and nothing on the phone yet (the person's own model, by a link). */
    data object Unknown : ModelSize
}

/** The sizes the models in Settings › Dictation's list show. Every bundled model's manifest is in the APK, so a
 * size is known without the network: the sum of the manifest's files, rounded to the nearest 10 MB before a
 * download ("about 250 MB"), and the files' footprint in whole megabytes once they are on the phone. A GigaAM
 * variant whose encoder another GigaAM already holds says only what is left to fetch — the manifest's files minus
 * the files the sibling has, by name, size and checksum. The person's own model by a link has no manifest here:
 * nothing is said until its file is on the phone. */
internal object ModelSizes {
    private const val MB = 1_000_000L
    private const val TEN_MB = 10_000_000L

    /** A manifest's bytes rounded to the nearest 10 MB, the "about" of a download ahead. */
    fun approxMb(bytes: Long): Int = ((bytes + TEN_MB / 2) / TEN_MB * 10).toInt()

    /** Bytes as whole megabytes, rounded half up — the footprint of files on the phone. */
    fun wholeMb(bytes: Long): Int = ((bytes + MB / 2) / MB).toInt()

    /** What is still to fetch of [manifest] once [sibling]'s files are on the phone: every file the sibling
     * holds — the same name, size and checksum — is taken off the total. */
    fun left(manifest: FluidModelManifest.Manifest, sibling: FluidModelManifest.Manifest): Long {
        val held = sibling.files.map { Triple(it.name, it.size, it.sha256) }.toSet()
        return manifest.files.filter { Triple(it.name, it.size, it.sha256) !in held }.sumOf { it.size }
    }

    /** The size a model's row says: its files' footprint when they are there, else its manifest's bytes and, for
     * a GigaAM variant whose encoder a sibling holds, what is left to fetch. */
    fun of(app: Context, model: LocalModel, status: FluidSpeechPro.Status?): ModelSize {
        if (status?.present == true) return ModelSize.OnPhone(status.bytes)
        val manifest = manifest(app, model) ?: return ModelSize.Unknown
        return ModelSize.Ahead(manifest.bytes, left(app, model, manifest))
    }

    /** The size part of a row's note, in the phone's own words; null when there is nothing to say (the caller
     * then says "not downloaded" instead). */
    fun note(app: Context, size: ModelSize): String? = when (size) {
        is ModelSize.OnPhone -> app.getString(R.string.dictation_local_size_downloaded, wholeMb(size.bytes))
        is ModelSize.Ahead -> size.left?.let { app.getString(R.string.dictation_local_size_shared, wholeMb(it)) }
            ?: app.getString(R.string.dictation_local_size_approx, approxMb(size.bytes))
        ModelSize.Unknown -> null
    }

    /** The bundled manifests, read once per process from the APK's assets — never the network. */
    private val manifests = HashMap<String, FluidModelManifest.Manifest>()

    /** The model's bundled manifest, or null when it has none (the person's own, or no model at all). */
    fun manifest(app: Context, model: LocalModel): FluidModelManifest.Manifest? {
        val asset = model.manifestAsset ?: return null
        val dir = model.dir ?: return null
        synchronized(manifests) {
            manifests[asset]?.let { return it }
            val parsed = runCatching {
                app.assets.open(asset).use { input ->
                    FluidModelManifest.parse(input.readBytes().toString(Charsets.UTF_8), dir)
                }
            }.getOrNull()
            if (parsed != null) manifests[asset] = parsed
            return parsed
        }
    }

    /** The three GigaAM variants, whose encoder, vocab and config are one file in all three. */
    private val GIGAAM = mapOf(
        LocalModel.GigaAmV4 to GigaAmV4,
        LocalModel.GigaAmDev to GigaAmDev,
        LocalModel.GigaAmDev10K to GigaAmDev10K,
    )

    /** What a GigaAM variant has left to fetch when another GigaAM's files are on the phone: its own manifest's
     * bytes less the files the sibling holds. Null for any other model, and when no sibling is there. */
    private fun left(app: Context, model: LocalModel, manifest: FluidModelManifest.Manifest): Long? {
        val sibling = GIGAAM.filterKeys { it != model }.entries.firstOrNull { it.value.status(app).present } ?: return null
        val held = manifest(app, sibling.key) ?: return null
        // Only a real saving is worth the "only" wording: a sibling that shares nothing leaves the whole download.
        return left(manifest, held).takeIf { it < manifest.bytes }
    }
}
