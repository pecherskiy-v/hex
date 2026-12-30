package ly.anoma.hex.keyboard

import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import androidx.core.view.children
import ly.anoma.hex.R
import ly.anoma.hex.speech.SpeechPhase
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** The strip's recording bar: [KeyboardView.status] calls [StripView.prepare] before [StripView.status] (the
 * menu closes between the two), so the strip must still tell that a dictation started and draw its well —
 * the dot waveform's own place — wherever Settings › Keyboard › Top row puts the Hex key, and take the well
 * down again when the dictation ends. The bar was lost when the phase's own idle came to say what changed:
 * [StripView.prepare] had set it to the coming phase already. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class StripDictationTest {
    private val context = RuntimeEnvironment.getApplication()
    private lateinit var ime: HexKeyboard
    private lateinit var strip: StripView

    @Before fun keyboard() {
        ime = Robolectric.buildService(HexKeyboard::class.java).get()
        strip = StripView(context, ime, KeyboardView(context, ime))
    }

    /** Every view in and under the strip, the strip itself first. */
    private fun views(view: View): Sequence<View> = sequenceOf(view) +
        ((view as? ViewGroup)?.children?.flatMap(::views) ?: emptySequence())
    /** The strip's recording well, told by the dot waveform it holds. */
    private fun well(): FrameLayout = scope().parent as FrameLayout
    private fun scope(): DotScopeView = views(strip).filterIsInstance<DotScopeView>().first()
    /** The strip's idle row, in the tools' line under the suggestions' own. */
    private fun idleRow(): LinearLayout = strip.children.filterIsInstance<FrameLayout>().first().children.filterIsInstance<LinearLayout>().first()
    /** The Hex key, named by what the strip calls it while it dictates. */
    private fun hexKey(): View =
        views(strip).first { it.contentDescription == context.getString(R.string.keyboard_finish_dictation) }

    /** A dictation starts as [KeyboardView.status] runs it: the phase set first, the menu closed between,
     * the strip told after. */
    private fun dictate() {
        strip.prepare(SpeechPhase.Listening, context.getString(R.string.keyboard_recording))
        strip.status(SpeechPhase.Listening, context.getString(R.string.keyboard_recording), menuVisible = false)
        strip.update()
    }
    private fun finish() {
        strip.prepare(SpeechPhase.Idle, context.getString(R.string.keyboard_hint_hold))
        strip.status(SpeechPhase.Idle, context.getString(R.string.keyboard_hint_hold), menuVisible = false)
        strip.update()
    }
    private fun layOut() {
        strip.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(strip.stripHeight, View.MeasureSpec.EXACTLY))
        strip.layout(0, 0, 1080, strip.stripHeight)
    }

    @Test fun aDictationAfterPrepareShowsTheWellAndHidesTheIdleRow() {
        assertEquals(View.GONE, well().visibility)
        dictate()
        assertEquals(View.VISIBLE, well().visibility)
        assertEquals(View.GONE, idleRow().visibility)
    }

    @Test fun theDictationEndsAfterPrepareShowsTheIdleRowAgain() {
        dictate(); finish()
        assertEquals(View.GONE, well().visibility)
        assertEquals(View.VISIBLE, idleRow().visibility)
    }

    @Test fun theWellShowsWhereverTheHexKeySits() {
        for (place in HexKeyPlace.entries) {
            ime.feedback.hexKeyPlace = place
            strip.placeHexKey(); layOut(); dictate(); layOut()
            assertEquals(place.key, View.VISIBLE, well().visibility)
            // The bar is there to be seen: the waveform itself keeps a width and a height.
            assertTrue(place.key + " well", well().width > 0)
            assertTrue(place.key + " scope", scope().width > 0 && scope().height > 0)
            // Between the arrows the tools' own line stays up under the bar; hidden, the key's ✓ still comes.
            assertEquals(place.key, if (place == HexKeyPlace.Between) View.VISIBLE else View.GONE, idleRow().visibility)
            assertEquals(place.key, View.VISIBLE, hexKey().visibility)
            finish()
        }
    }

    @Test fun theWellShowsAgainForTheNextDictation() {
        dictate(); finish(); dictate()
        assertEquals(View.VISIBLE, well().visibility)
        finish(); dictate()
        assertEquals(View.VISIBLE, well().visibility)
    }

    @Test fun aLevelReachesTheWaveformWhileItRecords() {
        layOut(); dictate()
        strip.setLevel(.25f)
        assertEquals(View.VISIBLE, well().visibility)
    }

    /** The headset mark: the one image in the well named for TalkBack as the headset's microphone. */
    private fun headsetMark(): ImageView = views(strip).filterIsInstance<ImageView>()
        .first { it.contentDescription == context.getString(R.string.keyboard_headset_microphone) }

    private fun opening() {
        strip.prepare(SpeechPhase.Opening, context.getString(R.string.keyboard_recording))
        strip.status(SpeechPhase.Opening, context.getString(R.string.keyboard_recording), menuVisible = false)
        strip.update()
    }

    @Test fun theHeadsetMarkIsThereOnlyWhileARecordingReallyComesFromAHeadset() {
        layOut()
        // The phone's own microphone: nothing, idle or recording, whatever the route said before.
        assertEquals(View.GONE, headsetMark().visibility)
        opening()
        strip.setHeadset(true)
        // Opening is the wait for the microphone: nothing is heard from a headset yet.
        assertEquals(View.GONE, headsetMark().visibility)
        dictate()
        assertEquals(View.VISIBLE, headsetMark().visibility)
        assertEquals(context.getString(R.string.keyboard_headset_microphone), headsetMark().contentDescription)
        // The headset goes away mid-recording: the mark goes with it.
        strip.setHeadset(false)
        assertEquals(View.GONE, headsetMark().visibility)
        strip.setHeadset(true)
        assertEquals(View.VISIBLE, headsetMark().visibility)
        finish()
        assertEquals(View.GONE, headsetMark().visibility)
        // A recording ended by ✓ keeps the bar with its spinner: the mark has gone with the microphone.
        dictate(); strip.setHeadset(true)
        strip.prepare(SpeechPhase.Transcribing, context.getString(R.string.keyboard_transcribing))
        strip.status(SpeechPhase.Transcribing, context.getString(R.string.keyboard_transcribing), menuVisible = false)
        assertEquals(View.GONE, headsetMark().visibility)
        finish()
    }

    @Test fun theHeadsetMarkMovesNoButtonAndTheWave() {
        layOut(); dictate(); layOut()
        val mark = headsetMark()
        val before = views(strip).filter { it !== mark }.associateBy({ it }, { listOf(it.left, it.top, it.right, it.bottom) })
        assertEquals(View.GONE, mark.visibility)
        strip.setHeadset(true); layOut()
        assertEquals(View.VISIBLE, mark.visibility)
        // Every other view, the well, the wave and both keys among them, lies where it did.
        for ((view, at) in before) assertEquals(view.javaClass.simpleName, at, listOf(view.left, view.top, view.right, view.bottom))
        // The mark is inside the well, small, at its top end corner — over the wave, never beyond the well.
        assertTrue(mark.width <= px(12) && mark.height <= px(12))
        assertEquals(well(), mark.parent)
        assertTrue(mark.top >= 0 && mark.bottom <= well().height && mark.right <= well().width && mark.left >= well().width / 2)
        strip.setHeadset(false)
        assertEquals(View.GONE, mark.visibility)
    }

    private fun px(dp: Int) = (dp * context.resources.displayMetrics.density).toInt()
}
