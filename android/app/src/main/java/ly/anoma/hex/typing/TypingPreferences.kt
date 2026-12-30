package ly.anoma.hex.typing

import android.content.Context
import android.content.SharedPreferences
import java.security.MessageDigest
import java.util.Base64
import java.util.Locale
import ly.anoma.hex.keyboard.ClickSet
import ly.anoma.hex.keyboard.CustomHeight
import ly.anoma.hex.keyboard.EmojiKeyPlace
import ly.anoma.hex.keyboard.HardwareShortcut
import ly.anoma.hex.keyboard.HeldDeleteWords
import ly.anoma.hex.keyboard.HexKeyPlace
import ly.anoma.hex.keyboard.HoldDelay
import ly.anoma.hex.keyboard.HoldSpace
import ly.anoma.hex.keyboard.KeyClick
import ly.anoma.hex.keyboard.KeyVibration
import ly.anoma.hex.keyboard.TopRowAlign
import ly.anoma.hex.keyboard.KeyDesigns
import ly.anoma.hex.keyboard.KeyboardBackground
import ly.anoma.hex.keyboard.KeyboardHeight
import ly.anoma.hex.keyboard.KeyboardTheme
import ly.anoma.hex.keyboard.KeyboardMetrics
import ly.anoma.hex.keyboard.KeyColor
import ly.anoma.hex.keyboard.OneHand
import ly.anoma.hex.keyboard.StripTool
import ly.anoma.hex.keyboard.TopRowTools
import ly.anoma.hex.speech.Spoken

