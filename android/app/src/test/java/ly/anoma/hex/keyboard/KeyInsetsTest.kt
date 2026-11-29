package ly.anoma.hex.keyboard

import org.junit.Assert.assertEquals
import org.junit.Test

/** keyInset's own rule: the keys keep the tallest of the bars the window reports over its edge — whichever
 * of them carries the navigation bar on the phone in hand. */
class KeyInsetsTest {
    /** A three-button phone (Xiaomi 2201122G, HyperOS): ◁ ○ □ draw over the IME window's bottom; where the
     * window reports them in every kind, the keys keep the buttons' height. */
    @Test fun threeButtonsKeepTheKeysAboveTheButtons() {
        assertEquals(126, keyInset(systemBars = 126, navigationBars = 126, tappable = 126, gestures = 0, cutout = 0))
    }

    /** The same phone leaving the buttons out of systemBars — the regression this answers: they are still
     * reported in tappableElement (or navigationBars, or the gestures), and the keys still keep clear. */
    @Test fun buttonsLeftOutOfSystemBarsStillKeepTheKeysClear() {
        assertEquals(126, keyInset(systemBars = 0, navigationBars = 0, tappable = 126, gestures = 0, cutout = 0))
        assertEquals(126, keyInset(systemBars = 0, navigationBars = 126, tappable = 0, gestures = 0, cutout = 0))
        assertEquals(96, keyInset(systemBars = 0, navigationBars = 0, tappable = 0, gestures = 96, cutout = 0))
    }

    /** A gesture phone (Nova): no buttons, only the handle at the foot, its own height where the window
     * reports it whole; the caption bar Android 14+ carries inside systemBars may say more, and the
     * taller of the two keeps the keys clear. */
    @Test fun aGestureHandleKeepsOnlyItsOwnHeight() {
        assertEquals(63, keyInset(systemBars = 63, navigationBars = 63, tappable = 63, gestures = 42, cutout = 0))
        assertEquals(96, keyInset(systemBars = 96, navigationBars = 63, tappable = 63, gestures = 42, cutout = 0))
    }

    /** A window that already ends above the navigation bar (Android 12) reports nothing: no space kept. */
    @Test fun aWindowAboveTheBarsKeepsNoSpace() {
        assertEquals(0, keyInset(systemBars = 0, navigationBars = 0, tappable = 0, gestures = 0, cutout = 0))
    }

    /** The cutout's chin counts too, on a screen whose keys would else sit under it. */
    @Test fun theCutoutsChinCounts() {
        assertEquals(84, keyInset(systemBars = 0, navigationBars = 63, tappable = 0, gestures = 0, cutout = 84))
    }
}
