package ly.anoma.hex.speech

import android.content.Context
import ly.anoma.hex.R

/** What setup's model step — the one after the microphone and the keyboard — shows, as one state machine over what a
 * screen supplies: whether the chosen model's files are on the phone, where the download stands, and whether the
 * person asked for the list again. Plain logic, no Android, so the unit tests walk every path: choosing →
 * downloading → done, or failed with its short line. Nothing here starts a download: only a picked model does. */
internal sealed interface ModelStep {
    /** The chosen model's files are there: the step is over. */
    data object Complete : ModelStep
    /** No model on the phone and nothing running: the list to pick one from. */
    data object Choose : ModelStep
    /** Transferring: the friendly line's megabytes and the thin bar's fraction. */
    data class Downloading(val bytes: Long, val of: Long) : ModelStep
    /** The manifest being read. */
    data object Preparing : ModelStep
    /** The Wi-Fi-only download waiting for an unmetered network. */
    data object WaitForWifi : ModelStep
    /** A file's hash being verified. */
    data object Verifying : ModelStep
    /** Over: the short human line for [FluidModelFailure], the technical sentence behind Подробности. */
    data class Failed(val failure: FluidModelFailure, val reason: String) : ModelStep
}

/** The step for these inputs: a download begun elsewhere (Settings, say) is followed here, never restarted; one that
 * was cancelled, or whose files are gone since, leaves the list. [picking]: "Another model" was tapped. */
internal fun modelStep(present: Boolean, download: FluidModelState, picking: Boolean): ModelStep =
    when {
        picking -> ModelStep.Choose
        present -> ModelStep.Complete
        download is FluidModelState.Downloading -> ModelStep.Downloading(download.bytes, download.of)
        download is FluidModelState.Fetching -> ModelStep.Preparing
        download is FluidModelState.WaitingForWifi -> ModelStep.WaitForWifi
        download is FluidModelState.Verifying -> ModelStep.Verifying
        download is FluidModelState.Failed -> ModelStep.Failed(download.failure, download.reason)
        else -> ModelStep.Choose
    }

/** The models the step offers: every one Hex downloads itself, the lightest first by [bytes] of its manifest. The
 * person's own model (a link to type) and no model at all stay in Settings. */
internal fun setupModels(bytes: (LocalModel) -> Long?): List<LocalModel> =
    LocalModel.entries.filter { it.dir != null }.sortedBy { bytes(it) ?: Long.MAX_VALUE }

/** Whether dictation can run on this choice as the phone is: its files are there, or it needs none. */
internal fun LocalModel.onPhone(context: Context): Boolean = this == LocalModel.None || resolver(context).present(context)

/** The name of the model the download in progress, or the last one, is for. */
internal fun downloadTitle(context: Context): String =
    (LocalModel.entries.firstOrNull { it.dir == FluidModelDownload.target } ?: LocalModel.Custom).title(context)

/** Whether setup reaches the step at all: the files missing and the step not already stood down — or a download
 * running that they belong to, wherever it was started, so setup follows it instead of asking again. */
internal fun modelStepNeeded(present: Boolean, download: FluidModelState, offered: Boolean): Boolean =
    download.active || (!present && !offered)

/** The keyboard strip's model line — what a dictation that found neither server nor files leaves in it: the
 * download's percent while one runs, its one-word state before the manifest has said how big, else the offer
 * whose tap opens the download screen. Waiting for Wi-Fi reads as the offer, not as progress that never moves. */
internal sealed interface ModelOfferLine {
    data object Offer : ModelOfferLine
    data object Busy : ModelOfferLine
    data class Progress(val percent: Int) : ModelOfferLine
}

internal fun modelOfferLine(download: FluidModelState): ModelOfferLine = when (download) {
    is FluidModelState.Downloading -> ModelOfferLine.Progress(FluidModelFiles.percent(download.bytes, download.of))
    is FluidModelState.Fetching, is FluidModelState.Verifying -> ModelOfferLine.Busy
    else -> ModelOfferLine.Offer
}

/** A failure's short human line, the one of the three a person chooses by; the sentence that says exactly what
 * went wrong stays behind the button that reveals it. */
internal val FluidModelFailure.line get() = when (this) {
    FluidModelFailure.Connection -> R.string.setup_model_failed_connection
    FluidModelFailure.Space -> R.string.setup_model_failed_space
    FluidModelFailure.Source -> R.string.setup_model_failed_source
}
