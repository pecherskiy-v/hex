package ly.anoma.hex.speech

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Setup's model step and the keyboard strip's model line, as state machines: what they show for the model's
 * presence, the network's meteredness, the download's state and whether the step already had its chance. The
 * whole path a fresh install walks is here — missing → asking or downloading → done, or failed — without a
 * phone, because none of it touches Android. */
class FluidModelStepTest {
    private val missing = false
    private val present = true
    private val wifi = false
    private val mobile = true

    // What the step is before anything has happened ----------------------------------------------------------------

    @Test fun missingOnWifiStartsTheDownloadByItself() {
        assertEquals(ModelStep.Start, modelStep(missing, wifi, FluidModelState.Idle, offered = false))
    }

    @Test fun missingOnMobileDataAsksOnce() {
        assertEquals(ModelStep.Ask, modelStep(missing, mobile, FluidModelState.Idle, offered = false))
    }

    @Test fun theQuestionIsNeverAskedASecondTime() {
        // Answered no — the step stands down, on mobile data or after a walk to Wi-Fi alike.
        assertEquals(ModelStep.StandDown, modelStep(missing, mobile, FluidModelState.Idle, offered = true))
        assertEquals(ModelStep.StandDown, modelStep(missing, wifi, FluidModelState.Idle, offered = true))
    }

    @Test fun filesAlreadyOnThePhoneNeedNoStep() {
        assertEquals(ModelStep.Complete, modelStep(present, wifi, FluidModelState.Idle, offered = false))
        assertEquals(ModelStep.Complete, modelStep(present, mobile, FluidModelState.Idle, offered = true))
    }

    // What the step follows while the download runs ----------------------------------------------------------------

    @Test fun theDownloadIsFollowedWhateverStartedIt() {
        // Offered or not, on Wi-Fi or mobile: a running download is shown, never restarted over.
        assertEquals(ModelStep.Preparing, modelStep(missing, wifi, FluidModelState.Fetching, offered = true))
        assertEquals(ModelStep.WaitForWifi, modelStep(missing, mobile, FluidModelState.WaitingForWifi, offered = false))
        assertEquals(ModelStep.Verifying, modelStep(missing, mobile, FluidModelState.Verifying, offered = false))
        assertEquals(ModelStep.Downloading(340_000_000, 800_000_000),
            modelStep(missing, wifi, FluidModelState.Downloading(340_000_000, 800_000_000), offered = true))
    }

    @Test fun aFinishedDownloadCompletesTheStep() {
        assertEquals(ModelStep.Complete, modelStep(missing, mobile, FluidModelState.Done, offered = true))
    }

    @Test fun aFailureCarriesItsShortLineAndItsReason() {
        val failed = FluidModelState.Failed(FluidModelFailure.Connection, "the connection was lost")
        assertEquals(ModelStep.Failed(FluidModelFailure.Connection, "the connection was lost"),
            modelStep(missing, wifi, failed, offered = true))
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
