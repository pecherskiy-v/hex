package ly.anoma.hex.speech

import ly.anoma.hex.R

/** What setup's model step — the one after the microphone and the keyboard — shows and does, as one state
 * machine over what a screen supplies: whether the model's files are on the phone ([present]), whether the
 * network charges for data, where the download stands, and whether the step already had its chance
 * ([offered]: it started a download by itself, or asked its mobile-data question). Plain logic, no Android, so
 * the unit tests walk every path: missing → asking or downloading → done, or failed with its short line. */
internal sealed interface ModelStep {
    /** The files are there — or the download just finished: the step is over. */
    data object Complete : ModelStep
    /** Files missing, nothing running, unmetered: the download starts by itself, no extra tap. */
    data object Start : ModelStep
    /** Mobile data, and the question hasn't been asked yet: ask it once — about 800 MB. */
    data object Ask : ModelStep
    /** The step already had its chance — a download it started, or its question answered (either way, or
     * cancelled from the notification): it stands down and setup goes on. */
    data object StandDown : ModelStep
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

/** The step for these inputs; the download's own state always wins over what the step would start, so a
 * download begun elsewhere (Home's card, Settings, the keyboard's offer) is followed here, never restarted.
 * Once the step has had its chance ([offered]) it never starts or asks again — however the network changed. */
internal fun modelStep(present: Boolean, metered: Boolean, download: FluidModelState, offered: Boolean): ModelStep =
    when {
        present -> ModelStep.Complete
        download is FluidModelState.Done -> ModelStep.Complete
        download is FluidModelState.Downloading -> ModelStep.Downloading(download.bytes, download.of)
        download is FluidModelState.Fetching -> ModelStep.Preparing
        download is FluidModelState.WaitingForWifi -> ModelStep.WaitForWifi
        download is FluidModelState.Verifying -> ModelStep.Verifying
        download is FluidModelState.Failed -> ModelStep.Failed(download.failure, download.reason)
        metered && !offered -> ModelStep.Ask
        offered -> ModelStep.StandDown
        else -> ModelStep.Start
    }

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
