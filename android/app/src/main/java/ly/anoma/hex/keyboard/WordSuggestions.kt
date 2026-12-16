package ly.anoma.hex.keyboard

import ly.anoma.hex.typing.Suggestion

/** Settings › Keyboard › Word suggestions: whether the strip may show the words the typing model offers.
 * Password and email fields never read words at all ([FieldTyping.words]); a URL or web search field reads
 * them for swipes and taps but shows none, since an address isn't prose. Off, or there, the strip keeps
 * its tools; autocorrect is its own switch and is unaffected. */
internal object WordSuggestions {
    fun allowed(enabled: Boolean, field: FieldTyping) = enabled && field.words && !field.secure && !field.exact

    /** [slots] as the strip shows them: all of them where suggestions are [allowed], else none. */
    fun shown(enabled: Boolean, field: FieldTyping?, slots: List<Suggestion>): List<Suggestion> =
        if (field != null && allowed(enabled, field)) slots else emptyList()

    /** The same for a word's own strip, whose empty slots stay in place ([SteadyStrip.arrange]). (Another name:
     * `List<Suggestion>` and `List<Suggestion?>` are one signature to the JVM.) */
    fun shownInPlace(enabled: Boolean, field: FieldTyping?, slots: List<Suggestion?>): List<Suggestion?> =
        if (field != null && allowed(enabled, field)) slots else emptyList()
}
