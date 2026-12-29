package ly.anoma.hex.speech

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Setup's model step and the keyboard strip's model line, as state machines: what they show for the model's
 * presence, the download's state and whether the list was asked for again. The
 * whole path a fresh install walks is here — choosing → downloading → done, or failed — without a
 * phone, because none of it touches Android. */
class FluidModelStepTest {
    private val missing = false
    private val present = true

    // What the step is before anything has happened ----------------------------------------------------------------

    @Test fun aMissingModelIsChosenByThePersonAndNeverDownloadedByItself() {
        assertEquals(ModelStep.Choose, modelStep(missing, FluidModelState.Idle, picking = false))
        // The last download's files are gone since (deleted in Settings): the list again.
        assertEquals(ModelStep.Choose, modelStep(missing, FluidModelState.Done, picking = false))
    }

    @Test fun filesAlreadyOnThePhoneNeedNoStep() {
        assertEquals(ModelStep.Complete, modelStep(present, FluidModelState.Idle, picking = false))
        assertEquals(ModelStep.Complete, modelStep(present, FluidModelState.Done, picking = false))
    }

    @Test fun anotherModelBringsTheListBackWhateverTheDownloadLeft() {
        assertEquals(ModelStep.Choose, modelStep(missing, FluidModelState.Failed(FluidModelFailure.Space, "full"), picking = true))
        assertEquals(ModelStep.Choose, modelStep(present, FluidModelState.Idle, picking = true))
    }

    @Test fun everyModelHexDownloadsIsOfferedTheLightestFirst() {
        val sizes = mapOf(LocalModel.Fluid to 800L, LocalModel.TinyAsr to 33L, LocalModel.WhisperTiny to 78L)
        val offered = setupModels { sizes[it] }
        assertEquals(listOf(LocalModel.TinyAsr, LocalModel.WhisperTiny, LocalModel.Fluid), offered.take(3))
        assertEquals(LocalModel.entries.toSet() - LocalModel.Custom - LocalModel.None, offered.toSet())
    }

    // What the step follows while the download runs ----------------------------------------------------------------

    @Test fun theDownloadIsFollowedWhateverStartedIt() {
        assertEquals(ModelStep.Preparing, modelStep(missing, FluidModelState.Fetching, picking = false))
        assertEquals(ModelStep.WaitForWifi, modelStep(missing, FluidModelState.WaitingForWifi, picking = false))
        assertEquals(ModelStep.Verifying, modelStep(missing, FluidModelState.Verifying, picking = false))
        assertEquals(ModelStep.Downloading(340_000_000, 800_000_000),
            modelStep(missing, FluidModelState.Downloading(340_000_000, 800_000_000), picking = false))
    }

    @Test fun aFailureCarriesItsShortLineAndItsReason() {
        val failed = FluidModelState.Failed(FluidModelFailure.Connection, "the connection was lost")
        assertEquals(ModelStep.Failed(FluidModelFailure.Connection, "the connection was lost"),
            modelStep(missing, failed, picking = false))
        // The three failures are said with three distinct short lines — the screen picks each by its kind.
        assertEquals(FluidModelFailure.entries.size, FluidModelFailure.entries.map { it.line }.toSet().size)
    }

    // Whether setup reaches the step at all ------------------------------------------------------------------------

    @Test fun theStepIsNeededWhileTheFilesAreMissingAndItHasHadNoChance() {
        assertTrue(modelStepNeeded(missing, FluidModelState.Idle, offered = false))
        assertTrue(modelStepNeeded(missing, FluidModelState.Fetching, offered = false))
    }

    @Test fun aRunningDownloadIsAlwaysFollowedEvenAfterTheStepStoodDown() {
        // Started from Home's card or the keyboard's offer after the question was answered no: setup follows it.
        assertTrue(modelStepNeeded(missing, FluidModelState.Downloading(1, 2), offered = true))
        assertTrue(modelStepNeeded(missing, FluidModelState.Verifying, offered = true))
    }

    @Test fun theStepIsNotNeededOnceTheFilesAreThereOrItStoodDown() {
        assertFalse(modelStepNeeded(present, FluidModelState.Idle, offered = false))
        assertFalse(modelStepNeeded(present, FluidModelState.Done, offered = true))
        assertFalse(modelStepNeeded(missing, FluidModelState.Idle, offered = true))
    }

    // The keyboard strip's line ------------------------------------------------------------------------------------

    @Test fun theStripOffersTheDownloadUntilOneRuns() {
        assertEquals(ModelOfferLine.Offer, modelOfferLine(FluidModelState.Idle))
        assertEquals(ModelOfferLine.Offer, modelOfferLine(FluidModelState.Done))
        // A Wi-Fi-only download waiting for Wi-Fi is no progress to watch: the offer, whose tap opens the
        // page that says what it waits for.
        assertEquals(ModelOfferLine.Offer, modelOfferLine(FluidModelState.WaitingForWifi))
    }

    @Test fun theStripShowsTheDownloadStateWhileItRuns() {
        assertEquals(ModelOfferLine.Busy, modelOfferLine(FluidModelState.Fetching))
        assertEquals(ModelOfferLine.Busy, modelOfferLine(FluidModelState.Verifying))
        assertEquals(ModelOfferLine.Progress(42), modelOfferLine(FluidModelState.Downloading(420_000_000, 1_000_000_000)))
        assertEquals(ModelOfferLine.Progress(0), modelOfferLine(FluidModelState.Downloading(0, 1_000_000_000)))
        // The manifest hasn't said how big the model is: no percent to show, not a wrong one.
        assertEquals(ModelOfferLine.Progress(0), modelOfferLine(FluidModelState.Downloading(500, 0)))
    }

    @Test fun aFailureLeavesTheStripOfferingTheDownload() {
        assertEquals(ModelOfferLine.Offer,
            modelOfferLine(FluidModelState.Failed(FluidModelFailure.Space, "not enough free space")))
    }
}