internal class TypingPreferences internal constructor(private val prefs: SharedPreferences) {
    constructor(context: Context) : this(context.getSharedPreferences(PREFS, Context.MODE_PRIVATE))
    var layout: Spoken?
        get() = Spoken.matching(prefs.getString("layout", null))
        set(value) { prefs.edit().putString("layout", value?.layoutCode).apply() }
    /** Settings › Keyboard › Russian layout: the language key beside space, which switches the keys
     * between the Russian ЙЦУКЕН rows and the Latin ones. On by default; off, the keyboard is the
     * Latin one it always was and nothing Russian is read. */
    var russianLayout: Boolean
        get() = prefs.getBoolean(RUSSIAN_LAYOUT, true)
        set(value) { prefs.edit().putBoolean(RUSSIAN_LAYOUT, value).apply() }
    /** The language key's own choice, kept between fields and keyboards: Russian (true) or the Latin
     * layout (false). Only read while [russianLayout] is on. */
    var russianKeys: Boolean
        get() = prefs.getBoolean(RUSSIAN_KEYS, false)
        set(value) { prefs.edit().putBoolean(RUSSIAN_KEYS, value).apply() }
    /** Settings › Keyboard › Remember the language in each app: the language last typed in an app comes
     * back with its next field ([AppLanguages] keeps them). On by default; off, every field starts on the
     * one the keyboard was left in. Password, email and URL fields neither remember nor restore. */
    var rememberAppLanguage: Boolean
        get() = prefs.getBoolean(REMEMBER_APP_LANGUAGE, true)
        set(value) { prefs.edit().putBoolean(REMEMBER_APP_LANGUAGE, value).apply() }
    /** Settings › Keyboard › Auto-capitalisation: shift comes on where the field asks for a capital. On by default. */
    var autoCapitalize: Boolean
        get() = prefs.getBoolean("autoCapitalize", true)
        set(value) { prefs.edit().putBoolean("autoCapitalize", value).apply() }
    var autocorrect: Boolean
        get() = prefs.getBoolean("autocorrect", true)
        set(value) { prefs.edit().putBoolean("autocorrect", value).apply() }
    var suggestSwearWords: Boolean
        get() = prefs.getBoolean(SUGGEST_SWEAR_WORDS, false)
        set(value) { prefs.edit().putBoolean(SUGGEST_SWEAR_WORDS, value).apply() }
    var spatial: Boolean
        get() = prefs.getBoolean("spatial", true)
        set(value) { prefs.edit().putBoolean("spatial", value).apply() }
    /** Keyboard › Swipe typing: slide through a word's letters to type it. On by default, as on iPhone and Gboard. */
    var swipe: Boolean
        get() = prefs.getBoolean("swipe", true)
        set(value) { prefs.edit().putBoolean("swipe", value).apply() }
    var popups: Boolean
        get() = prefs.getBoolean("popups", true)
        set(value) { prefs.edit().putBoolean("popups", value).apply() }
    var haptics: Boolean
        get() = prefs.getBoolean("haptics", true)
        set(value) { prefs.edit().putBoolean("haptics", value).apply() }
    /** Labs › Keyboard › Symbols on letter keys: a held second or third row key offers its symbol first. */
    var letterSymbols: Boolean
        get() = prefs.getBoolean("letterSymbols", false)
        set(value) { prefs.edit().putBoolean("letterSymbols", value).apply() }
    /** Settings › Оформление › Number row: the digits above the letters. Off by default. */
    var numberRow: Boolean
        get() = prefs.getBoolean(NUMBER_ROW, false)
        set(value) { prefs.edit().putBoolean(NUMBER_ROW, value).apply() }
    /** Labs › Keyboard › Local currency: the phone's own currency on the ?123 page and d's held symbol
     * instead of $. Off by default. */
    var localCurrency: Boolean
        get() = prefs.getBoolean(LOCAL_CURRENCY, false)
        set(value) { prefs.edit().putBoolean(LOCAL_CURRENCY, value).apply() }
    /** Settings › Keyboard › Word suggestions: while a word is typed the strip offers whole words to finish it,
     * and next words after one. On by default; off, the strip keeps its tools. Never in password, email or
     * address fields ([WordSuggestions]). */
    var wordSuggestions: Boolean
        get() = prefs.getBoolean(WORD_SUGGESTIONS, true)
        set(value) { prefs.edit().putBoolean(WORD_SUGGESTIONS, value).apply() }
    /** Labs › Keyboard › Emoji suggestions: the word being typed's emoji in the strip, off by default. */
    var emojiSuggestions: Boolean
        get() = prefs.getBoolean(EMOJI_SUGGESTIONS, false)
        set(value) { prefs.edit().putBoolean(EMOJI_SUGGESTIONS, value).apply() }
    /** Labs › Keyboard › Emoji search: a search bar atop the emoji panel, the keys typing into it. Off by default. */
    var emojiSearch: Boolean
        get() = prefs.getBoolean(EMOJI_SEARCH, false)
        set(value) { prefs.edit().putBoolean(EMOJI_SEARCH, value).apply() }
    /** Labs › Keyboard › Emoji favourites: a row above the picker's grid with the emoji you pin, then the ones you use
     * most. Off by default. */
    var emojiFavourites: Boolean
        get() = prefs.getBoolean(EMOJI_FAVOURITES, false)
        set(value) { prefs.edit().putBoolean(EMOJI_FAVOURITES, value).apply() }
    /** Labs › Keyboard › Emoji favourites' pins, in the order they were pinned ([EmojiFavourites]); kept while the lab
     * is off, and only emoji, never what you wrote. */
    var pinnedEmoji: List<String>
        get() = prefs.getString(PINNED_EMOJI, null)?.split(",")?.filter { it.isNotEmpty() }.orEmpty()
        set(value) { prefs.edit().putString(PINNED_EMOJI, value.joinToString(",")).apply() }
    /** Keyboard tools (Labs › Keyboard in upstream Hex, where it is a switch off by default; Settings › Keyboard ›
     * Top row here, whose row of tool buttons it now is): off, the strip shows no tool button at all, and nothing
     * of the row below is read — its order, its hidden buttons and its empty place stay as they were for the next
     * time it is on. On by default here, the row being what the strip always had; a save from a build that kept
     * the lab says its own. */
    var keyboardTools: Boolean
        get() = prefs.getBoolean(KEYBOARD_TOOLS, true)
        set(value) { prefs.edit().putBoolean(KEYBOARD_TOOLS, value).apply() }
    /** Labs › Keyboard › Keyboard tools between words: with Keyboard tools on, the tools take the strip's line after a
     * sentence ends, and a key at the strip's start swaps next words for them ([ly.anoma.hex.keyboard.KeyboardTools],
     * #3235). Off by default. */
    var toolsBetweenWords: Boolean
        get() = prefs.getBoolean(TOOLS_BETWEEN_WORDS, false)
        set(value) { prefs.edit().putBoolean(TOOLS_BETWEEN_WORDS, value).apply() }
    /** Settings › Keyboard › Top row › Suggestions on their own line: the word suggestions and Android's inline chips
     * may take a line above the strip's own, and the tools, the Hex key and the menu key keep the line below while a
     * word is typed. The line is up only while there is something to show in it; with nothing to suggest the strip is
     * the one line it always was, and the keyboard that much shorter. On by default; off, the suggestions and the tools
     * share the one line, as they always did. Nothing comes of it with Keyboard tools off, Word suggestions off, in a
     * field without suggestions, turned or in the strip without keys ([ly.anoma.hex.keyboard.suggestionsOwnLine]). */
    var suggestionsOwnLine: Boolean
        get() = prefs.getBoolean(SUGGESTIONS_OWN_LINE, true)
        set(value) { prefs.edit().putBoolean(SUGGESTIONS_OWN_LINE, value).apply() }
    /** Labs › Keyboard › Smart quotes: typographic ’ ‘ “ ” for the quote keys, suggestions and
     * dictation, off by default. */
    var smartQuotes: Boolean
        get() = prefs.getBoolean(SMART_QUOTES, false)
        set(value) { prefs.edit().putBoolean(SMART_QUOTES, value).apply() }
    /** Labs › Keyboard › Delete swiped words letter by letter: delete right after a swipe removes one letter
     * instead of taking the word back, as iPhone Hex's experiment (#2323). Off by default. */
    var swipeDeleteLetters: Boolean
        get() = prefs.getBoolean(SWIPE_DELETE_LETTERS, false)
        set(value) { prefs.edit().putBoolean(SWIPE_DELETE_LETTERS, value).apply() }
    /** Labs › Keyboard › Delete words when held: a held Delete removes whole words, slowly at first and faster the
     * longer it is held ([ly.anoma.hex.keyboard.HeldDeleteWords]), as SwiftKey's does (#3007). Off by default. */
    var deleteWords: Boolean
        get() = prefs.getBoolean(DELETE_WORDS, false)
        set(value) { prefs.edit().putBoolean(DELETE_WORDS, value).apply() }
    /** Labs › Keyboard › Delete words when held › Initial delay: the gap after the first word, in ms (#3032). Kept
     * while the lab is off. */
    var deleteWordsDelay: Int
        get() = HeldDeleteWords.clampDelay(prefs.getInt(DELETE_WORDS_DELAY, HeldDeleteWords.FIRST_GAP))
        set(value) { prefs.edit().putInt(DELETE_WORDS_DELAY, HeldDeleteWords.clampDelay(value)).apply() }
    /** Labs › Keyboard › Delete words when held › Acceleration: how much shorter each next gap is, in % (#3032). Kept
     * while the lab is off. */
    var deleteWordsSpeedup: Int
        get() = HeldDeleteWords.clampSpeedup(prefs.getInt(DELETE_WORDS_SPEEDUP, HeldDeleteWords.SPEEDUP))
        set(value) { prefs.edit().putInt(DELETE_WORDS_SPEEDUP, HeldDeleteWords.clampSpeedup(value)).apply() }
    /** Labs › Keyboard › Arabic layout: العربية's keys join Keyboard › Keyboard layout (Arabic types as tapped, with
     * no typing model, as Русский does). Off by default; the chosen layout is kept while it is off. */
    var arabicLayout: Boolean
        get() = prefs.getBoolean(ARABIC_LAYOUT, false)
        set(value) { prefs.edit().putBoolean(ARABIC_LAYOUT, value).apply() }
    /** Labs › Keyboard › Korean layout: 한국어's 두벌식 keys join Keyboard › Keyboard layout, their jamo composed into
     * syllables as typed, with no typing model. Off by default; the chosen layout is kept while it is off. */
    var koreanLayout: Boolean
        get() = prefs.getBoolean(KOREAN_LAYOUT, false)
        set(value) { prefs.edit().putBoolean(KOREAN_LAYOUT, value).apply() }
    /** The layout pinned in Keyboard › Keyboard layout, unless it is a Labs one whose switch is off: it stays saved,
     * so turning the lab back on restores it. */
    val pinnedLayout: Spoken?
        get() = layout?.takeIf { it in Spoken.available(arabicLayout, koreanLayout) }
    /** Labs › Keyboard › SwiftKey words: the words imported from another keyboard's export ([ImportedWords])
     * join your own words in suggestions. Off by default; the imported list stays on the phone while off. */
    var importedWords: Boolean
        get() = prefs.getBoolean(USE_IMPORTED_WORDS, false)
        set(value) { prefs.edit().putBoolean(USE_IMPORTED_WORDS, value).apply() }
    /** Labs › Keyboard › Punctuation after autocorrect: a clause mark typed right after an autocorrection or a text
     * replacement on space takes the space it typed, as one does after a pick (#2813). Off by default. */
    var marksTakeFixSpace: Boolean
        get() = prefs.getBoolean(MARKS_TAKE_FIX_SPACE, false)
        set(value) { prefs.edit().putBoolean(MARKS_TAKE_FIX_SPACE, value).apply() }
    /** Labs › Keyboard › Space after punctuation: outside URL fields, a clause mark that takes a pick's space (or, with
     * Punctuation after autocorrect, a fix's) puts it back after itself ("here", ",", gives "here, "), and a space typed
     * straight after is swallowed as one after a pick is (#3000). Off by default. */
    var marksKeepSpace: Boolean
        get() = prefs.getBoolean(MARKS_KEEP_SPACE, false)
        set(value) { prefs.edit().putBoolean(MARKS_KEEP_SPACE, value).apply() }
    /** Labs › Keyboard › Click when a hold opens: with Haptics on, a held key plays a key press's click the moment its
     * symbols or accents open (#3006). Off by default. */
    var holdClick: Boolean
        get() = prefs.getBoolean(HOLD_CLICK, false)
        set(value) { prefs.edit().putBoolean(HOLD_CLICK, value).apply() }
    /** Labs › Keyboard › Tick while sliding: with Haptics on, a space bar slide (or the Hold space trackpad) ticks for
     * each character the cursor moves, and a Delete slide for each word its selection gains or loses (#3453). Off by default. */
    var slideTicks: Boolean
        get() = prefs.getBoolean(SLIDE_TICKS, false)
        set(value) { prefs.edit().putBoolean(SLIDE_TICKS, value).apply() }
    /** Labs › Keyboard › Closing quotes take the space: a " or ” typed while a quote is open in the paragraph takes
     * the space before it, however it got there (#3001). Off by default. */
    var closingQuoteTakesSpace: Boolean
        get() = prefs.getBoolean(CLOSING_QUOTE_TAKES_SPACE, false)
        set(value) { prefs.edit().putBoolean(CLOSING_QUOTE_TAKES_SPACE, value).apply() }
    /** Labs › Keyboard › SwiftKey layout: Microsoft SwiftKey's held letter symbols, bottom row (emoji before the
     * comma), one-row held period with flicks, a held comma that dictates, and its 123 and {&= pages (#3021). Off by
     * default. */
    var swiftKeyLayout: Boolean
        get() = prefs.getBoolean(SWIFTKEY_LAYOUT, false)
        set(value) { prefs.edit().putBoolean(SWIFTKEY_LAYOUT, value).apply() }
    /** Labs › Keyboard › Compact German layout: German QWERTZ without the ü, ö and ä keys, which a, o and u hold
     * first instead (#3039). Off by default. */
    var compactGerman: Boolean
        get() = prefs.getBoolean(COMPACT_GERMAN, false)
        set(value) { prefs.edit().putBoolean(COMPACT_GERMAN, value).apply() }
    /** Labs › Keyboard › Hungarian QWERTY layout: Magyar's letters on QWERTY (iPhone Hex's "QWERTY – Magyar") instead of
     * the standard Hungarian QWERTZ, with the same held accents. Off by default. */
    var hungarianQwerty: Boolean
        get() = prefs.getBoolean(HUNGARIAN_QWERTY, false)
        set(value) { prefs.edit().putBoolean(HUNGARIAN_QWERTY, value).apply() }
    /** Labs › Keyboard › Learn new words: a spelling no dictionary knows that you keep as typed (its chip tapped over a
     * correction, or the correction undone) joins Android's personal dictionary ([LearnedWords], #3020). Off by default. */
    var learnWords: Boolean
        get() = prefs.getBoolean(LEARN_WORDS, false)
        set(value) { prefs.edit().putBoolean(LEARN_WORDS, value).apply() }
    /** Labs › Keyboard › Adaptive touch: the decoder reads taps with your own key centres once it has learned them
     * ([AdaptiveTouch], kept by [AdaptiveTouchStore]). Off by default. */
    var adaptiveTouch: Boolean
        get() = prefs.getBoolean(ADAPTIVE_TOUCH, false)
        set(value) { prefs.edit().putBoolean(ADAPTIVE_TOUCH, value).apply() }
    /** Labs › Keyboard › Looser fast taps: a tap that comes quickly after the last key is read with a wider spread
     * ([FastTaps], #3232). Off by default. */
    var fastTaps: Boolean
        get() = prefs.getBoolean(FAST_TAPS, false)
        set(value) { prefs.edit().putBoolean(FAST_TAPS, value).apply() }
    /** How much wider Looser fast taps reads the fastest taps, as it tuned itself on this phone (0…0.8). */
    var fastTapsGain: Double
        get() = prefs.getFloat(FAST_TAPS_GAIN, FastTaps.START_GAIN.toFloat()).toDouble()
        set(value) { prefs.edit().putFloat(FAST_TAPS_GAIN, value.toFloat()).apply() }
    /** Forgets what Looser fast taps tuned: the gain starts again at [FastTaps.START_GAIN], and nothing is kept. */
    fun forgetFastTapsGain() { prefs.edit().remove(FAST_TAPS_GAIN).apply() }
    /** Labs › Keyboard › Letters over the space bar as spaces: several taps on the bottom row's lower half over the space
     * bar in one word, and one ending it, read as the spaces the thumb missed ([SpatialDecoder.decide], #3233). Off by
     * default. */
    var letterSpaces: Boolean
        get() = prefs.getBoolean(LETTER_SPACES, false)
        set(value) { prefs.edit().putBoolean(LETTER_SPACES, value).apply() }
    /** Labs › Keyboard › Whole word one key off: a spelling no dictionary knows is also read with all its taps moved by
     * one key ([ShiftedHand], #3378). Off by default. */
    var shiftedWords: Boolean
        get() = prefs.getBoolean(SHIFTED_WORDS, false)
        set(value) { prefs.edit().putBoolean(SHIFTED_WORDS, value).apply() }
    /** Labs › Keyboard › Clipboard history: the last texts copied, kept on this phone and offered in the Hex menu
     * ([ly.anoma.hex.keyboard.ClipboardHistory]). Off by default; off, the clipboard is never read for it. */
    var clipboardHistory: Boolean
        get() = prefs.getBoolean(CLIPBOARD_HISTORY, false)
        set(value) { prefs.edit().putBoolean(CLIPBOARD_HISTORY, value).apply() }
    /** Labs › Keyboard › Offer what I just copied: with Clipboard history and Keyboard tools on, the text copied in the
     * last 2 minutes shows once as a chip in the tools' place ([ly.anoma.hex.keyboard.JustCopied], #3188). Off by default. */
    var offerCopied: Boolean
        get() = prefs.getBoolean(OFFER_COPIED, false)
        set(value) { prefs.edit().putBoolean(OFFER_COPIED, value).apply() }
    /** Labs › Keyboard › Clipboard keys: Copy, Paste and Clipboard icons beside the Hex key while the strip is idle
     * ([ly.anoma.hex.keyboard.ClipboardKeys], #4353). Off by default. */
    var clipboardKeys: Boolean
        get() = prefs.getBoolean(CLIPBOARD_KEYS, false)
        set(value) { prefs.edit().putBoolean(CLIPBOARD_KEYS, value).apply() }
    /** Labs › Keyboard › Password manager suggestions: Android's inline autofill suggestions in the
     * strip, off by default. Hex shows the service's own chips and never reads them. */
    var passwordManagerSuggestions: Boolean
        get() = prefs.getBoolean(PASSWORD_MANAGER_SUGGESTIONS, false)
        set(value) { prefs.edit().putBoolean(PASSWORD_MANAGER_SUGGESTIONS, value).apply() }
    /** Settings › Keyboard › Top row › Hex button: where the strip's Hex key sits — right, as it always
     * was; left for the other hand (#2800), once Labs' own choice; between the arrows ← and →; or hidden,
     * dictation then starting from the space bar's hold or Enter's menu. */
    var hexKeyPlace: HexKeyPlace
        get() {
            // An older install's Hex key at the strip's left end is carried once into the same place in
            // the choices it became.
            if (!prefs.contains(HEX_KEY_PLACE) && prefs.getBoolean(HEX_KEY_LEFT, false))
                prefs.edit().putString(HEX_KEY_PLACE, HexKeyPlace.Left.key).apply()
            return HexKeyPlace.of(prefs.getString(HEX_KEY_PLACE, null))
        }
        set(value) { prefs.edit().putString(HEX_KEY_PLACE, value.key).apply() }
    /** Labs › Keyboard › Split keyboard when unfolded: on an unfolded foldable or a tablet the keys split into two
     * halves at the sides ([ly.anoma.hex.keyboard.SplitKeys], #4636). Off by default. */
    var splitUnfolded: Boolean
        get() = prefs.getBoolean(SPLIT_UNFOLDED, false)
        set(value) { prefs.edit().putBoolean(SPLIT_UNFOLDED, value).apply() }
    /** Labs › Keyboard › Volume in the Hex menu: a Volume row that opens Android's own volume panel (#2868).
     * Off by default. */
    var volumeInMenu: Boolean
        get() = prefs.getBoolean(VOLUME_IN_MENU, false)
        set(value) { prefs.edit().putBoolean(VOLUME_IN_MENU, value).apply() }
    /** Labs › Keyboard › Recent languages first: the Hex menu's Language page lists the languages last picked there
     * first, after Automatic (#3603). Off by default. */
    var recentLanguagesFirst: Boolean
        get() = prefs.getBoolean(RECENT_LANGUAGES_FIRST, false)
        set(value) { prefs.edit().putBoolean(RECENT_LANGUAGES_FIRST, value).apply() }
    /** Labs › Keyboard › Voice-only mode: a "voice" subtype other keyboards switch to for dictation
     * alone, off by default. */
    var voiceOnly: Boolean
        get() = prefs.getBoolean(VOICE_ONLY, false)
        set(value) { prefs.edit().putBoolean(VOICE_ONLY, value).apply() }
    /** Labs › Keyboard › Voice bar from the Hex menu: the Hex menu's Voice only collapses the keys into a dictation
     * bar in the same field, and its Show keyboard brings them back (#2869). Off by default. */
    var voiceBarFromMenu: Boolean
        get() = prefs.getBoolean(VOICE_BAR_FROM_MENU, false)
        set(value) { prefs.edit().putBoolean(VOICE_BAR_FROM_MENU, value).apply() }
    /** Settings › Оформление › Height: whole percents of Normal. The seven steps an older Hex kept read as
     * their own percents until the slider is moved. */
    var height: KeyboardHeight
        get() = KeyboardHeight.of(prefs.getInt(HEIGHT_PERCENT, KeyboardHeight.of(prefs.getString(HEIGHT, null)).percent))
        set(value) { prefs.edit().putInt(HEIGHT_PERCENT, value.percent).apply() }
    /** Labs › Keyboard › Custom height: the rows at [customHeightPercent] of Normal's step instead of [height]'s (#4077). */
    var customHeight: Boolean
        get() = prefs.getBoolean(CUSTOM_HEIGHT, false)
        set(value) { prefs.edit().putBoolean(CUSTOM_HEIGHT, value).apply() }
    var customHeightPercent: Int
        get() = CustomHeight.clamp(prefs.getInt(CUSTOM_HEIGHT_PERCENT, height.percent))
        set(value) { prefs.edit().putInt(CUSTOM_HEIGHT_PERCENT, CustomHeight.clamp(value)).apply() }
    /** The height the keys are built at: the Custom height lab's percent while it is on, else the Height slider's. */
    val shownHeight: KeyboardHeight get() = if (customHeight) KeyboardHeight.of(customHeightPercent) else height
    /** Labs › Keyboard › Hold space: what a still hold of the space bar does ([HoldSpace]) — the dictation-language
     * list, the trackpad, or a dictation that goes on while the key is held (push to talk, as the Hex key's hold;
     * our Space hold, which dictated by default). The bar's slide to move the cursor, and a press that types its
     * space, are the same in every choice; Settings › Keyboard › Space swipe says what the slide does. A choice
     * saved always wins; without one, the older switches are read as it: upstream's Hold space to move the cursor
     * (on: Move the cursor), then our Space hold (on, its default: Dictate; off: Move the cursor, a hold that did
     * nothing being no choice of theirs) — so the space bar dictates where neither was ever kept, as it always has here. */
    var holdSpace: HoldSpace
        get() = HoldSpace.of(prefs.getString(HOLD_SPACE, null), legacyCursor = prefs.getBoolean(SPACE_HOLD_CURSOR, false),
            legacyDictates = prefs.getBoolean(SPACE_HOLD_DICTATES, true))
        set(value) { prefs.edit().putString(HOLD_SPACE, value.key).apply() }
    /** Whether a still hold of the space bar dictates: [holdSpace]'s Dictate. */
    val spaceHoldDictates get() = holdSpace.hold == HoldSpace.Hold.Dictation
    /** Settings › Keyboard › Space swipe: a slide on the space bar switches the keys' language, as the
     * language key beside it does. On by default; off, the slide moves the cursor along the line. */
    var spaceSwipeLanguage: Boolean
        get() = prefs.getBoolean(SPACE_SWIPE_LANGUAGE, true)
        set(value) { prefs.edit().putBoolean(SPACE_SWIPE_LANGUAGE, value).apply() }
    /** Settings › Keyboard › Emoji key: where the emoji key shows. Both is what the keyboard always had. */
    var emojiKeyPlace: EmojiKeyPlace
        get() = EmojiKeyPlace.of(prefs.getString(EMOJI_KEY_PLACE, null))
        set(value) { prefs.edit().putString(EMOJI_KEY_PLACE, value.key).apply() }
    /** Settings › Keyboard › Top row: the strip's tool buttons in their order ([TopRowTools]); the cursor
     * arrows and the empty place come last until moved. An older install's arrows-and-alignment save is
     * carried into the pairs and the empty place on the first read. */
    var topRowOrder: List<StripTool>
        get() { carried(); return TopRowTools.order(prefs.getString(TOP_ROW_ORDER, null)) }
        set(value) { prefs.edit().putString(TOP_ROW_ORDER, TopRowTools.kept(value)).apply() }
    /** Settings › Keyboard › Top row: the buttons hidden there; the cursor arrows and the empty place until
     * shown. */
    var topRowHidden: Set<StripTool>
        get() { carried(); return TopRowTools.hidden(prefs.getString(TOP_ROW_HIDDEN, null)) }
        set(value) { prefs.edit().putString(TOP_ROW_HIDDEN, TopRowTools.kept(value)).apply() }
    /** Settings › Keyboard › Top row › Alignment: where the row's buttons sit when the empty place isn't
     * there to stretch between them. Left, as the row always was, by default. */
    var topRowAlign: TopRowAlign
        get() = TopRowAlign.of(prefs.getString(TOP_ROW_ALIGN, null))
        set(value) { prefs.edit().putString(TOP_ROW_ALIGN, value.key).apply() }

