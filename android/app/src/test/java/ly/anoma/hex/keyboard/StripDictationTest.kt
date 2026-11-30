package ly.anoma.hex.keyboard

import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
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
    /** The strip's idle row, its only line child. */
    private fun idleRow(): LinearLayout = strip.children.filterIsInstance<LinearLayout>().first()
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
}
