package ly.anoma.hex.bubble

import ly.anoma.hex.bubble.BubbleMode.Docked
import ly.anoma.hex.bubble.BubbleMode.HiddenByIme
import ly.anoma.hex.bubble.BubbleMode.HiddenByUser
import ly.anoma.hex.bubble.BubbleMode.Visible
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Where the button is: on the screen, hidden by the person or by the keyboard, or docked — and that the keyboard
 * never undoes the person's hiding, nor the person's «Показать» the keyboard's. */
class BubblePresenceTest {
    @Test fun onTheScreenUntilSomeoneHidesIt() {
        val shown = BubblePresence()
        assertEquals(Visible, shown.mode)
        assertTrue(shown.drawn)
        assertTrue(shown.whole)
        assertEquals(HiddenByUser, shown.user(hidden = true).mode)
        assertEquals(HiddenByIme, shown.ime(shown = true).mode)
        assertFalse(shown.user(hidden = true).drawn)
        assertFalse(shown.ime(shown = true).drawn)
    }

    @Test fun theKeyboardComesAndGoesAndTheButtonWithIt() {
        var presence = BubblePresence()
        presence = presence.ime(true)
        assertEquals(HiddenByIme, presence.mode)
        assertFalse(presence.drawn)
        presence = presence.ime(false)
        assertEquals(Visible, presence.mode)
        assertTrue(presence.drawn)
    }

    @Test fun thePersonsHidingOutlastsTheKeyboard() {
        var presence = BubblePresence(userHidden = true)
        // The keyboard's coming and going changes nothing the person did not ask for.
        assertEquals(HiddenByUser, presence.ime(true).mode)
        assertEquals(HiddenByUser, presence.ime(false).mode)
        // And «Показать» while the keyboard is up shows nothing yet: the keyboard still has its say.
        presence = presence.ime(true).user(false)
        assertEquals(HiddenByIme, presence.mode)
        assertFalse(presence.drawn)
        presence = presence.ime(false)
        assertEquals(Visible, presence.mode)
        assertTrue(presence.drawn)
    }

    @Test fun hidingByThePersonWinsOverTheKeyboardAndDocking() {
        val hidden = BubblePresence(userHidden = true, imeHidden = true, docked = true)
        assertEquals(HiddenByUser, hidden.mode)
        assertFalse(hidden.drawn)
        // The keyboard's hiding wins over docking too: a strip is not shown under the keyboard.
        assertEquals(HiddenByIme, BubblePresence(imeHidden = true, docked = true).mode)
    }

    @Test fun dockedIsDrawnButNotWholeAndATouchUndoesIt() {
        var presence = BubblePresence().docking(true)
        assertEquals(Docked, presence.mode)
        assertTrue(presence.drawn)
        assertFalse(presence.whole)
        // The keyboard takes the strip away too, and gives it back as it was.
        presence = presence.ime(true)
        assertEquals(HiddenByIme, presence.mode)
        presence = presence.ime(false)
        assertEquals(Docked, presence.mode)
        presence = presence.docking(false)
        assertEquals(Visible, presence.mode)
        assertTrue(presence.whole)
    }

    @Test fun showingAgainClearsOnlyThePersonsWordNotTheDocking() {
        val presence = BubblePresence(userHidden = true, docked = true).user(false)
        assertEquals(Docked, presence.mode)
    }
}