    /** An older install's Top row — four arrow buttons and an alignment of its own — carried once into the
     * pairs and the empty place it is now. */
    private fun carried() {
        val carried = TopRowTools.carried(prefs.getString(TOP_ROW_ORDER, null), prefs.getString(TOP_ROW_HIDDEN, null),
            if (prefs.contains(TOP_ROW_RIGHT)) prefs.getBoolean(TOP_ROW_RIGHT, false) else null) ?: return
        prefs.edit().putString(TOP_ROW_ORDER, TopRowTools.kept(carried.order))
            .putString(TOP_ROW_HIDDEN, TopRowTools.kept(carried.hidden)).apply()
    }
    /** Settings › Keyboard › Top row: the strip's "Hex menu ›" button. Off by default — the menu is a hold
     * of Enter away, whose gear says so — and back on here for the button in the row. */
    var topRowMenuKey: Boolean
        get() = prefs.getBoolean(TOP_ROW_MENU_KEY, false)
        set(value) { prefs.edit().putBoolean(TOP_ROW_MENU_KEY, value).apply() }
    /** Settings › Keyboard › Top row: the Hex menu button as its Hex mark alone (the words take too much
     * of the row) or with its words. The mark alone by default. */
    var topRowMenuLabel: Boolean
        get() = prefs.getBoolean(TOP_ROW_MENU_LABEL, false)
        set(value) { prefs.edit().putBoolean(TOP_ROW_MENU_LABEL, value).apply() }
    /** Settings › Оформление › Key colors: Automatic until a theme is chosen. Once a Labs flag, the choice it
     * kept while the flag was off is the one that plays now. */
    var keyColor: KeyColor
        get() = KeyColor.of(prefs.getString(KEY_COLOR, null))
        set(value) { prefs.edit().putString(KEY_COLOR, value.key).apply() }
    /** Settings › Оформление › Theme: a whole-board theme — the keys and the background both — which wins over
     * Key colors while one is chosen. System is the board as it always was. */
    var theme: KeyboardTheme
        get() = KeyboardTheme.of(prefs.getString(THEME, null))
        set(value) { prefs.edit().putString(THEME, value.key).apply() }
    /** Settings › Оформление › Keyboard background: what sits under the keys whatever the theme — the theme's
     * own board, one colour, or this phone's picture. Own photo was a theme once: its choice moves here,
     * the picture kept where it was. */
    var background: KeyboardBackground
        get() {
            if (prefs.getString(THEME, null) == "photo") {
                // The theme that was the picture becomes the System board it fell back to, once.
                prefs.edit().putString(THEME, KeyboardTheme.System.key).putString(BACKGROUND, KeyboardBackground.Photo.key).apply()
            }
            return KeyboardBackground.of(prefs.getString(BACKGROUND, null))
        }
        set(value) { prefs.edit().putString(BACKGROUND, value.key).apply() }
    /** Settings › Оформление › Keyboard background › Цвет: the board's own colour, written as #RRGGBB —
     * null while none of one's own is kept (the key itself gone, not a colour that happens to match the
     * theme), the theme's own board then, so it follows the theme as the keys' colours do. */
    var backgroundColor: Int?
        get() = prefs.getString(BACKGROUND_COLOR, null)?.let(KeyDesigns::color)
        set(value) {
            val edit = prefs.edit()
            if (value == null) edit.remove(BACKGROUND_COLOR) else edit.putString(BACKGROUND_COLOR, "#%06X".format(value and 0xFFFFFF))
            edit.apply()
        }
    /** Settings › Оформление › Theme › Own photo: the veil's whole percents of black over the picture. */
    var photoDim: Int
        get() = prefs.getInt(PHOTO_DIM, 30)
        set(value) { prefs.edit().putInt(PHOTO_DIM, value).apply() }
    /** Settings › Оформление › Theme › Own photo: the blur's whole percents of its own furthest reach. */
    var photoBlur: Int
        get() = prefs.getInt(PHOTO_BLUR, 15)
        set(value) { prefs.edit().putInt(PHOTO_BLUR, value).apply() }
    /** Own photo: bumped each time a new picture is kept, so the keyboard builds itself again over it. */
    var photoRevision: Int
        get() = prefs.getInt(PHOTO_REVISION, 0)
        set(value) { prefs.edit().putInt(PHOTO_REVISION, value).apply() }
    /** Settings › Оформление › Key borders: a rim drawn around each keycap, off (the keys as they always were)
     * by default. */
    var keyBorders: Boolean
        get() = prefs.getBoolean(KEY_BORDERS, false)
        set(value) { prefs.edit().putBoolean(KEY_BORDERS, value).apply() }
    /** Settings › Оформление › Corner rounding: the keycaps' corner radius in dp; kept as stored and drawn
     * within [KeyLooks]' bounds. */
    var keyCorner: Int
        get() = prefs.getInt(KEY_CORNER, KeyboardMetrics.CORNER.toInt())
        set(value) { prefs.edit().putInt(KEY_CORNER, value).apply() }
    /** Settings › Оформление › Letter size: whole percents of the letters' drawn size, 100 theirs. The
     * letters, the symbols on ?123 and =\<, the service keys' words and the corner hints follow it. */
    var letterSize: Int
        get() = prefs.getInt(LETTER_SIZE, 100)
        set(value) { prefs.edit().putInt(LETTER_SIZE, value).apply() }
    /** Settings › Оформление › Digit size: the same percents for the digits alone — the 1–0 row above the
     * letters and the phone and PIN pads. An older install's letter size, kept whole for both until the
     * digits are given their own. */
    var digitSize: Int
        get() = prefs.getInt(DIGIT_SIZE, prefs.getInt(LETTER_SIZE, 100))
        set(value) { prefs.edit().putInt(DIGIT_SIZE, value).apply() }
    /** Settings › Оформление › Corner hints: the small digits and symbols in the keys' corners, on by default. */
    var keyHints: Boolean
        get() = prefs.getBoolean(KEY_HINTS, true)
        set(value) { prefs.edit().putBoolean(KEY_HINTS, value).apply() }
    /** Settings › Оформление › Sound: the phone's key click as a key goes down, on (as it always was, while
     * the system's Touch sounds are on) by default. */
    var keySound: Boolean
        get() = prefs.getBoolean(KEY_SOUND, true)
        set(value) { prefs.edit().putBoolean(KEY_SOUND, value).apply() }
    /** Settings › Оформление › Звук нажатия › Щелчок в режиме вибрации: the click sounds on a phone in
     * vibrate mode too; a fully silent one (or «Не беспокоить» without sounds) keeps its quiet whatever
     * this says. On by default. */
    var soundInVibrate: Boolean
        get() = prefs.getBoolean(SOUND_IN_VIBRATE, true)
        set(value) { prefs.edit().putBoolean(SOUND_IN_VIBRATE, value).apply() }
    /** Settings › Оформление › Звук нажатия › Звук: which set the keys click in. Щелчок, the click Hex
     * always had, by default. */
    var clickSet: ClickSet
        get() = ClickSet.of(prefs.getString(SOUND_SET, null))
        set(value) { prefs.edit().putString(SOUND_SET, value.key).apply() }
    /** Labs › Keyboard › Key click volume (#3005): the key click at [keyClickPercent] instead of the phone's own
     * level, with the sound set and the vibrate-mode rule beside it (KeyClickRows). Off by default, the keys click at
     * their own level (100%). [TypingPreferences.soundVolume], the older Оформление › Sound volume slider, is the same
     * number to this: a saved volume under 100 is the lab on at it, and one of 0 the Sound switch off. */
    var keyClickVolume: Boolean
        get() = carriedClick()
        set(value) { prefs.edit().putBoolean(KEY_CLICK_VOLUME, value).apply() }
    /** Labs › Keyboard › Key click volume's slider, [KeyClick.MIN]–[KeyClick.MAX]%; kept while the lab is off. */
    var keyClickPercent: Int
        get() = KeyClick.clamp(prefs.getInt(KEY_CLICK_PERCENT, KeyClick.DEFAULT))
        set(value) { prefs.edit().putInt(KEY_CLICK_PERCENT, KeyClick.clamp(value)).apply() }
    /** [KEY_CLICK_VOLUME], after the older Sound volume slider ([SOUND_VOLUME]) is carried into the lab once: a
     * volume under 100 turns the lab on at it, and 0 the Sound switch off (no click at all was the slider's 0: that is
     * the switch's off now, not a quiet lab). */
    private fun carriedClick(): Boolean {
        if (prefs.contains(KEY_CLICK_VOLUME) || !prefs.contains(SOUND_VOLUME)) return prefs.getBoolean(KEY_CLICK_VOLUME, false)
        val old = prefs.getInt(SOUND_VOLUME, 100)
        val on = old in KeyClick.MIN until 100
        prefs.edit().putBoolean(KEY_CLICK_VOLUME, on).putInt(KEY_CLICK_PERCENT, if (on) old else KeyClick.DEFAULT)
            .putBoolean(KEY_SOUND, old != 0 && prefs.getBoolean(KEY_SOUND, true)).apply()
        return on
    }
    /** Labs › Keyboard › Silent keys: the keys play no click at all, while haptics and dictation sounds stay (#4357).
     * Off by default. */
    var silentKeys: Boolean
        get() = prefs.getBoolean(SILENT_KEYS, false)
        set(value) { prefs.edit().putBoolean(SILENT_KEYS, value).apply() }
    /** The key click's share of its own volume, 0 to 100 whole: [keyClickPercent] while the lab is on, else 100. */
    var soundVolume: Int
        get() = if (keyClickVolume) keyClickPercent else 100
        set(value) { keyClickVolume = value in KeyClick.MIN until 100; if (keyClickVolume) keyClickPercent = value }
    /** Labs › Keyboard › Keypress vibration strength (#3319): typing taps at [keyVibrationPercent] of the vibrator's
     * range instead of its default tap, on phones with amplitude control (KeyVibrationRows). Off by default, 100 the
     * phone's own effects as they always were. [hapticStrength], the older Оформление › Vibration strength slider, is
     * the same number to this: a saved strength under 100 is the lab on at it, and one of 0 the Haptics switch off. */
    var keyVibration: Boolean
        get() = carriedVibration()
        set(value) { prefs.edit().putBoolean(KEY_VIBRATION, value).apply() }
    /** Labs › Keyboard › Keypress vibration strength's slider, [KeyVibration.MIN]–[KeyVibration.MAX]%; kept while
     * the lab is off. */
    var keyVibrationPercent: Int
        get() = KeyVibration.clamp(prefs.getInt(KEY_VIBRATION_PERCENT, KeyVibration.DEFAULT))
        set(value) { prefs.edit().putInt(KEY_VIBRATION_PERCENT, KeyVibration.clamp(value)).apply() }
    /** [KEY_VIBRATION], after the older Vibration strength slider ([HAPTIC_STRENGTH]) is carried into the lab once:
     * a strength under 100 turns the lab on at it, and 0 the Haptics switch off (no vibration at all was the slider's
     * 0: that is the switch's off now, not a weak lab). */
    private fun carriedVibration(): Boolean {
        if (prefs.contains(KEY_VIBRATION) || !prefs.contains(HAPTIC_STRENGTH)) return prefs.getBoolean(KEY_VIBRATION, false)
        val old = prefs.getInt(HAPTIC_STRENGTH, 100)
        val on = old in KeyVibration.MIN until 100
        prefs.edit().putBoolean(KEY_VIBRATION, on).putInt(KEY_VIBRATION_PERCENT, if (on) old else KeyVibration.DEFAULT)
            .putBoolean("haptics", old != 0 && prefs.getBoolean("haptics", true)).apply()
        return on
    }
    /** The strength the keys' taps play at, whole percents: [keyVibrationPercent] while the lab is on, else 100, the
     * phone's own effects as they always were. */
    var hapticStrength: Int
        get() = if (keyVibration) keyVibrationPercent else 100
        set(value) { keyVibration = value in KeyVibration.MIN until 100; if (keyVibration) keyVibrationPercent = value }
    /** The strength the keys' taps play at, 0 while the Haptics switch is off. */
    val hapticLevel get() = if (haptics) hapticStrength else 0
    /** Settings › Оформление › One-handed keyboard: the keys narrow and hug the screen's left or right. */
    var oneHand: OneHand
        get() = OneHand.of(prefs.getString(ONE_HAND, null))
        set(value) { prefs.edit().putString(ONE_HAND, value.key).apply() }
    /** Labs › Keyboard › Open as the voice bar: with Voice bar from the Hex menu on, each showing of the keyboard starts
     * as the dictation bar, and Show keyboard brings the keys back until it closes (#3578). Off by default. */
    var voiceBarFirst: Boolean
        get() = prefs.getBoolean(VOICE_BAR_FIRST, false)
        set(value) { prefs.edit().putBoolean(VOICE_BAR_FIRST, value).apply() }
    /** Labs › Keyboard › Hold delay: Default (today's timing) until another step is chosen. */
    var holdDelay: HoldDelay
        get() = HoldDelay.of(prefs.getString(HOLD_DELAY, null))
        set(value) { prefs.edit().putString(HOLD_DELAY, value.key).apply() }
    /** Labs › Keyboard › Hold delay › Custom's slider, [HoldDelay.CUSTOM_MIN]–[HoldDelay.CUSTOM_MAX] ms (#4070); kept
     * while another step is chosen. */
    var holdDelayCustom: Int
        get() = HoldDelay.clampCustom(prefs.getInt(HOLD_DELAY_CUSTOM, HoldDelay.Custom.millis.toInt()))
        set(value) { prefs.edit().putInt(HOLD_DELAY_CUSTOM, HoldDelay.clampCustom(value)).apply() }
    /** How long a key is held before its accents or symbols show, at the chosen [holdDelay]. */
    val holdKeysMillis: Long get() = holdDelay.keys(holdDelayCustom)
    /** How long the space bar is held before its hold acts, from Android's [system] touch-and-hold delay. */
    fun holdSpaceMillis(system: Long): Long = holdDelay.space(system, holdDelayCustom)
    /** Labs › Keyboard › Hardware keyboard: with a Bluetooth or USB keyboard attached, Hex keeps a strip with the mic
     * and the suggestions instead of letting Android hide the whole input view, and reads the physical keys' typing
     * through its own autocorrect ([ly.anoma.hex.keyboard.HardwareKeyboard]). Off by default; off, no physical key is
     * read and the input view is Android's to hide. */
    var hardwareKeyboard: Boolean
        get() = prefs.getBoolean(HARDWARE_KEYBOARD, false)
        set(value) { prefs.edit().putBoolean(HARDWARE_KEYBOARD, value).apply() }
    /** Labs › Keyboard › Hardware keyboard › Dictation shortcut (#4262): the physical keyboard's chord that starts and
     * stops a dictation, Ctrl+Space until another is picked; kept while the lab is off. */
    var hardwareShortcut: HardwareShortcut
        get() = HardwareShortcut.of(prefs.getString(HARDWARE_SHORTCUT, null))
        set(value) { prefs.edit().putString(HARDWARE_SHORTCUT, value.key).apply() }
    /** Labs › Keyboard › Hardware keyboard › Hold the shortcut to talk (#4262): a dictation the shortcut started while
     * held past the hold delay finishes when it is let go; a tap still leaves it hands-free. Off by default. */
    var hardwareShortcutHold: Boolean
        get() = prefs.getBoolean(HARDWARE_SHORTCUT_HOLD, false)
        set(value) { prefs.edit().putBoolean(HARDWARE_SHORTCUT_HOLD, value).apply() }
    /** Labs › Keyboard › Test keyboard on Home: the practice field moves from Keyboard to Home (#2801). On by default in Hex RU,
     * so a new phone has somewhere to try the keyboard at once. */
    var testKeyboardOnHome: Boolean
        get() = prefs.getBoolean(TEST_KEYBOARD_ON_HOME, true)
        set(value) { prefs.edit().putBoolean(TEST_KEYBOARD_ON_HOME, value).apply() }

