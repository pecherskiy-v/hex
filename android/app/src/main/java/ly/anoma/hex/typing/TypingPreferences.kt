package ly.anoma.hex.typing

import android.content.Context
import android.content.SharedPreferences
import java.security.MessageDigest
import ly.anoma.hex.keyboard.ClickSet
import ly.anoma.hex.keyboard.EmojiKeyPlace
import ly.anoma.hex.keyboard.HexKeyPlace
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
    /** Labs › Keyboard › Adaptive touch: the decoder reads taps with your own key centres once it has learned them
     * ([AdaptiveTouch], kept by [AdaptiveTouchStore]). Off by default. */
    var adaptiveTouch: Boolean
        get() = prefs.getBoolean(ADAPTIVE_TOUCH, false)
        set(value) { prefs.edit().putBoolean(ADAPTIVE_TOUCH, value).apply() }
    /** Labs › Keyboard › Clipboard history: the last texts copied, kept on this phone and offered in the Hex menu
     * ([ly.anoma.hex.keyboard.ClipboardHistory]). Off by default; off, the clipboard is never read for it. */
    var clipboardHistory: Boolean
        get() = prefs.getBoolean(CLIPBOARD_HISTORY, false)
        set(value) { prefs.edit().putBoolean(CLIPBOARD_HISTORY, value).apply() }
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
    /** Labs › Keyboard › Volume in the Hex menu: a Volume row that opens Android's own volume panel (#2868).
     * Off by default. */
    var volumeInMenu: Boolean
        get() = prefs.getBoolean(VOLUME_IN_MENU, false)
        set(value) { prefs.edit().putBoolean(VOLUME_IN_MENU, value).apply() }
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
    /** Settings › Keyboard › Space hold: a still hold of the space bar dictates (push to talk), as the Hex
     * key's does. On by default; off, the hold does nothing and the press goes on to type its space. */
    var spaceHoldDictates: Boolean
        get() = prefs.getBoolean(SPACE_HOLD_DICTATES, true)
        set(value) { prefs.edit().putBoolean(SPACE_HOLD_DICTATES, value).apply() }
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
    /** Settings › Оформление › Sound volume: whole percents of the key click's own volume. */
    var soundVolume: Int
        get() = prefs.getInt(SOUND_VOLUME, 100)
        set(value) { prefs.edit().putInt(SOUND_VOLUME, value).apply() }
    /** Settings › Оформление › Vibration strength: whole percents, 100 the phone's own effects as they always
     * were. */
    var hapticStrength: Int
        get() = prefs.getInt(HAPTIC_STRENGTH, 100)
        set(value) { prefs.edit().putInt(HAPTIC_STRENGTH, value).apply() }
    /** The strength the keys' taps play at, 0 while the Haptics switch is off. */
    val hapticLevel get() = if (haptics) hapticStrength else 0
    /** Settings › Оформление › One-handed keyboard: the keys narrow and hug the screen's left or right. */
    var oneHand: OneHand
        get() = OneHand.of(prefs.getString(ONE_HAND, null))
        set(value) { prefs.edit().putString(ONE_HAND, value.key).apply() }
    /** Labs › Keyboard › Test keyboard on Home: the practice field moves from Keyboard to Home (#2801). Off by default. */
    var testKeyboardOnHome: Boolean
        get() = prefs.getBoolean(TEST_KEYBOARD_ON_HOME, false)
        set(value) { prefs.edit().putBoolean(TEST_KEYBOARD_ON_HOME, value).apply() }

    // Remember only explicit rejection of this exact pair in this language; never save typed text.
    private fun pair(language: String, original: String, replacement: String): String {
        // A smart apostrophe counts as the straight one it replaces, so rejecting a fix twice still
        // blocks it when the keyboard inserts the fix's curly spelling.
        val bytes = (language + "\u0000" + original.lowercase().replace('\u2019', '\'') + "\u0000" +
            replacement.lowercase().replace('\u2019', '\'')).toByteArray()
        return android.util.Base64.encodeToString(MessageDigest.getInstance("SHA-256").digest(bytes), android.util.Base64.NO_WRAP)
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
        const val SMART_QUOTES = "smartQuotes"
        const val SWIPE_DELETE_LETTERS = "swipeDeleteLetters"
        const val MARKS_TAKE_FIX_SPACE = "marksTakeFixSpace"
        const val ADAPTIVE_TOUCH = "adaptiveTouch"
        const val USE_IMPORTED_WORDS = "importedWords"
        /** A counter [ImportedWords] bumps whenever the imported list changes, so the keyboard reads it again. */
        const val IMPORTED_WORDS = "importedWordsRevision"
        /** How many imported words are kept, saved with them. */
        const val IMPORTED_WORDS_COUNT = "importedWordsCount"
        const val PASSWORD_MANAGER_SUGGESTIONS = "passwordManagerSuggestions"
        const val CLIPBOARD_HISTORY = "clipboardHistory"
        const val VOICE_ONLY = "voiceOnly"
        const val VOICE_BAR_FROM_MENU = "voiceBarFromMenu"
        const val HEIGHT = "keyboardHeight"
        /** The height slider's own whole percents, beside the steps an older Hex kept in [HEIGHT]. */
        const val HEIGHT_PERCENT = "keyboardHeightPercent"
        const val SPACE_HOLD_DICTATES = "spaceHoldDictates"
        const val SPACE_SWIPE_LANGUAGE = "spaceSwipeLanguage"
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
        const val SOUND_VOLUME = "soundVolume"
        const val HAPTIC_STRENGTH = "hapticStrength"
        const val ONE_HAND = "oneHand"
        const val TEST_KEYBOARD_ON_HOME = "testKeyboardOnHome"
    }
}
