package ly.anoma.hex.keyboard

import android.content.Context
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** The Key constructor's «По умолчанию»: a colour of one's own taken back leaves nothing kept, and the
 * key is drawn as the theme paints it — another theme, another colour, the choice following it. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class KeyPaintsDefaultColorTest {
    private val context: Context = RuntimeEnvironment.getApplication()

    @Test fun aKeyWithoutAColourOfItsOwnIsDrawnTheThemeSAndMovesWhenItChanges() {
        val designs = KeyDesigns(context)
        // Nothing chosen at all: no look of its own, the key as the keyboard always drew it.
        val plain = KeyPaints(context, KeyColor.Automatic, 8, false, KeyboardTheme.Ocean, designs)
        assertNull(plain.drawn(KeyGroup.Letters, "а"))
        assertEquals(KeyboardTheme.Ocean.keys!!.keyFill, plain.key)
        // A shape kept with its colour «По умолчанию» — the fill null, not a colour matching the theme —
        // keeps the shape and draws the fill the theme's keys wear.
        designs.putGroup(KeyGroup.Letters, KeyChoice(shape = KeyShape.Circle))
        val ocean = KeyPaints(context, KeyColor.Automatic, 8, false, KeyboardTheme.Ocean, designs)
        assertEquals(KeyShape.Circle, ocean.drawn(KeyGroup.Letters, "а")!!.shape)
        assertEquals(KeyboardTheme.Ocean.keys!!.keyFill, ocean.drawn(KeyGroup.Letters, "а")!!.fill)
        // The theme changed, the nothing of one's own held: the fill moves with it.
        val day = KeyPaints(context, KeyColor.Automatic, 8, false, KeyboardTheme.Day, designs)
        assertEquals(KeyboardTheme.Day.keys!!.keyFill, day.drawn(KeyGroup.Letters, "а")!!.fill)
        assertTrue(day.drawn(KeyGroup.Letters, "а")!!.fill != ocean.drawn(KeyGroup.Letters, "а")!!.fill)
    }

    @Test fun aColourOfOneSOwnStandsOverTheThemeUntilTakenBack() {
        val designs = KeyDesigns(context)
        designs.putGroup(KeyGroup.Letters, KeyChoice(fill = 0xFFDC2626.toInt()))
        val paints = KeyPaints(context, KeyColor.Automatic, 8, false, KeyboardTheme.Ocean, designs)
        assertEquals(0xFFDC2626.toInt(), paints.drawn(KeyGroup.Letters, "а")!!.fill)
        // «По умолчанию»: the fill gone from what is kept, the choice's other fields standing.
        designs.putGroup(KeyGroup.Letters, KeyChoice(fill = null))
        assertNull(designs.kept(KeyGroup.Letters, null).fill)
        assertNull(paints.drawn(KeyGroup.Letters, "а"))
        assertEquals(KeyboardTheme.Ocean.keys!!.keyFill, paints.key)
        // The label's ink the same way: «По умолчанию» leaves it the one that reads, not one kept.
        designs.putGroup(KeyGroup.Space, KeyChoice(ink = 0xFFDC2626.toInt()))
        assertEquals(0xFFDC2626.toInt(), paints.drawn(KeyGroup.Space, null)!!.ink)
        designs.putGroup(KeyGroup.Space, KeyChoice(ink = null))
        assertNull(paints.drawn(KeyGroup.Space, null))
    }
}