    // Remember only explicit rejection of this exact pair in this language; never save typed text.
    private fun pair(language: String, original: String, replacement: String): String {
        // A smart apostrophe counts as the straight one it replaces, so rejecting a fix twice still
        // blocks it when the keyboard inserts the fix's curly spelling.
        val bytes = (language + "\u0000" + original.lowercase(Locale.ROOT).replace('\u2019', '\'') + "\u0000" +
            replacement.lowercase(Locale.ROOT).replace('\u2019', '\'')).toByteArray()
        return Base64.getEncoder().encodeToString(MessageDigest.getInstance("SHA-256").digest(bytes))
    }
    fun blocked(language: String, original: String, replacement: String) =
        prefs.getInt(pair(language, original, replacement), 0) >= 2
    fun undo(language: String, original: String, replacement: String) {
        val key = pair(language, original, replacement)
        prefs.edit().putInt(key, (prefs.getInt(key, 0) + 1).coerceAtMost(2)).apply()
    }
    companion object {
        /** The store the activity and the IME both write. */
        const val PREFS = "typing"
        const val SUGGEST_SWEAR_WORDS = "suggestSwearWords"
        const val RUSSIAN_LAYOUT = "russianLayout"
        const val RUSSIAN_KEYS = "russianKeys"
        const val REMEMBER_APP_LANGUAGE = "rememberAppLanguage"
        const val NUMBER_ROW = "numberRow"
        const val LOCAL_CURRENCY = "localCurrency"
        const val EMOJI_SUGGESTIONS = "emojiSuggestions"
        const val WORD_SUGGESTIONS = "wordSuggestions"
        const val EMOJI_SEARCH = "emojiSearch"
        const val EMOJI_FAVOURITES = "emojiFavourites"
        const val PINNED_EMOJI = "pinnedEmoji"
        const val TOOLS_BETWEEN_WORDS = "toolsBetweenWords"
        const val SUGGESTIONS_OWN_LINE = "suggestionsOwnLine"
        const val SMART_QUOTES = "smartQuotes"
        const val SWIPE_DELETE_LETTERS = "swipeDeleteLetters"
        const val DELETE_WORDS = "deleteWords"
        const val DELETE_WORDS_DELAY = "deleteWordsDelay"
        const val DELETE_WORDS_SPEEDUP = "deleteWordsSpeedup"
        const val SPACE_HOLD_CURSOR = "spaceHoldCursor" // Upstream Hex's Labs › Hold space to move the cursor, read into holdSpace.
        const val MARKS_TAKE_FIX_SPACE = "marksTakeFixSpace"
        const val MARKS_KEEP_SPACE = "marksKeepSpace"
        const val HOLD_CLICK = "holdClick"
        const val SLIDE_TICKS = "slideTicks"
        const val CLOSING_QUOTE_TAKES_SPACE = "closingQuoteTakesSpace"
        const val SWIFTKEY_LAYOUT = "swiftKeyLayout"
        const val COMPACT_GERMAN = "compactGerman"
        const val HUNGARIAN_QWERTY = "hungarianQwerty"
        const val ARABIC_LAYOUT = "arabicLayout"
        const val KOREAN_LAYOUT = "koreanLayout"
        const val LEARN_WORDS = "learnWords"
        const val ADAPTIVE_TOUCH = "adaptiveTouch"
        const val FAST_TAPS = "fastTaps"
        const val FAST_TAPS_GAIN = "fastTapsGain"
        const val LETTER_SPACES = "letterSpaces"
        const val SHIFTED_WORDS = "shiftedWords"
        const val USE_IMPORTED_WORDS = "importedWords"
        /** A counter [ImportedWords] bumps whenever the imported list changes, so the keyboard reads it again. */
        const val IMPORTED_WORDS = "importedWordsRevision"
        /** How many imported words are kept, saved with them. */
        const val IMPORTED_WORDS_COUNT = "importedWordsCount"
        const val PASSWORD_MANAGER_SUGGESTIONS = "passwordManagerSuggestions"
        const val CLIPBOARD_HISTORY = "clipboardHistory"
        const val OFFER_COPIED = "offerCopied"
        const val CLIPBOARD_KEYS = "clipboardKeys"
        const val VOICE_ONLY = "voiceOnly"
        const val VOICE_BAR_FROM_MENU = "voiceBarFromMenu"
        const val VOICE_BAR_FIRST = "voiceBarFirst"
        const val HEIGHT = "keyboardHeight"
        const val CUSTOM_HEIGHT = "customKeyboardHeight"
        const val CUSTOM_HEIGHT_PERCENT = "customKeyboardHeightPercent"
        /** The height slider's own whole percents, beside the steps an older Hex kept in [HEIGHT]. */
        const val HEIGHT_PERCENT = "keyboardHeightPercent"
        const val SPACE_HOLD_DICTATES = "spaceHoldDictates" // An older Space hold switch, carried into holdSpace.
        const val SPLIT_UNFOLDED = "splitUnfolded"
        const val HOLD_SPACE = "holdSpace"
        const val SPACE_SWIPE_LANGUAGE = "spaceSwipeLanguage"
        const val KEYBOARD_TOOLS = "keyboardTools"
        const val EMOJI_KEY_PLACE = "emojiKeyPlace"
        const val TOP_ROW_ORDER = "topRowOrder"
        const val TOP_ROW_HIDDEN = "topRowHidden"
        const val TOP_ROW_ALIGN = "topRowAlign"
        /** An older install's Top row › Alignment, kept only to be carried into the empty place. */
        const val TOP_ROW_RIGHT = "topRowRight"
        const val TOP_ROW_MENU_KEY = "topRowMenuKey"
        const val TOP_ROW_MENU_LABEL = "topRowMenuLabel"
        const val HEX_KEY_LEFT = "hexKeyLeft" // An older install's Labs choice, carried into hexKeyPlace.
        const val HEX_KEY_PLACE = "hexKeyPlace"
        const val VOLUME_IN_MENU = "volumeInMenu"
        const val KEY_COLOR = "keyColor"
        const val THEME = "boardTheme"
        const val BACKGROUND = "keyboardBackground"
        const val BACKGROUND_COLOR = "keyboardBackgroundColor"
        const val PHOTO_DIM = "photoDim"
        const val PHOTO_BLUR = "photoBlur"
        const val PHOTO_REVISION = "photoRevision"
        const val KEY_BORDERS = "keyBorders"
        const val KEY_CORNER = "keyCorner"
        const val LETTER_SIZE = "letterSize"
        const val DIGIT_SIZE = "digitSize"
        const val KEY_HINTS = "keyHints"
        const val KEY_SOUND = "keySound"
        const val SOUND_IN_VIBRATE = "soundInVibrate"
        const val SOUND_SET = "soundSet"
        const val SOUND_VOLUME = "soundVolume" // The older Sound volume slider, carried into the key click volume lab.
        const val HAPTIC_STRENGTH = "hapticStrength" // The older Vibration strength slider, carried into the vibration lab.
        const val KEY_CLICK_VOLUME = "keyClickVolume"
        const val KEY_CLICK_PERCENT = "keyClickPercent"
        const val SILENT_KEYS = "silentKeys"
        const val KEY_VIBRATION = "keyVibration"
        const val KEY_VIBRATION_PERCENT = "keyVibrationPercent"
        const val ONE_HAND = "oneHand"
        const val HOLD_DELAY = "holdDelay"
        const val HOLD_DELAY_CUSTOM = "holdDelayCustom"
        const val RECENT_LANGUAGES_FIRST = "recentLanguagesFirst"
        const val HARDWARE_KEYBOARD = "hardwareKeyboard"
        const val HARDWARE_SHORTCUT = "hardwareShortcut"
        const val HARDWARE_SHORTCUT_HOLD = "hardwareShortcutHold"
        const val TEST_KEYBOARD_ON_HOME = "testKeyboardOnHome"
    }
}
