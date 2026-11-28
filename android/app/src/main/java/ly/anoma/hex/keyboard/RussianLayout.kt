package ly.anoma.hex.keyboard

import ly.anoma.hex.speech.Spoken

/** Settings › Keyboard › Russian layout: the language key beside space switches the keys between the
 * Russian ЙЦУКЕН rows and the Latin layout, and remembers the side it chose
 * ([TypingPreferences.russianKeys]). The Latin side is the keyboard the keys had without it ([latin]):
 * the layout pinned in Settings › Keyboard › Keyboard layout, else the dictation language's own, else
 * English. */
internal object RussianLayout {
    /** The layout the keys draw: Russian while the setting is on and the language key chose it, else
     * [latin]. */
    fun layout(enabled: Boolean, chosen: Boolean, pinned: Spoken?, dictated: Spoken?): Spoken =
        if (enabled && chosen) Spoken.Russian else latin(pinned, dictated)

    /** What pressing the language key chooses next. */
    fun pressed(chosen: Boolean) = !chosen

    /** The language key's label: the layout it switches to, as Gboard's language key names a layout
     * ("RU" while the Latin keys show, the Latin layout's own two letters while Russian's do). */
    fun label(shown: Spoken, latin: Spoken) = (if (shown == Spoken.Russian) latin else Spoken.Russian).code.uppercase()

    /** The Latin layout the language key switches back to. */
    internal fun latin(pinned: Spoken?, dictated: Spoken?): Spoken = pinned ?: dictated ?: Spoken.English
}
