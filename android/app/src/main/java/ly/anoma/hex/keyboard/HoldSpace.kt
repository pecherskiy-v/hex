package ly.anoma.hex.keyboard

/** Labs › Keyboard › Hold space: what a still hold of the space bar does. Its slide to move the cursor, and the space
 * a press types, are the same in every choice; only the still hold differs. [Languages] is what a hold has always done
 * upstream, and what no choice keeps; here a phone with no choice dictates, the Space hold switch's default. */
internal enum class HoldSpace(val key: String, val hold: Hold) {
    /** The dictation-language list opens over the key, as it always has. */
    Languages("languages", Hold.LanguageList),
    /** The key is a trackpad while it is held: no list opens, and nothing types. */
    Cursor("cursor", Hold.Trackpad),
    /** The keyboard dictates while the key is held, as holding the Hex key does, and types no space. */
    Dictation("dictation", Hold.Dictation);

    /** What a still hold does once the hold delay has passed. */
    enum class Hold { LanguageList, Trackpad, Dictation }

    companion object {
        /** The choice [key] names; none, or one this version doesn't know, falls to the older switches: upstream's
         * Hold space to move the cursor ([legacyCursor]: Cursor), then this Hex's Space hold ([legacyDictates], when
         * the phone keeps one: on, Dictate; off, Move the cursor, a hold that did nothing being no choice of theirs),
         * and where neither was ever kept, [Languages]. A choice always wins over the switches. */
        fun of(key: String?, legacyCursor: Boolean = false, legacyDictates: Boolean? = null): HoldSpace =
            entries.firstOrNull { it.key == key } ?: when {
                legacyCursor -> Cursor
                legacyDictates == false -> Cursor
                legacyDictates == true -> Dictation
                else -> Languages
            }
    }
}
