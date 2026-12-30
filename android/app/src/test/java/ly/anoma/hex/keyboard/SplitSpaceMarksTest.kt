package ly.anoma.hex.keyboard

import android.app.Activity
import android.os.Looper
import android.text.InputType
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.TextView
import androidx.core.view.children
import ly.anoma.hex.R
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** Labs › Keyboard › Split keyboard when unfolded gives each half a space bar: the narrow one keeps the language name
 * alone, and the wide one its arrows too. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w673dp-h841dp-xhdpi")
class SplitSpaceMarksTest {
    private fun views(view: View): Sequence<View> = sequenceOf(view) +
        ((view as? ViewGroup)?.children?.flatMap(::views) ?: emptySequence())

    @Test fun theNarrowBarOfASplitKeyboardDropsItsArrows() {
        val context = RuntimeEnvironment.getApplication()
        val ime = Robolectric.buildService(HexKeyboard::class.java).create().get()
        ime.feedback.splitUnfolded = true; ime.feedback.spaceSwipeLanguage = true
        ime.engine.startInput(EditorInfo().apply { inputType = InputType.TYPE_CLASS_TEXT; packageName = context.packageName })
        val view = KeyboardView(context, ime, false).also { ime.engine.surface = it; ime.engine.configureTyping() }
        Robolectric.buildActivity(Activity::class.java).setup().get().setContentView(view)
        repeat(3) {
            view.measure(View.MeasureSpec.makeMeasureSpec(1346, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
            view.layout(0, 0, 1346, view.measuredHeight)
            shadowOf(Looper.getMainLooper()).idle()
        }
        val bars = views(view).filterIsInstance<KeyCap>()
            .filter { it.isShown && it.width > 0 && it.contentDescription == context.getString(R.string.keyboard_space) }
            .sortedBy { it.width }.toList()
        assertEquals(2, bars.size)
        assertEquals(listOf(View.GONE, View.VISIBLE),
            bars.map { bar -> views(bar).filterIsInstance<TextView>().first { it.text == "‹" }.visibility })
    }
}
