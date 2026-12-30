package ly.anoma.hex

import android.Manifest
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asComposePath
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import ly.anoma.hex.hexColor
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.zIndex
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import ly.anoma.hex.bubble.BubbleDock
import ly.anoma.hex.bubble.DictationBubble
import ly.anoma.hex.diagnostics.DiagnosticsPage
import ly.anoma.hex.diagnostics.ReportProblemPage
import ly.anoma.hex.history.History
import ly.anoma.hex.history.HistoryPage
import ly.anoma.hex.history.HistoryRetention
import ly.anoma.hex.history.label
import ly.anoma.hex.keyboard.Contrast
import ly.anoma.hex.keyboard.KeyChoice
import ly.anoma.hex.keyboard.KeyColor
import ly.anoma.hex.keyboard.ClickSet
import ly.anoma.hex.keyboard.HoldDelay
import ly.anoma.hex.keyboard.ClipboardHistory
import ly.anoma.hex.keyboard.EmojiKeyPlace
import ly.anoma.hex.keyboard.HexKeyPlace
import ly.anoma.hex.keyboard.KeyClicks
import ly.anoma.hex.keyboard.KeyDesigns
import ly.anoma.hex.keyboard.KeyGroup
import ly.anoma.hex.keyboard.KeyLooks
import ly.anoma.hex.keyboard.KeyPaints
import ly.anoma.hex.keyboard.KeyShape
import ly.anoma.hex.keyboard.KeyboardLetters
import ly.anoma.hex.keyboard.KeyboardBackground
import ly.anoma.hex.keyboard.KeyboardPhoto
import ly.anoma.hex.keyboard.MlKitModels
import ly.anoma.hex.keyboard.TranslateLanguages
import ly.anoma.hex.keyboard.TranslatorOptions
import ly.anoma.hex.keyboard.KeyboardTheme
import ly.anoma.hex.keyboard.KeyboardHeight
import ly.anoma.hex.keyboard.OneHand
import ly.anoma.hex.keyboard.colorToHsv
import ly.anoma.hex.keyboard.hexClip
import ly.anoma.hex.keyboard.hexOf
import ly.anoma.hex.keyboard.hsvToColor
import ly.anoma.hex.keyboard.OwnColors
import ly.anoma.hex.keyboard.shapePath
import ly.anoma.hex.keyboard.StripTool
import ly.anoma.hex.keyboard.Tap
import ly.anoma.hex.keyboard.tap
import ly.anoma.hex.keyboard.HoldSpace
import ly.anoma.hex.keyboard.TopRowAlign
import ly.anoma.hex.keyboard.TopRowTools
import ly.anoma.hex.keyboard.VoiceOnly
import ly.anoma.hex.upstream.UpstreamWatcher
import ly.anoma.hex.speech.*
import ly.anoma.hex.typing.AdaptiveTouchModel
import ly.anoma.hex.typing.AdaptiveTouchStore
import ly.anoma.hex.typing.AppLanguages
import ly.anoma.hex.typing.OwnHoldProblem
import ly.anoma.hex.typing.OwnHolds
import ly.anoma.hex.typing.PersonalDictionary
import ly.anoma.hex.typing.UserWord
import ly.anoma.hex.typing.TypingPreferences
import ly.anoma.hex.updates.Updates
import ly.anoma.hex.translate.TranslationTerms
import ly.anoma.hex.words.ImportedWordsRows
import ly.anoma.hex.words.WordReplacementsPage
import ly.anoma.hex.words.WordsFilePage
import ly.anoma.hex.words.WordsRows
import ly.anoma.hex.words.WordsStore
import com.google.android.gms.oss.licenses.OssLicensesMenuActivity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private enum class Page(val title: Int) {
    Home(R.string.app_name), Dictation(R.string.settings_dictation), Keyboard(R.string.settings_keyboard),
    Appearance(R.string.settings_appearance), Privacy(R.string.settings_privacy), Labs(R.string.settings_labs),
    Language(R.string.settings_dictation_language), Layout(R.string.settings_keyboard_layout),
    TopRow(R.string.settings_top_row), EmojiPlace(R.string.settings_emoji_key), OneHand(R.string.one_handed),
    Styles(R.string.settings_style), Microphone(R.string.microphone),
    Policy(R.string.settings_privacy_policy), Licences(R.string.settings_licences), Licence(R.string.settings_licences),
    TranslateTerms(R.string.translator_terms_title),
    Report(R.string.report_problem), Diagnostics(R.string.diagnostics),
    Replacements(R.string.words_replacements), WordsFile(R.string.words_file), KeyColors(R.string.key_color),
    Themes(R.string.theme), Background(R.string.background), KeyForge(R.string.key_forge), OwnHolds(R.string.own_holds),
    SoundSet(R.string.sound_set),
    DictationLength(R.string.dictation_limit), Dictionary(R.string.settings_personal_dictionary),
    NetworkServer(R.string.network_server), TranslateLanguages(R.string.settings_translate_languages),
    History(R.string.history_title), HistoryRetention(R.string.history_retention),
    HoldDelays(R.string.hold_delay), Sounds(R.string.dictation_sound), Holds(R.string.hold_space),
    HardwareShortcuts(R.string.hardware_shortcut);
    val parent get() = when (this) {
        Diagnostics, HoldDelays, Sounds, Holds, SoundSet, HardwareShortcuts -> Labs
        Language, Styles, Replacements, WordsFile, DictationLength, NetworkServer, Microphone -> Dictation
        Dictionary, TranslateLanguages -> Keyboard
        HistoryRetention -> History
        TopRow, OneHand, KeyColors, Themes, Background, KeyForge, OwnHolds -> Appearance
        Layout, EmojiPlace -> Keyboard
        Policy, Licences -> Privacy
        Licence -> Licences
        TranslateTerms -> TranslateLanguages
        else -> Home
    }
}

/** Settings › Dictation › Dock to the edge after: the while's name, or Off. */
internal val BubbleDock.label get() = when (this) {
    BubbleDock.Off -> R.string.bubble_dock_off
    BubbleDock.Seconds5 -> R.string.bubble_dock_5
    BubbleDock.Seconds15 -> R.string.bubble_dock_15
}

/** A dictation style's name, in the app and the keyboard's menu. */
internal val Style.label get() = when (this) {
    Style.Polished -> R.string.style_polished
    Style.Casual -> R.string.style_casual
    Style.Notes -> R.string.style_notes
    Style.Verbatim -> R.string.style_verbatim
}

/** A Settings › Оформление › One-handed choice's name. */
internal val OneHand.label get() = when (this) {
    OneHand.Off -> R.string.one_hand_off
    OneHand.Left -> R.string.one_hand_left
    OneHand.Right -> R.string.one_hand_right
}

/** A Settings › Keyboard › Emoji key place's name. */
internal val EmojiKeyPlace.label get() = when (this) {
    EmojiKeyPlace.Layout -> R.string.emoji_key_layout
    EmojiKeyPlace.Strip -> R.string.emoji_key_strip
    EmojiKeyPlace.Both -> R.string.emoji_key_both
}

/** A Settings › Keyboard › Top row alignment's name. */
internal val TopRowAlign.label get() = when (this) {
    TopRowAlign.Start -> R.string.top_row_align_start
    TopRowAlign.Center -> R.string.top_row_align_center
    TopRowAlign.End -> R.string.top_row_align_end
}

/** A Settings › Keyboard › Top row Hex button place's name. */
internal val HexKeyPlace.label get() = when (this) {
    HexKeyPlace.Right -> R.string.hex_key_place_right
    HexKeyPlace.Left -> R.string.hex_key_place_left
    HexKeyPlace.Between -> R.string.hex_key_place_between
    HexKeyPlace.Hidden -> R.string.hex_key_place_hidden
}

/** A strip tool's name in Settings › Keyboard › Top row. */
internal val StripTool.label get() = when (this) {
    StripTool.Emoji -> R.string.keyboard_emoji
    StripTool.Paste -> R.string.keyboard_tool_paste
    StripTool.Clipboard -> R.string.keyboard_menu_clipboard
    StripTool.Settings -> R.string.keyboard_tool_settings
    StripTool.Undo -> R.string.keyboard_tool_undo
    StripTool.Translate -> R.string.translator_button
    StripTool.ArrowsSide -> R.string.top_row_arrows_side
    StripTool.ArrowsUpDown -> R.string.top_row_arrows_up_down
    StripTool.Gap -> R.string.top_row_gap
}

/** Why a picked picture could not be kept, as the short reason under «Не удалось открыть это фото». */
internal val KeyboardPhoto.Reason.label get() = when (this) {
    KeyboardPhoto.Reason.Open -> R.string.background_photo_failed_open
    KeyboardPhoto.Reason.Format -> R.string.background_photo_failed_format
    KeyboardPhoto.Reason.Memory -> R.string.background_photo_failed_memory
    KeyboardPhoto.Reason.Write -> R.string.background_photo_failed_write
}

/** A Labs › Keyboard › Hold space choice's name, and the line under it. */
internal val HoldSpace.label get() = when (this) {
    HoldSpace.Languages -> R.string.hold_space_languages
    HoldSpace.Cursor -> R.string.hold_space_cursor_choice
    HoldSpace.Dictation -> R.string.hold_space_dictation
}
private val HoldSpace.detail get() = when (this) {
    HoldSpace.Languages -> R.string.hold_space_languages_detail
    HoldSpace.Cursor -> R.string.hold_space_cursor_detail_choice
    HoldSpace.Dictation -> R.string.hold_space_dictation_detail
}

/** A Labs › Keyboard › Hold delay step's name. */
internal val HoldDelay.label get() = when (this) {
    HoldDelay.VeryShort -> R.string.hold_delay_very_short
    HoldDelay.Short -> R.string.hold_delay_short
    HoldDelay.Default -> R.string.hold_delay_default
    HoldDelay.Long -> R.string.hold_delay_long
    HoldDelay.Custom -> R.string.hold_delay_custom
}

/** Licence files the credits name, in the order they appear in assets/licenses. */
private fun licenceFiles(context: Context) =
    context.assets.list("licenses").orEmpty().filter { it != "credits.txt" }.sorted()

@Composable
internal fun HexSettings(setup: Setup, speech: SpeechPreferences, typing: TypingPreferences,
                         phase: SpeechPhase, transcript: String,
                         notice: String?, dictate: () -> Unit, cancel: () -> Unit, clear: () -> Unit, setupPage: (Int) -> Unit,
                         systemSettings: () -> Unit, startPage: String? = null) {
    var page by rememberSaveable {
        mutableStateOf(when (startPage) {
            MainActivity.PAGE_KEYBOARD -> Page.Keyboard
            MainActivity.PAGE_DICTATION -> Page.Dictation
            MainActivity.PAGE_HISTORY -> Page.History
            MainActivity.PAGE_TRANSLATION_TERMS -> Page.TranslateTerms
            MainActivity.PAGE_DIAGNOSTICS -> Page.Diagnostics
            else -> Page.Home
        })
    }
    var licence by rememberSaveable { mutableStateOf("") }
    var practice by remember { mutableStateOf("") }
    val context = LocalContext.current
    // The activity and the IME write the same preferences.
    // Observe them even while trying the keyboard inside this page.
    var revision by remember { mutableIntStateOf(0) }
    DisposableEffect(context) {
        val stores = listOf("speech", "typing", History.PREFS, DictationBubble.PREFS, AdaptiveTouchStore.FILE)
            .map { context.getSharedPreferences(it, Context.MODE_PRIVATE) }
        val changed = SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> revision++ }
        stores.forEach { it.registerOnSharedPreferenceChangeListener(changed) }
        onDispose { stores.forEach { it.unregisterOnSharedPreferenceChangeListener(changed) } }
    }
    val kept = remember(revision) { KeptSettings(speech, typing) }
    val automatic = remember(revision, LocalConfiguration.current) { speech.spoken }
    // What Automatic dictates in: one language, or with Labs › Automatic listens for the language those it chooses among.
    val automaticChoices = remember(revision, LocalConfiguration.current) { speech.automaticCandidates }
    val selectedLanguage = kept.selectedLanguage
    val listening = selectedLanguage == null && automaticChoices.size > 1
    val languageList = automaticChoices.joinToString(stringResource(R.string.language_list_separator)) { it.label }
    // A labs-only layout (العربية, 한국어) is listed only while its lab is on; one pinned before is kept until it is on again.
    val selectedLayout = remember(revision) { typing.pinnedLayout }
    val height = kept.height
    // Labs › Keyboard › Custom height: its percent stands in for Height's step while it is on.
    val customHeight = remember(revision) { if (typing.customHeight) typing.customHeightPercent else null }
    // Labs › Keyboard › Hold space: the language list, the trackpad, or our push-to-talk dictation.
    val holdSpace = kept.holdSpace
    val spaceDictates = holdSpace.hold == HoldSpace.Hold.Dictation
    val spaceSwipe = kept.spaceSwipe
    val keyboardTools = kept.keyboardTools
    val emojiPlace = kept.emojiPlace
    val topRowOrder = kept.topRowOrder
    val topRowHidden = kept.topRowHidden
    val topRowMenuKey = kept.topRowMenuKey
    val topRowAlign = kept.topRowAlign
    val hexKeyPlace = kept.hexKeyPlace
    val topRowMenuLabel = kept.topRowMenuLabel
    val style = kept.style
    val clean = kept.clean
    // Cleanup repairs English, Spanish, German, Norwegian and Indonesian. Automatic can choose among several:
    // one without rules is enough that a switch reading On would promise a cleanup nothing runs.
    val cleanAvailable = remember(revision, LocalConfiguration.current) {
        (if (selectedLanguage != null) listOf(selectedLanguage) else automaticChoices).all { SpokenCleanup.supports(it.code) }
    }
    // Settings › Dictation › Translate what I say: Spanish spoken, English written (Whisper, and the network server
    // when it can); a language other than Spanish leaves the switch doing nothing, as its note says.
    val translate = kept.translate
    val translatable = remember(revision, LocalConfiguration.current) { speech.translatable }
    // Labs › Dictation: Faster English dictation and its model, Pick the English model for this phone, Automatic
    // listens for the language.
    val fastEnglish = kept.fastEnglish
    val pickModel = kept.pickModel
    val listenForLanguage = kept.listenForLanguage
    val lowercase = kept.lowercase
    val endWithPeriod = kept.endWithPeriod
    val formatLists = kept.formatLists
    val spokenPunctuation = kept.spokenPunctuation
    // Settings › Dictation › Maximum recording length, as the page and its choices page read it.
    val dictationLimit = kept.dictationLimit
    // Settings › Dictation › Микрофон: the phone's own, Automatic, or a headset's (MicrophonePage).
    val microphone = kept.microphone
    val customVocabulary = kept.customVocabulary
    // Settings › Dictation › Network server: the switch on the Dictation page, the choice on its own.
    val networkServer = kept.networkServer
    val networkChoice = kept.networkChoice
    // Settings › Dictation › Fluid Speech Pro › Download over Wi-Fi only, on by default.
    val modelWifiOnly = kept.modelWifiOnly
    // Settings › Dictation › Live typing (TinyASR's words in the field while you speak), on by default: shown only while
    // TinyASR is the model chosen, kept whichever model is.
    val liveTyping = kept.liveTyping
    // Fluid Speech Pro's files on this phone: present with their size, or missing with the line that says where
    // they go. Re-read when the page is revisited, when a download ends, and after the card's own Delete
    // (modelCheck), so all three show up without a restart.
    val modelState = FluidModelDownload.state
    var modelCheck by remember { mutableIntStateOf(0) }
    val fluid = remember(page, modelState, modelCheck) { if (page == Page.Dictation) FluidSpeechPro.status(context) else null }
    // Home's card asks the same of the chosen model, whichever it is, on the page a fresh install lands on.
    val homeModel = remember(page, modelState, modelCheck) { page != Page.Home || LocalModel.read(context).onPhone(context) }
    val modelFiles = remember(modelCheck, modelState) { FluidModelDownload.hasFiles(context) }
    // Labs › Faster English dictation's model (Parakeet), its files on the phone for Labs' rows and the model
    // list's; the same three reasons re-read it.
    val parakeet = remember(page, modelState, modelCheck) {
        if (page == Page.Dictation || page == Page.Labs) ParakeetModel.status(context) else null
    }
    val parakeetSize = remember(parakeet) { ModelSizes.of(context, LocalModel.Parakeet, parakeet) }
    /** The faster English model's size in whole MB, as Labs' rows say it: on the phone, else what the download takes. */
    val parakeetMb = remember(parakeetSize) {
        when (parakeetSize) {
            is ModelSize.OnPhone -> ModelSizes.wholeMb(parakeetSize.bytes)
            is ModelSize.Ahead -> parakeetSize.left?.let(ModelSizes::wholeMb) ?: ModelSizes.approxMb(parakeetSize.bytes)
            ModelSize.Unknown -> 0
        }
    }
    // The model whose deletion is asked — the list's Delete and Fluid Speech Pro's card both come to the one
    // question ([AskDialog]), and the deed is done only on its Delete.
    var askingDelete by remember { mutableStateOf<LocalModel?>(null) }
    // Settings › Dictation › Fluid Speech Pro's Model source: the manifest's address, empty for the default,
    // kept as the vocabulary editor keeps its terms and checked as it is typed like the server's.
    var modelSourceDraft by remember { mutableStateOf(speech.modelSource) }
    val modelSourceProblem = remember(modelSourceDraft) { NetworkAsr.urlProblem(modelSourceDraft.trim()) }
    // The download's own notification is part of it (a foreground service), so Android 13+ is asked to show it;
    // refused, the download runs all the same, followed here in Settings.
    val askNotifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        FluidModelDownload.start(context)
    }
    fun downloadModel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
            askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
        else FluidModelDownload.start(context)
    }
    // The new-Hex notice needs the same permission on Android 13+, asked for as the look is turned on:
    // refused, the look runs all the same and Settings itself says what it found.
    val askUpstreamNotifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    var upstreamOn by remember(revision) { mutableStateOf(UpstreamWatcher.enabled(context)) }
    val upstreamState by UpstreamWatcher.state.collectAsState()
    // Settings › Оформление › Keyboard background › Своё фото: the system's Photo Picker, which hands a picture
    // over with no permission. It is copied into the app's own storage in the process's own scope — the picker's
    // Activity can take this screen away while the picture is still being read, and the copy must land all the
    // same — and the revision bump that follows has the keyboard build itself again over the new picture. What
    // became of it sits in KeyboardPhoto.outcome, which the page reads whenever it is composed again.
    val pickPhoto = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) {
            val app = context.applicationContext
            HexApp.applicationScope.launch {
                if (KeyboardPhoto.keep(app, uri) is KeyboardPhoto.Outcome.Kept) {
                    val typing = TypingPreferences(app)
                    typing.photoRevision++
                    // A picture that arrived makes its own background the chosen one, unless another is.
                    if (typing.background != KeyboardBackground.Photo) typing.background = KeyboardBackground.Photo
                }
            }
        }
    }
    // An import or its Undo changes the terms under the editor, so it reloads them.
    val words = remember(context) { WordsStore(context) }
    val imports = remember(revision) { words.imports }
    var vocabularyDraft by remember(imports) { mutableStateOf(speech.vocabularyTerms.joinToString("\n")) }
    val signature = kept.signature
    val signatureSameLine = kept.signatureSameLine
    val learnFixes = kept.learnFixes
    val fieldWords = kept.fieldWords
    val fixStore = remember(context) { DictationFixStore(context) }
    val learnedFixes = remember(revision, learnFixes) { if (learnFixes) fixStore.learned() else emptyList() }
    val disabledFixes = remember(revision, learnFixes) { if (learnFixes) fixStore.disabled() else emptySet() }
    // The lab off stops learning and applying, not the records already on the phone: Delete stays reachable.
    val storedFixes = remember(revision) { fixStore.hasRecords() }
    var forgetting by remember { mutableStateOf(false) }
    var signatureDraft by remember { mutableStateOf(speech.signatureText) }
    val emojiSuggestions = kept.emojiSuggestions
    val emojiSearch = kept.emojiSearch
    val emojiFavourites = kept.emojiFavourites
    val toolsBetweenWords = kept.toolsBetweenWords
    // Settings › Keyboard › Top row › Suggestions on their own line: with Keyboard tools on, the strip's suggestions
    // have a line of their own and the tools keep theirs, so the lab below has nothing left to do.
    val suggestionsOwnLine = kept.suggestionsOwnLine
    val ownLine = suggestionsOwnLine && keyboardTools
    val clipboardHistory = kept.clipboardHistory
    val offerCopied = kept.offerCopied
    val clipboardKeys = kept.clipboardKeys
    val smartQuotes = kept.smartQuotes
    val swipeDeleteLetters = kept.swipeDeleteLetters
    val marksTakeFixSpace = kept.marksTakeFixSpace
    val marksKeepSpace = kept.marksKeepSpace
    val holdClick = kept.holdClick
    val slideTicks = kept.slideTicks
    val closingQuoteTakesSpace = kept.closingQuoteTakesSpace
    val swiftKeyLayout = kept.swiftKeyLayout
    val compactGerman = kept.compactGerman
    val hungarianQwerty = kept.hungarianQwerty
    val arabicLayout = kept.arabicLayout
    val koreanLayout = kept.koreanLayout
    val learnWords = kept.learnWords
    val adaptiveTouch = kept.adaptiveTouch
    val fastTaps = kept.fastTaps
    val letterSpaces = kept.letterSpaces
    val shiftedWords = kept.shiftedWords
    // Labs › Keyboard › Adaptive touch: how far it has learned (labelled taps on one key plane, and whether any reads your
    // own centres), and whether the phone keeps averages, which Reset touch learning removes even with the lab off.
    val touchStatus = remember(revision, adaptiveTouch) {
        if (adaptiveTouch) AdaptiveTouchStore.get(context).let { it.taps to it.anyActive } else null
    }
    val touchStored = remember(revision) { AdaptiveTouchStore.stored(context) }
    var resettingTouch by remember { mutableStateOf(false) }
    val passwordManager = kept.passwordManager
    val voiceOnly = kept.voiceOnly
    val voiceBarFromMenu = kept.voiceBarFromMenu
    val voiceBarFirst = kept.voiceBarFirst
    val splitUnfolded = kept.splitUnfolded
    val volumeInMenu = kept.volumeInMenu
    val recentLanguagesFirst = kept.recentLanguagesFirst
    // Labs › Dictate from Quick Settings is the tile service's enabled state, not a preference.
    var quickDictation by remember { mutableStateOf(QuickDictation.enabled(context)) }
    // Settings › Dictation › Плавающая кнопка диктовки: the switch, and what the button still needs — «Поверх других
    // приложений» and the microphone — both given in Android's own screens, so read again on coming back to the app.
    var bubbleOn by remember { mutableStateOf(DictationBubble.enabled(context)) }
    var bubbleCheck by remember { mutableIntStateOf(0) }
    val bubbleOverlay = remember(bubbleCheck) { DictationBubble.overlay(context) }
    val bubbleMic = remember(bubbleCheck) { DictationBubble.microphone(context) }
    // Settings › Dictation › Прятать к краю через, and whether the person has the button hidden now (the tile, the
    // notification and the button's own menu may have changed it while the app was away: read again on coming back).
    var bubbleDock by remember(revision) { mutableStateOf(DictationBubble.dock(context)) }
    val bubbleHidden = remember(bubbleCheck) { DictationBubble.hidden(context) }
    val bubbleLifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(bubbleLifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            // MainActivity brings the service up or down on the same resume; here only the page's own facts change.
            if (event == Lifecycle.Event.ON_RESUME) { bubbleOn = DictationBubble.enabled(context); bubbleCheck++ }
        }
        bubbleLifecycle.addObserver(observer)
        onDispose { bubbleLifecycle.removeObserver(observer) }
    }
    val askBubbleMic = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        bubbleCheck++; DictationBubble.sync(context)
    }
    // История: how long it keeps entries, the page and its choices page's one setting.
    val historyRetention = remember(revision) { History.retention(context) }
    // Settings › Оформление: the board's theme and the keys' colours and look, their sound and taps, the number row,
    // one hand and height.
    val theme = kept.theme
    // The keyboard background: what sits under the keys apart from the theme — its own colour kept
    // as the page writes it back, and the picture's dim and blur when one is kept.
    val background = kept.background
    val photoDim = kept.photoDim
    val photoBlur = kept.photoBlur
    // Own photo: whether a picture is kept, re-read whenever a new one arrives (the bump that follows it).
    val photoKept = remember(page, revision) { page == Page.Background && KeyboardPhoto.file(context).isFile }
    // The revision a new picture bumps: the card's preview is read again when it changes.
    val photoRevision = kept.photoRevision
    val keyColor = kept.keyColor
    val keyBorders = kept.keyBorders
    val keyCorner = kept.keyCorner
    val letterSize = kept.letterSize
    val digitSize = kept.digitSize
    val keyHints = kept.keyHints
    val keySound = kept.keySound
    // Звук нажатия: the click's own set, and whether it sounds in vibrate mode.
    val soundSet = kept.soundSet
    val soundVibrate = kept.soundVibrate
    val soundVolume = kept.soundVolume
    val oneHand = kept.oneHand
    // Labs › Keyboard › Answer apps' speech requests is the speech activity's enabled state, not a preference.
    var speechRequests by remember { mutableStateOf(SpeechRequests.enabled(context)) }
    // Labs › Dictation › Speech recognizer for apps is the recognition service's enabled state, not a preference.
    var speechRecognizer by remember { mutableStateOf(SpeechRecognizerLab.enabled(context)) }
    val dictationSounds = kept.dictationSounds
    // Звуки диктовки: the dictation sounds' set — not the key clicks' set above.
    val dictationSoundSet = kept.dictationSoundSet
    val holdDelay = kept.holdDelay
    val testOnHome = kept.testOnHome
    // A hidden field or leaving Labs shows the saved line again, never an unsaved draft.
    LaunchedEffect(page, signature) { if (page != Page.Labs || !signature) signatureDraft = speech.signatureText }
    LaunchedEffect(page, learnFixes) { if (page != Page.Labs || !learnFixes) forgetting = false }
    LaunchedEffect(page) { if (page != Page.Labs) resettingTouch = false }
    val autoCapitalize = kept.autoCapitalize
    val russianLayout = kept.russianLayout
    val rememberLanguage = kept.rememberLanguage
    // Forget the remembered languages asks first: what each app was last typed in can't be brought back.
    var forgettingLanguages by remember { mutableStateOf(false) }
    val autocorrect = kept.autocorrect
    val swearWords = kept.swearWords
    val wordSuggestions = kept.wordSuggestions
    val spatial = kept.spatial
    val swipe = kept.swipe
    val popups = kept.popups
    val haptics = kept.haptics
    val letterSymbols = kept.letterSymbols
    val numberRow = kept.numberRow
    val localCurrency = kept.localCurrency
    var copied by remember(transcript) { mutableStateOf(false) }
    fun open(next: Page) {
        if (phase != SpeechPhase.Idle) cancel(); page = next
    }
    BackHandler(page != Page.Home) { open(page.parent) }
    // The keyboard preview: the button in Оформление's own headers raises Hex itself over the page, over a
    // hidden field the InputMethodManager needs; back (or the button again) takes it down. Only a page the
    // keyboard's look is chosen on carries the button.
    val previewable = page in PREVIEW_PAGES
    var previewing by remember { mutableStateOf(false) }
    var wantedPreview by remember { mutableStateOf(false) }
    // Tapped while another keyboard is the default: the hint says so, with the chooser a tap away.
    LaunchedEffect(page, setup.chosen) { if (!previewable || setup.chosen) wantedPreview = false }
    val imm = remember { context.getSystemService(InputMethodManager::class.java) }
    val preview = remember { PreviewField(context) }
    fun showPreview() {
        if (!setup.chosen) { wantedPreview = true; return }
        previewing = true
        preview.field.requestFocus()
        imm.showSoftInput(preview.field, InputMethodManager.SHOW_IMPLICIT)
    }
    fun hidePreview() {
        previewing = false
        imm.hideSoftInputFromWindow(preview.field.windowToken, 0)
        preview.field.clearFocus()
    }
    // The preview comes down before the page behind it is left.
    BackHandler(previewing) { hidePreview() }
    ScreenPart { Box(Modifier.fillMaxSize().background(hexColor(R.color.page)).safeDrawingPadding(),
        contentAlignment = Alignment.TopCenter) {
        key(page) {
            Column(Modifier.widthIn(max = 520.dp).fillMaxWidth().verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp).padding(top = 12.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)) {
                PagePart { Column {
                    Row(Modifier.heightIn(min = 52.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (page == Page.Home) Image(painterResource(R.drawable.hex_mark), null, Modifier.size(27.dp),
                            colorFilter = ColorFilter.tint(hexColor(R.color.ink)))
                        else Box(Modifier.size(44.dp).clickable(role = Role.Button) { open(page.parent) },
                            contentAlignment = Alignment.CenterStart) {
                            Image(painterResource(R.drawable.ic_back), stringResource(R.string.back), Modifier.size(24.dp),
                                colorFilter = ColorFilter.tint(hexColor(R.color.ink)))
                        }
                        if (page == Page.Home) Spacer(Modifier.width(10.dp))
                        Label(when {
                            page == Page.Licence -> licence
                            else -> stringResource(page.title)
                        }, size = 26, weight = FontWeight.SemiBold,
                            lines = 2, mod = Modifier.semantics { heading() })
                        if (previewable) {
                            Spacer(Modifier.weight(1f))
                            Box(Modifier.size(40.dp).clip(RoundedCornerShape(20.dp))
                                .clickable(role = Role.Button) { if (previewing) hidePreview() else showPreview() },
                                contentAlignment = Alignment.Center) {
                                Image(painterResource(R.drawable.ic_keyboard), stringResource(R.string.preview_keyboard),
                                    Modifier.size(22.dp), colorFilter = ColorFilter.tint(
                                        hexColor(if (previewing || wantedPreview && !setup.chosen) R.color.ink else R.color.quiet)))
                            }
                        }
                    }
                    // Another keyboard is the default: the preview cannot show Hex, so the hint asks for it.
                    if (previewable && wantedPreview && !setup.chosen) Card(Modifier.padding(top = 8.dp)) {
                        Label(stringResource(R.string.preview_choose_hex), muted = true, size = 14, lines = Int.MAX_VALUE,
                            mod = Modifier.padding(horizontal = 16.dp).padding(top = 12.dp))
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                            Action(stringResource(R.string.preview_choose)) { imm.showInputMethodPicker() }
                        }
                    }
                    if (page == Page.Home) {
                        val steps = listOf(setup.mic, setup.chosen).count { !it }
                        val status = when {
                            steps > 0 -> pluralStringResource(R.plurals.home_finish_setup, steps, steps)
                            else -> stringResource(R.string.home_ready)
                        }
                        Row((if (steps > 0) Modifier.clickable(role = Role.Button) { setupPage(1) } else Modifier)
                            .heightIn(min = if (steps > 0) 44.dp else 26.dp), verticalAlignment = Alignment.CenterVertically) {
                            if (steps == 0) Image(painterResource(R.drawable.ic_check), null, Modifier.size(16.dp),
                                colorFilter = ColorFilter.tint(hexColor(R.color.quiet)))
                            Spacer(Modifier.width(4.dp)); Label(status, muted = true, size = 14)
                            if (steps > 0) Label("  ›", muted = true)
                        }
                    }
                } }
                when (page) {
                    Page.Home -> PagePart {
                        // The model's files missing and nothing downloading them: the one card on top of Home,
                        // where a fresh install lands, offering the models to pick from. While one comes down its friendly line and
                        // thin bar are here instead, and the card goes once the files are in.
                        if (!homeModel) Card {
                            Column(Modifier.padding(horizontal = 16.dp).padding(top = 14.dp)) {
                                Label(stringResource(R.string.home_model_card), weight = FontWeight.Medium)
                                if (modelState.active) {
                                    Label(downloadLine(modelState), muted = true, size = 14, mod = Modifier.padding(top = 8.dp))
                                    Spacer(Modifier.height(10.dp))
                                    ThinProgress((modelState as? FluidModelState.Downloading)?.takeIf { it.of > 0 }
                                        ?.let { it.bytes.toFloat() / it.of })
                                } else Label(stringResource(R.string.setup_model_choose_note), muted = true, size = 13, lines = Int.MAX_VALUE,
                                    mod = Modifier.padding(top = 4.dp))
                            }
                            Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp, bottom = 2.dp),
                                horizontalArrangement = Arrangement.End) {
                                if (modelState.active) Action(stringResource(R.string.home_cancel)) { FluidModelDownload.cancel(context) }
                                else Action(stringResource(R.string.setup_model_pick)) { setupPage(4) }
                            }
                        }
                        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(hexColor(R.color.ink))
                            .height(52.dp), verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.weight(1f).fillMaxHeight().clickable(phase != SpeechPhase.Transcribing, role = Role.Button) { dictate() },
                                contentAlignment = Alignment.Center) {
                                Label(stringResource(when (phase) {
                                    SpeechPhase.Idle -> R.string.home_dictate
                                    SpeechPhase.Transcribing -> R.string.home_transcribing
                                    else -> R.string.home_finish
                                }), inverted = true, weight = FontWeight.SemiBold)
                            }
                            if (phase != SpeechPhase.Idle) Box(Modifier.fillMaxHeight().width(68.dp).clickable(role = Role.Button) { cancel() },
                                contentAlignment = Alignment.Center) { Label(stringResource(R.string.home_cancel), inverted = true, size = 14) }
                        }
                        if (transcript.isNotEmpty()) Card {
                            SelectionContainer { Label(transcript, mod = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 4.dp), lines = Int.MAX_VALUE) }
                            // iPhone Hex's Copy and Clear. Android 13 and later show their own copied preview.
                            Row(Modifier.padding(horizontal = 4.dp)) {
                                Action(stringResource(if (copied) R.string.home_copied else R.string.home_copy)) {
                                    context.getSystemService(ClipboardManager::class.java)
                                        ?.setPrimaryClip(hexClip(context.getString(R.string.app_name), transcript))
                                    copied = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU
                                }
                                Action(stringResource(R.string.home_clear), clear)
                            }
                        }
                        if (notice != null) Label(notice, muted = true, size = 14, lines = 3)
                        if (testOnHome) PracticeCard(practice) { practice = it }
                        Updates.HomeCard()
                        Card {
                            listOf(Page.Dictation, Page.History, Page.Keyboard, Page.Appearance, Page.Privacy, Page.Labs).forEachIndexed { i, dest ->
                                if (i != 0) Rule()
                                Entry(stringResource(dest.title), action = { open(dest) })
                            }
                        }
                        Card {
                            Entry(stringResource(R.string.home_keyboard_settings), value = "↗", action = systemSettings)
                            Rule(); Entry(stringResource(R.string.home_run_setup), action = { setupPage(1) })
                            Rule(); Entry(stringResource(R.string.report_problem), action = { open(Page.Report) })
                        }
                        Updates.SettingsCard()
                        VersionLine(context)
                    }
                    Page.Dictation -> PagePart {
                        // Плавающая кнопка диктовки: the switch over every app, the page's first and most visible item —
                        // not a dictation style, but what dictates where the keyboard can't be. On asks for the microphone
                        // if Hex hasn't it; the button comes up once both it and «Поверх других приложений» are given.
                        Card {
                            Toggle(stringResource(R.string.bubble_dictation), stringResource(R.string.bubble_dictation_detail),
                                bubbleOn) { on ->
                                bubbleOn = on
                                DictationBubble.setEnabled(context, on)
                                // sync brings the tile Android offers with the switch; the microphone's answer syncs too.
                                if (on && !bubbleMic) askBubbleMic.launch(Manifest.permission.RECORD_AUDIO) else DictationBubble.sync(context)
                            }
                            if (bubbleOn) {
                                // Прятать к краю через: off, or the while the button may sit untouched before it becomes
                                // a strip at its edge. The running service is told, so the while starts over at once.
                                Rule()
                                Column(Modifier.padding(start = 16.dp, end = 4.dp)) {
                                    Label(stringResource(R.string.bubble_dock), size = 15, mod = Modifier.padding(top = 10.dp))
                                    Label(stringResource(R.string.bubble_dock_detail), muted = true, size = 13, lines = Int.MAX_VALUE,
                                        mod = Modifier.padding(top = 2.dp))
                                }
                                BubbleDock.entries.forEachIndexed { i, it ->
                                    Entry(stringResource(it.label), value = if (it == bubbleDock) "✓" else "", action = {
                                        bubbleDock = it; DictationBubble.setDock(context, it); DictationBubble.sync(context)
                                    })
                                    if (i < BubbleDock.entries.lastIndex) Rule()
                                }
                            }
                            if (bubbleOn && bubbleHidden) {
                                Rule()
                                Label(stringResource(R.string.bubble_hidden_detail), muted = true, size = 13, lines = Int.MAX_VALUE,
                                    mod = Modifier.padding(horizontal = 16.dp, vertical = 12.dp))
                            }
                            if (bubbleOn && !bubbleOverlay) {
                                Rule()
                                Column(Modifier.padding(start = 16.dp, end = 4.dp)) {
                                    Label(stringResource(R.string.bubble_overlay_detail), muted = true, size = 13,
                                        lines = Int.MAX_VALUE, mod = Modifier.padding(top = 10.dp))
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                                        Action(stringResource(R.string.bubble_overlay_open)) {
                                            context.startActivity(DictationBubble.permissionIntent(context))
                                        }
                                    }
                                }
                            }
                            if (bubbleOn && bubbleOverlay && !bubbleMic) {
                                Rule()
                                Column(Modifier.padding(start = 16.dp, end = 4.dp)) {
                                    Label(stringResource(R.string.bubble_mic_detail), muted = true, size = 13,
                                        lines = Int.MAX_VALUE, mod = Modifier.padding(top = 10.dp))
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                                        Action(stringResource(R.string.setup_settings)) {
                                            context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                                Uri.parse("package:${context.packageName}")))
                                        }
                                    }
                                }
                            }
                        }
                        Card {
                            Entry(stringResource(R.string.settings_style), value = stringResource(style.label), action = { open(Page.Styles) })
                            Rule(); Toggle(stringResource(R.string.dictation_lowercase), stringResource(R.string.dictation_lowercase_detail),
                                lowercase) { speech.lowercase = it }
                            Rule(); Toggle(stringResource(R.string.dictation_format_lists), stringResource(R.string.dictation_format_lists_detail),
                                formatLists) { speech.formatLists = it }
                            Rule(); Toggle(stringResource(R.string.dictation_spoken_punctuation), stringResource(R.string.dictation_spoken_punctuation_detail),
                                spokenPunctuation) { speech.spokenPunctuation = it }
                            Rule(); Toggle(stringResource(R.string.dictation_end_with_period), stringResource(R.string.dictation_end_with_period_detail),
                                endWithPeriod) { speech.endWithPeriod = it }
                            Rule(); Entry(stringResource(R.string.settings_dictation_language),
                                if (listening) languageList else null,
                                selectedLanguage?.label ?: stringResource(R.string.settings_automatic), { open(Page.Language) })
                            Rule(); Entry(stringResource(R.string.microphone), value = stringResource(microphone.label),
                                action = { open(Page.Microphone) })
                            Rule(); Entry(stringResource(R.string.dictation_limit), stringResource(R.string.dictation_limit_detail),
                                value = pluralStringResource(R.plurals.dictation_limit_minutes, dictationLimit, dictationLimit),
                                action = { open(Page.DictationLength) })
                        }
                        Card {
                            // Whisper translates only into English, and Hex offers it only for Spanish (the network
                            // server too, when it can): say which pair, and when the Dictation language means the
                            // switch does nothing.
                            Toggle(stringResource(R.string.settings_translate), stringResource(when {
                                !translatable -> R.string.settings_translate_needs_spanish
                                listening -> R.string.settings_translate_heard
                                else -> R.string.settings_translate_detail
                            }), translate, noteLines = Int.MAX_VALUE) { speech.translation = it }
                            Rule()
                            // Cleanup repairs some languages only: a switch reading On must promise a cleanup that runs.
                            Toggle(stringResource(R.string.settings_clean),
                                stringResource(if (cleanAvailable) R.string.settings_clean_detail else R.string.settings_clean_unavailable),
                                clean && cleanAvailable, enabled = cleanAvailable) { speech.clean = it }
                            Rule(); Toggle(stringResource(R.string.dictation_vocabulary), stringResource(R.string.dictation_vocabulary_detail),
                                customVocabulary) { speech.customVocabulary = it }
                            if (customVocabulary) {
                                val ink = hexColor(R.color.ink)
                                BasicTextField(value = vocabularyDraft, onValueChange = {
                                    vocabularyDraft = it; speech.vocabularyTerms = it.split('\n'); words.edited()
                                }, modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 14.dp),
                                    textStyle = TextStyle(color = ink, fontFamily = inter, fontSize = 16.sp),
                                    cursorBrush = SolidColor(ink), decorationBox = { field ->
                                        Box { if (vocabularyDraft.isEmpty()) Label(stringResource(R.string.dictation_vocabulary_hint), muted = true); field() }
                                    })
                            }
                            WordsRows(speech, words, revision, customVocabulary, { open(Page.Replacements) }, { open(Page.WordsFile) })
                        }
                        // Network server: the person's own transcriber, asked first; Fluid Speech Pro on this phone
                        // answers when it can't be reached. The protocol, the host and the port are chosen on the
                        // page, and plain http and Wyoming only ever name a host on the phone's own network
                        // (ServerAddress refuses the rest in code).
                        Card {
                            Toggle(stringResource(R.string.network_server), stringResource(R.string.network_server_detail),
                                networkServer) { speech.networkServer = it }
                            if (networkServer) {
                                Rule()
                                Entry(stringResource(R.string.network_server_setup),
                                    value = networkChoice.host.takeIf { it.isNotEmpty() }?.let { ServerAddress.summary(networkChoice) } ?: "",
                                    action = { open(Page.NetworkServer) })
                                // What answers when the server can't be reached: the model chosen below, on the
                                // phone — or nothing at all, the choice saying so.
                                Label(if (LocalModel.read(context) == LocalModel.None)
                                        stringResource(R.string.network_fallback_none_note)
                                    else stringResource(R.string.network_fallback_note, LocalModel.read(context).recognizer.label),
                                    muted = true, size = 13, mod = Modifier.padding(horizontal = 16.dp).padding(top = 4.dp, bottom = 10.dp))
                            }
                        }
                        // Which model a dictation on the phone runs on (and, with the network server on, the one that
                        // answers when the server can't be reached): Fluid Speech Pro by default, GigaAM v4 or one of
                        // its two fine-tunes (Russian), Whisper small or tiny (all languages), Parakeet (English only,
                        // upstream Hex's faster English model), TinyASR (Russian and English, the one that types live),
                        // a model of the person's own — or none, dictation then only while the server answers.
                        var localModel by remember { mutableStateOf(LocalModel.read(context)) }
                        Card {
                            val gigaV4 = remember(page, modelState, modelCheck) { if (page == Page.Dictation) GigaAmV4.status(context) else null }
                            val gigaDev = remember(page, modelState, modelCheck) { if (page == Page.Dictation) GigaAmDev.status(context) else null }
                            val gigaDev10K = remember(page, modelState, modelCheck) { if (page == Page.Dictation) GigaAmDev10K.status(context) else null }
                            val whisper = remember(page, modelState, modelCheck) { if (page == Page.Dictation) WhisperSmall.status(context) else null }
                            val tiny = remember(page, modelState, modelCheck) { if (page == Page.Dictation) WhisperTiny.status(context) else null }
                            val tinyasr = remember(page, modelState, modelCheck) { if (page == Page.Dictation) TinyAsrModel.status(context) else null }
                            var customUrl by remember { mutableStateOf(LocalModel.customUrl(context)) }
                            // The person's own model is either a NeMo Conformer TDT manifest or a direct link to a
                            // Whisper ggml file, and its row's readiness and buttons follow whichever the link names.
                            val custom = remember(page, modelState, modelCheck, customUrl) {
                                if (page != Page.Dictation) null
                                else LocalModel.customWhisperFile(customUrl)?.let { OwnWhisper.model(it).status(context) }
                                    ?: CustomTdt.status(context)
                            }
                            val customProblem = remember(customUrl) { customUrl.trim().takeIf { it.isNotEmpty() }?.let { NetworkAsr.urlProblem(it) } }
                            // Each model's files on the phone, for its row's readiness and its size.
                            fun statusOf(m: LocalModel): FluidSpeechPro.Status? = when (m) {
                                LocalModel.Fluid -> fluid
                                LocalModel.GigaAmV4 -> gigaV4
                                LocalModel.GigaAmDev -> gigaDev
                                LocalModel.GigaAmDev10K -> gigaDev10K
                                LocalModel.Whisper -> whisper
                                LocalModel.WhisperTiny -> tiny
                                LocalModel.Parakeet -> parakeet
                                LocalModel.TinyAsr -> tinyasr
                                LocalModel.Custom -> custom
                                LocalModel.None -> null
                            }
                            // What each row says about its size: the files' footprint when they are on the phone, else
                            // its bundled manifest's sum (about, to the nearest 10 MB), and for a GigaAM variant whose
                            // encoder a sibling already holds, only the bytes still to fetch.
                            val sizes = remember(page, modelState, modelCheck, customUrl) {
                                if (page != Page.Dictation) null
                                else LocalModel.entries.associateWith { ModelSizes.of(context, it, statusOf(it)) }
                            }
                            Label(stringResource(R.string.dictation_local_model), muted = true, size = 14,
                                mod = Modifier.padding(horizontal = 16.dp).padding(top = 12.dp))
                            LocalModel.entries.forEachIndexed { i, m ->
                                if (i > 0) Rule()
                                // Nothing to download, and None's readiness is the choice itself.
                                val ready = m == LocalModel.None || statusOf(m)?.present == true
                                val note = sizes?.get(m)?.let { ModelSizes.note(context, it) }?.let { " · $it" }
                                    ?: if (ready) "" else " · " + stringResource(R.string.dictation_local_not_downloaded)
                                Entry(m.title(context),
                                    stringResource(m.detail) + note,
                                    value = if (m == localModel) "✓" else if (!ready && m.let {
                                            it == LocalModel.GigaAmV4 || it == LocalModel.GigaAmDev || it == LocalModel.GigaAmDev10K ||
                                                it == LocalModel.Whisper || it == LocalModel.WhisperTiny || it == LocalModel.Parakeet ||
                                            it == LocalModel.TinyAsr
                                        }) "↓" else "",
                                    action = {
                                        // A model that isn't on the phone yet starts its download (its progress shows
                                        // below, as Fluid's does); it is chosen either way and runs once it is there.
                                        val dir = m.dir?.takeIf { m != LocalModel.Fluid }
                                        if (!ready && dir != null && !modelState.active) FluidModelDownload.start(context, model = dir)
                                        LocalModel.write(context, m); localModel = m
                                    })
                            }
                            // Settings › Dictation › Live typing, beside the model it belongs to: TinyASR's words appear in
                            // the field while you speak and are replaced by the final text. Only while TinyASR is chosen.
                            if (localModel == LocalModel.TinyAsr) {
                                Rule()
                                Toggle(stringResource(R.string.dictation_live_typing), stringResource(R.string.dictation_live_typing_detail),
                                    liveTyping) { speech.liveTyping = it }
                            }
                            // A downloaded GigaAM, Whisper or own model can go again, its files freed — after the one
                            // question every model's deletion asks; Fluid's own Delete is in its card below.
                            val chosenDir = when (localModel) {
                                LocalModel.Custom -> localModel.folder(context)
                                LocalModel.Fluid, LocalModel.None -> null
                                else -> localModel.dir
                            }
                            if (chosenDir != null && !(FluidModelDownload.target == chosenDir && modelState.active) &&
                                FluidModelDownload.hasFiles(context, chosenDir)) {
                                Rule()
                                Entry(stringResource(R.string.dictation_model_delete), action = { askingDelete = localModel })
                            }
                            // A person's own model: the address of its manifest (onnx-asr's NeMo Conformer TDT, the
                            // same files as Fluid Speech Pro's) or a direct link to a Whisper ggml file, checked as
                            // the server's address is, then downloaded.
                            if (localModel == LocalModel.Custom) {
                                Rule()
                                val ink = hexColor(R.color.ink)
                                BasicTextField(value = customUrl, onValueChange = {
                                    customUrl = it; LocalModel.setCustomUrl(context, it)
                                }, singleLine = true,
                                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(top = 12.dp, bottom = 6.dp),
                                    textStyle = TextStyle(color = ink, fontFamily = inter, fontSize = 16.sp),
                                    cursorBrush = SolidColor(ink), decorationBox = { field ->
                                        Box { if (customUrl.isEmpty()) Label(stringResource(R.string.dictation_custom_hint), muted = true); field() }
                                    })
                                Label(stringResource(if (customProblem != null) R.string.network_server_scheme else R.string.dictation_custom_note),
                                    size = 13, muted = true, lines = Int.MAX_VALUE,
                                    mod = Modifier.padding(horizontal = 16.dp).padding(bottom = 8.dp))
                                if (customUrl.isNotBlank() && customProblem == null && !modelState.active) {
                                    Rule()
                                    Action(stringResource(R.string.dictation_model_download)) {
                                        FluidModelDownload.start(context,
                                            model = if (LocalModel.customWhisperFile(customUrl) != null) OwnWhisper.DIR else CustomTdt.DIR)
                                    }
                                }
                            }
                            // The one question every model's deletion asks — the list's Delete and Fluid Speech Pro's
                            // card's: the model by name and by what it takes on the phone, what dictation switches to
                            // when it was the chosen one, and the red Delete that does it. Nothing goes before that.
                            askingDelete?.let { model ->
                                val chosen = LocalModel.read(context) == model
                                val fallback = if (chosen) ModelDeletion.fallback(context, model) else null
                                AskDialog(stringResource(R.string.dictation_model_delete_title),
                                    ModelDeletion.question(context, model, ModelDeletion.bytes(context, model, statusOf(model)), chosen, fallback),
                                    confirm = stringResource(R.string.dictation_model_delete_action),
                                    doIt = {
                                        ModelDeletion.delete(context, model, fallback ?: ModelDeletion.fallback(context, model))
                                        localModel = LocalModel.read(context); askingDelete = null; modelCheck++
                                    },
                                    dismiss = { askingDelete = null })
                            }
                        }
                        Card {
                            // Fluid Speech Pro's own rows: downloaded with the button below, or its files copied with adb —
                            // never bundled in the APK, so the row says where they go when they are missing. Only while it
                            // is the chosen model or has files here: with another model chosen, "not loaded, download it"
                            // would read as something dictation still needs.
                            val fluidRows = localModel == LocalModel.Fluid || modelFiles
                            if (fluidRows) Entry(stringResource(R.string.dictation_model_fluid), stringResource(R.string.dictation_model_fluid_detail),
                                fluidStatus(fluid ?: FluidSpeechPro.Status(false, 0)))
                            // The download itself, followed live: progress here and in its notification, either one
                            // a Cancel stops (the parts stay, so starting again resumes them).
                            if (modelState.active) {
                                if (fluidRows) Rule()
                                Column(Modifier.padding(start = 16.dp, end = 4.dp)) {
                                    // One download runs at a time, for whichever model started it: name it when it
                                    // isn't this card's own Fluid Speech Pro.
                                    if (FluidModelDownload.target != FluidSpeechPro.DIR)
                                        Label(stringResource(R.string.dictation_local_downloading,
                                            downloadTitle(context)),
                                            size = 14, mod = Modifier.padding(top = 8.dp))
                                    Label(when (modelState) {
                                        is FluidModelState.Fetching -> stringResource(R.string.dictation_model_checking)
                                        is FluidModelState.WaitingForWifi -> stringResource(R.string.dictation_model_waiting_wifi)
                                        is FluidModelState.Verifying -> stringResource(R.string.dictation_model_verifying)
                                        is FluidModelState.Downloading -> stringResource(R.string.dictation_model_progress,
                                            FluidModelFiles.progress(modelState.bytes, modelState.of), percent(modelState))
                                        is FluidModelState.Idle, is FluidModelState.Failed, is FluidModelState.Done -> ""
                                    }, muted = true, size = 14, lines = 2, mod = Modifier.padding(top = 10.dp))
                                    val downloading = modelState as? FluidModelState.Downloading
                                    if (downloading != null) Box(Modifier.padding(top = 8.dp).fillMaxWidth()
                                        .height(4.dp).clip(RoundedCornerShape(2.dp)).background(hexColor(R.color.modifier))) {
                                        Box(Modifier.fillMaxWidth(
                                            if (downloading.of > 0) (downloading.bytes.toFloat() / downloading.of).coerceIn(0f, 1f) else 0f)
                                            .fillMaxHeight().background(hexColor(R.color.ink)))
                                    }
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                                        Action(stringResource(R.string.home_cancel)) { FluidModelDownload.cancel(context) }
                                    }
                                }
                            } else {
                                if (modelState is FluidModelState.Failed) {
                                    if (fluidRows) Rule()
                                    Label(stringResource(R.string.dictation_model_failed, modelState.reason),
                                        muted = true, size = 13, lines = 3,
                                        mod = Modifier.padding(horizontal = 16.dp).padding(top = 10.dp))
                                }
                                if (fluidRows && fluid?.present != true) {
                                    Rule()
                                    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp).heightIn(min = 52.dp),
                                        verticalAlignment = Alignment.CenterVertically) {
                                        Label(stringResource(R.string.dictation_model_download_note), muted = true, size = 14,
                                            lines = 2, mod = Modifier.weight(1f))
                                        // A source the address checks refuse is not downloaded from.
                                        Action(stringResource(R.string.dictation_model_download)) {
                                            if (modelSourceProblem == null) downloadModel()
                                        }
                                    }
                                }
                                // The same question the list's Delete asks, over the same dialog.
                                if (modelFiles) {
                                    Rule()
                                    Entry(stringResource(R.string.dictation_model_delete), action = { askingDelete = LocalModel.Fluid })
                                }
                            }
                            if (fluidRows || modelState.active || modelState is FluidModelState.Failed) Rule()
                            Toggle(stringResource(R.string.dictation_model_wifi_only), stringResource(R.string.dictation_model_wifi_only_detail),
                                modelWifiOnly) { speech.modelWifiOnly = it }
                            if (fluidRows) {
                            Rule()
                            // Model source: the manifest's address, checked as it is typed (the server's rules), empty
                            // for the default the line below it names.
                            Label(stringResource(R.string.dictation_model_source), muted = true, size = 14,
                                mod = Modifier.padding(horizontal = 16.dp).padding(top = 12.dp))
                            val ink = hexColor(R.color.ink)
                            BasicTextField(value = modelSourceDraft, onValueChange = {
                                modelSourceDraft = it; speech.modelSource = it
                            }, singleLine = true,
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 6.dp),
                                textStyle = TextStyle(color = ink, fontFamily = inter, fontSize = 16.sp),
                                cursorBrush = SolidColor(ink), decorationBox = { field ->
                                    Box { if (modelSourceDraft.isEmpty()) Label(stringResource(R.string.dictation_model_source_hint), muted = true); field() }
                                })
                            when {
                                modelSourceProblem != null -> Label(stringResource(when (modelSourceProblem) {
                                    NetworkAsr.UrlProblem.NotPrivate -> R.string.network_server_private
                                    else -> R.string.network_server_scheme
                                }), size = 13, muted = true, lines = Int.MAX_VALUE,
                                    mod = Modifier.padding(horizontal = 16.dp).padding(bottom = 12.dp))
                                modelSourceDraft.isBlank() -> Label(stringResource(R.string.dictation_model_source_default,
                                    FluidModelManifest.host(FluidModelManifest.DEFAULT_URL) ?: ""),
                                    size = 13, muted = true,
                                    mod = Modifier.padding(horizontal = 16.dp).padding(bottom = 12.dp))
                            }
                            }
                        }
                    }
                    Page.Keyboard -> PagePart {
                        Card {
                            Entry(stringResource(R.string.settings_keyboard_layout),
                                if (selectedLayout == null) stringResource(R.string.settings_layout_follows, automatic.label) else null,
                                selectedLayout?.label ?: stringResource(R.string.settings_automatic), { open(Page.Layout) })
                            // Labs › Keyboard › Hold space: the language list, the trackpad, or a dictation while the bar
                            // is held (push to talk, this Hex's Space hold). Our swipe stays its own switch below.
                            Rule(); Entry(stringResource(R.string.hold_space), stringResource(R.string.settings_space_hold_detail),
                                value = stringResource(holdSpace.label), action = { open(Page.Holds) })
                            // The note names what the swipe does as the switch stands now, not what it did before.
                            Rule(); Toggle(stringResource(R.string.settings_space_swipe),
                                stringResource(if (spaceSwipe) R.string.settings_space_swipe_on else R.string.settings_space_swipe_off),
                                spaceSwipe) { typing.spaceSwipeLanguage = it }
                            Rule(); Entry(stringResource(R.string.settings_emoji_key), note = stringResource(R.string.settings_emoji_key_detail),
                                value = stringResource(emojiPlace.label), action = { open(Page.EmojiPlace) })
                            Rule(); Toggle(stringResource(R.string.settings_russian_layout), stringResource(R.string.settings_russian_layout_detail),
                                russianLayout) { typing.russianLayout = it }
                            // Each app keeps the language last typed in it; off, every field starts on the
                            // one the keyboard was left in.
                            Rule(); Toggle(stringResource(R.string.settings_remember_language),
                                stringResource(R.string.settings_remember_language_detail),
                                rememberLanguage) { typing.rememberAppLanguage = it }
                            if (rememberLanguage) {
                                Rule(); Entry(stringResource(R.string.settings_forget_languages),
                                    stringResource(R.string.settings_forget_languages_detail),
                                    action = { forgettingLanguages = true })
                            }
                            Rule(); Toggle(stringResource(R.string.settings_auto_capitalisation), stringResource(R.string.settings_auto_capitalisation_detail),
                                autoCapitalize) { typing.autoCapitalize = it }
                            Rule(); Toggle(stringResource(R.string.settings_word_suggestions), stringResource(R.string.settings_word_suggestions_detail), wordSuggestions) { typing.wordSuggestions = it }
                            Rule(); Toggle(stringResource(R.string.settings_autocorrect), stringResource(R.string.settings_autocorrect_detail), autocorrect) { typing.autocorrect = it }
                            // Shown under Autocorrect while it is on, as on iPhone (it was alone on an Experiments page, on by default).
                            if (autocorrect) { Rule(); Toggle(stringResource(R.string.settings_spatial), stringResource(R.string.settings_spatial_detail), spatial) { typing.spatial = it } }
                            Rule(); Toggle(stringResource(R.string.settings_swipe), stringResource(R.string.settings_swipe_detail), swipe) { typing.swipe = it }
                            Rule(); Toggle(stringResource(R.string.settings_swear_words), stringResource(R.string.settings_swear_words_detail), swearWords) { typing.suggestSwearWords = it }
                            // The words the keyboard keeps and suggests are Android's own personal dictionary —
                            // Hex's own screen reads and writes it, with the system's for where Android refuses.
                            Rule(); Entry(stringResource(R.string.settings_personal_dictionary), stringResource(R.string.settings_personal_dictionary_detail),
                                action = { open(Page.Dictionary) })
                            Rule(); Toggle(stringResource(R.string.settings_popups), stringResource(R.string.settings_popups_detail), popups) { typing.popups = it }
                            // The translator's language models: what is on the phone, each deletable, and the
                            // Wi-Fi-only switch for their downloads.
                            Rule(); Entry(stringResource(R.string.settings_translate_languages),
                                stringResource(R.string.settings_translate_languages_detail),
                                action = { open(Page.TranslateLanguages) })
                        }
                        // With Labs › Keyboard › Test keyboard on Home, the field is on Home instead.
                        if (!testOnHome) PracticeCard(practice) { practice = it }
                        if (forgettingLanguages) AskDialog(stringResource(R.string.settings_forget_languages_confirm_title),
                            stringResource(R.string.settings_forget_languages_confirm_text),
                            confirm = stringResource(R.string.settings_forget_languages_action),
                            doIt = { AppLanguages(context).clear(); forgettingLanguages = false },
                            dismiss = { forgettingLanguages = false })
                    }
                    // Settings › Оформление: how the keys look, sound and feel, and the shape they take — every
                    // change tries itself in the practice field below.
                    Page.Appearance -> PagePart {
                        Card {
                            Entry(stringResource(R.string.theme), note = stringResource(R.string.theme_note),
                                value = stringResource(theme.label), action = { open(Page.Themes) })
                            // The background stands apart from the theme: a colour or a picture of one's
                            // own under any theme's keys.
                            Rule(); Entry(stringResource(R.string.background), value = stringResource(background.label),
                                action = { open(Page.Background) })
                            Rule(); Entry(stringResource(R.string.key_colors),
                                // While a whole-board theme is chosen, a Key colors choice replaces its keys —
                                // said so it isn't read as the theme's own colours showing.
                                note = if (theme != KeyboardTheme.System && keyColor != KeyColor.Automatic)
                                    stringResource(R.string.key_colors_replace) else null,
                                value = stringResource(keyColor.label), action = { open(Page.KeyColors) })
                            Rule(); Toggle(stringResource(R.string.key_borders), stringResource(R.string.key_borders_detail),
                                keyBorders) { typing.keyBorders = it }
                            Rule(); SlideRow(stringResource(R.string.key_corner), keyCorner, KeyLooks.CORNER_MIN..KeyLooks.CORNER_MAX, null) {
                                typing.keyCorner = it }
                            // The letters and everything that follows them — the symbols on ?123 and =\<, the
                            // service keys' words, the corner hints — have their size, the digits above the
                            // letters and on the phone and PIN pads their own; an older install's letter size
                            // stands in for both until the digits are given theirs.
                            Rule(); SlideRow(stringResource(R.string.letter_size), letterSize,
                                KeyLooks.LETTER_MIN..KeyLooks.LETTER_MAX, "%", stringResource(R.string.letter_size_detail)) { typing.letterSize = it }
                            Rule(); SlideRow(stringResource(R.string.digit_size), digitSize,
                                KeyLooks.LETTER_MIN..KeyLooks.LETTER_MAX, "%", stringResource(R.string.digit_size_detail)) { typing.digitSize = it }
                            Rule(); Toggle(stringResource(R.string.key_hints), stringResource(R.string.key_hints_detail),
                                keyHints) { typing.keyHints = it }
                        }
                        // The key constructor stands apart: the shape and colour of the keys themselves.
                        Card {
                            Entry(stringResource(R.string.key_forge), stringResource(R.string.key_forge_detail),
                                action = { open(Page.KeyForge) })
                        }
                        // Own hold symbols stands apart: what a held key offers, not how it looks.
                        Card {
                            Entry(stringResource(R.string.own_holds), stringResource(R.string.own_holds_detail),
                                action = { open(Page.OwnHolds) })
                        }
                        Card {
                            // The switches alone: the click's own level, set and vibrate-mode rule, and the taps'
                            // strength, are Labs › Keyboard › Key click volume and Keypress vibration strength's rows.
                            Toggle(stringResource(R.string.key_sound), stringResource(R.string.key_sound_detail),
                                keySound) { typing.keySound = it }
                            Rule(); Toggle(stringResource(R.string.settings_haptics), stringResource(R.string.settings_haptics_detail),
                                haptics) { typing.haptics = it }
                        }
                        Card {
                            Toggle(stringResource(R.string.number_row), stringResource(R.string.number_row_detail),
                                numberRow) { typing.numberRow = it }
                            Rule(); Entry(stringResource(R.string.one_handed), stringResource(R.string.one_handed_detail),
                                value = stringResource(oneHand.label), action = { open(Page.OneHand) })
                            // With Labs › Keyboard › Custom height on, the slider moves its percent instead of the step's.
                            Rule(); SlideRow(stringResource(R.string.settings_keyboard_height), customHeight ?: height.percent,
                                KeyboardHeight.MIN..KeyboardHeight.MAX, "%") {
                                typing.height = KeyboardHeight.of(it)
                                if (customHeight != null) typing.customHeightPercent = it
                            }
                        }
                        Card {
                            Entry(stringResource(R.string.settings_top_row), note = stringResource(R.string.settings_top_row_detail),
                                action = { open(Page.TopRow) })
                        }
                        // With Labs › Keyboard › Test keyboard on Home, the field is on Home instead.
                        if (!testOnHome) PracticeCard(practice) { practice = it }
                    }
                    Page.Privacy -> PagePart {
                        // A statement, not rows that look tappable.
                        // The promise is never cut short: it wraps, with the lock beside its first line.
                        Row(verticalAlignment = Alignment.Top) {
                            Image(painterResource(R.drawable.ic_lock), null, Modifier.padding(top = 3.dp).size(15.dp), colorFilter = ColorFilter.tint(hexColor(R.color.ink)))
                            Spacer(Modifier.width(8.dp)); Label(stringResource(R.string.settings_privacy_line), weight = FontWeight.Medium, lines = Int.MAX_VALUE)
                        }
                        Label(stringResource(R.string.settings_privacy_detail), muted = true, size = 14, lines = Int.MAX_VALUE)
                        Label(stringResource(R.string.settings_privacy_history), muted = true, size = 14, lines = Int.MAX_VALUE)
                        // The Network server setting is the one thing that carries dictations off the phone: its
                        // line stands beside the promise while it is on, and the promise holds without it.
                        if (networkServer) Label(stringResource(R.string.settings_privacy_network), muted = true, size = 14, lines = Int.MAX_VALUE)
                        // What each lab keeps, one row per lab under its own name: rows with no arrow, so they read as a
                        // list, not as links. The policy, one tap below, keeps the long form.
                        Label(stringResource(R.string.settings_privacy_labs), muted = true, size = 14, lines = Int.MAX_VALUE)
                        Card {
                            listOf(R.string.learn_fixes to R.string.settings_privacy_lab_fixes,
                                R.string.adaptive_touch to R.string.settings_privacy_lab_touch,
                                R.string.fast_taps to R.string.settings_privacy_lab_fast_taps,
                                R.string.clipboard_history to R.string.settings_privacy_lab_clipboard,
                                R.string.imported_words to R.string.settings_privacy_lab_words,
                                R.string.learn_words to R.string.settings_privacy_lab_learned).forEachIndexed { i, (name, keeps) ->
                                if (i != 0) Rule()
                                Entry(stringResource(name), stringResource(keeps))
                            }
                        }
                        Label(stringResource(R.string.settings_privacy_speech_requests), muted = true, size = 14, lines = Int.MAX_VALUE)
                        Label(stringResource(R.string.settings_privacy_speech_recognizer), muted = true, size = 14, lines = Int.MAX_VALUE)
                        Label(stringResource(R.string.settings_privacy_feedback), muted = true, size = 14, lines = Int.MAX_VALUE)
                        // The look for a new original Hex, off by default: it reads GitHub's own page for the
                        // latest release of anomalyco/hex once a day and says when it names a newer base than
                        // this build carries — nothing else, and nothing about the person.
                        val upstreamNote = when (val looked = upstreamState) {
                            UpstreamWatcher.State.Checking -> stringResource(R.string.upstream_checking)
                            UpstreamWatcher.State.Current -> stringResource(R.string.upstream_current, BuildConfig.UPSTREAM_VERSION)
                            is UpstreamWatcher.State.Available -> stringResource(R.string.upstream_available, looked.tag)
                            UpstreamWatcher.State.Failed -> stringResource(R.string.upstream_check_failed)
                            UpstreamWatcher.State.Idle -> stringResource(R.string.upstream_base, BuildConfig.UPSTREAM_VERSION)
                        }
                        Card {
                            Toggle(stringResource(R.string.upstream_check), stringResource(R.string.upstream_check_detail),
                                upstreamOn) {
                                upstreamOn = it
                                if (it && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                                    context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
                                    askUpstreamNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
                                UpstreamWatcher.setEnabled(context, it)
                            }
                            Rule(); Entry(stringResource(R.string.upstream_check_now), note = upstreamNote,
                                action = { UpstreamWatcher.checkNow(context) })
                        }
                        // Hex Preview's update check; Play builds have none.
                        stringResource(R.string.settings_privacy_updates).takeIf { it.isNotEmpty() }?.let {
                            Label(it, muted = true, size = 14, lines = Int.MAX_VALUE)
                        }
                        Card {
                            Entry(stringResource(R.string.settings_privacy_policy), action = { open(Page.Policy) })
                            Rule(); Entry(stringResource(R.string.settings_licences), action = { open(Page.Licences) })
                            // Every library the app is built with, as the oss-licenses-plugin lists them at build time.
                            Rule(); Entry(stringResource(R.string.settings_oss_licences), action = {
                                OssLicensesMenuActivity.setActivityTitle(context.getString(R.string.settings_oss_licences))
                                context.startActivity(Intent(context, OssLicensesMenuActivity::class.java))
                            })
                        }
                    }
                    Page.Report -> ReportProblemPage()
                    Page.Diagnostics -> if (BuildConfig.DIAGNOSTICS) DiagnosticsPage()
                    Page.Replacements -> WordReplacementsPage(speech, words, revision)
                    Page.WordsFile -> WordsFilePage(speech, words, revision)
                    Page.Labs -> PagePart {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Label(stringResource(R.string.labs_dictation), muted = true, size = 14,
                                mod = Modifier.padding(start = 16.dp))
                            Card {
                                // Labs › Faster English dictation: English dictations take Parakeet (upstream Hex's model),
                                // whichever model is chosen for the rest; its file is downloaded as every model is, from
                                // the bundled manifest, and deleted as they are. Its line says the size; off by default.
                                val englishModel = LocalModel.Parakeet
                                Toggle(stringResource(R.string.fast_english), stringResource(R.string.fast_english_detail, parakeetMb),
                                    fastEnglish, noteLines = Int.MAX_VALUE) {
                                    speech.fastEnglish = it
                                    // Off is the person's choice: Labs › Pick the English model for this phone never turns it
                                    // on again.
                                    speech.fastEnglishOffByHand = ModelChoice.offByHandWhenFasterEnglishTurned(it, speech.fastEnglishOffByHand)
                                    // Off stops a download under way and drops its partial file; a finished one stays
                                    // until Delete download.
                                    if (!it && parakeet?.present != true) FluidModelDownload.cancel(context)
                                }
                                if (fastEnglish) {
                                    Rule()
                                    // The download starts on this tap, with its size on the row, or by itself when Labs › Pick the
                                    // English model for this phone chose it. Like the first model's, it waits for Wi-Fi on a
                                    // network that charges for data, unless the person taps Use mobile data.
                                    when {
                                        FluidModelDownload.target == englishModel.dir && modelState is FluidModelState.Downloading ->
                                            Label(stringResource(R.string.fast_english_loading, parakeetMb, percent(modelState)),
                                                muted = true, size = 14, lines = 2, mod = Modifier.padding(horizontal = 16.dp, vertical = 12.dp))
                                        FluidModelDownload.target == englishModel.dir && modelState is FluidModelState.WaitingForWifi ->
                                            Entry(stringResource(R.string.fast_english_waiting_wifi, parakeetMb),
                                                value = stringResource(R.string.model_use_mobile_data), titleLines = 2,
                                                action = { FluidModelDownload.start(context, allowMetered = true, model = ParakeetModel.DIR) })
                                        FluidModelDownload.target == englishModel.dir && modelState is FluidModelState.Failed ->
                                            Entry(stringResource(when ((modelState as FluidModelState.Failed).failure) {
                                                FluidModelFailure.Connection -> R.string.fast_english_no_connection
                                                FluidModelFailure.Space -> R.string.fast_english_no_space
                                                else -> R.string.fast_english_stopped
                                            }), value = stringResource(R.string.model_try_again),
                                                action = { FluidModelDownload.start(context, model = ParakeetModel.DIR) })
                                        parakeet?.present == true -> Entry(stringResource(R.string.fast_english_ready, parakeetMb),
                                            value = stringResource(R.string.fast_english_delete),
                                            action = {
                                                // The same as the model list's Delete, without its question: a file of 135 MB the
                                                // lab itself put there. Off for good, as the switch above would have it.
                                                ModelDeletion.delete(app = context, model = englishModel)
                                            })
                                        else -> Entry(stringResource(R.string.fast_english_download, parakeetMb), value = "",
                                            action = { FluidModelDownload.start(context, model = ParakeetModel.DIR) })
                                    }
                                }
                                Rule()
                                // Labs › Pick the English model for this phone: off, nothing is measured or kept, and turning it
                                // off deletes its numbers. A setting or download it already made stays, as an ordinary one.
                                // On is a new request: an earlier by-hand off of faster English dictation no longer holds it.
                                Toggle(stringResource(R.string.pick_model), stringResource(R.string.pick_model_detail, parakeetMb),
                                    pickModel, noteLines = Int.MAX_VALUE) {
                                    speech.fastEnglishOffByHand = ModelChoice.offByHandWhenLabTurned(it, speech.fastEnglishOffByHand)
                                    speech.pickModel = it
                                    if (!it) ModelChoiceStore(context).clear()
                                }
                                Rule()
                                // Labs › Automatic listens for the language: off, Automatic dictates in one language, as before.
                                Toggle(stringResource(R.string.listen_for_language), stringResource(R.string.listen_for_language_detail),
                                    listenForLanguage, noteLines = Int.MAX_VALUE) { speech.listenForLanguage = it }
                                Rule()
                                // Labs › Learn from my fixes: off, the keyboard tracks nothing, applies nothing and
                                // offers no hints; on, the learned word pairs are listed with a switch each.
                                Toggle(stringResource(R.string.learn_fixes), stringResource(R.string.learn_fixes_detail),
                                    learnFixes) {
                                    speech.learnFixes = it
                                    if (!it) forgetting = false
                                }
                                if (learnFixes) {
                                    if (learnedFixes.isEmpty()) {
                                        Rule()
                                        Label(stringResource(R.string.learn_fixes_empty), muted = true, size = 13,
                                            lines = Int.MAX_VALUE, mod = Modifier.padding(horizontal = 16.dp, vertical = 12.dp))
                                    } else {
                                        learnedFixes.forEach { fix ->
                                            Rule()
                                            Toggle(fix.heard + " → " + fix.meant,
                                                stringResource(R.string.learn_fixes_count, fix.count),
                                                fix.id !in disabledFixes) { on -> fixStore.disable(fix.id, !on) }
                                        }
                                    }
                                }
                                if (learnFixes || storedFixes) {
                                    Rule()
                                    if (forgetting) {
                                        Row(Modifier.fillMaxWidth().heightIn(min = 52.dp)
                                            .padding(start = 16.dp, end = 4.dp),
                                            verticalAlignment = Alignment.CenterVertically) {
                                            Label(stringResource(R.string.learn_fixes_delete_confirm), size = 14,
                                                lines = 2, mod = Modifier.weight(1f))
                                            Action(stringResource(R.string.learn_fixes_cancel)) { forgetting = false }
                                            Action(stringResource(R.string.learn_fixes_delete_action)) {
                                                fixStore.clear(); AdaptiveTouchStore.clear(context); typing.forgetFastTapsGain()
                                                forgetting = false
                                            }
                                        }
                                    } else {
                                        Entry(stringResource(R.string.learn_fixes_delete), action = { forgetting = true })
                                    }
                                }
                                Rule()
                                // Labs › Words in the field: off, the keyboard reads nothing from the field for hints.
                                Toggle(stringResource(R.string.field_words), stringResource(R.string.field_words_detail),
                                    fieldWords, noteLines = Int.MAX_VALUE) { speech.fieldWords = it }
                                Rule()
                                Toggle(stringResource(R.string.quick_dictation), stringResource(R.string.quick_dictation_detail),
                                    quickDictation) {
                                    QuickDictation.setEnabled(context, it); quickDictation = it
                                }
                                Rule()
                                Toggle(stringResource(R.string.speech_recognizer), stringResource(R.string.speech_recognizer_detail),
                                    speechRecognizer, noteLines = Int.MAX_VALUE) {
                                    SpeechRecognizerLab.setEnabled(context, it); speechRecognizer = it
                                }
                                Rule()
                                // Labs › Dictation sounds: off, dictation is silent and no sound is loaded.
                                DictationSoundRows(dictationSounds, dictationSoundSet, { speech.dictationSounds = it }) { open(Page.Sounds) }
                            }
                            Label(stringResource(R.string.labs_output), muted = true, size = 14,
                                mod = Modifier.padding(start = 16.dp))
                            Card {
                                Toggle(stringResource(R.string.signature), stringResource(R.string.signature_detail),
                                    signature) { speech.signature = it }
                                if (signature) {
                                    Rule()
                                    val ink = hexColor(R.color.ink)
                                    val problem = Signature.textProblem(signatureDraft)
                                    Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                                        verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        BasicTextField(value = signatureDraft, onValueChange = {
                                            signatureDraft = it
                                            // An invalid draft never replaces the saved line.
                                            if (Signature.textProblem(it) == null) speech.signatureText = it.trim()
                                        }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                                            textStyle = TextStyle(color = ink, fontFamily = inter, fontSize = 16.sp),
                                            cursorBrush = SolidColor(ink), decorationBox = { field ->
                                                Box { if (signatureDraft.isEmpty()) Label(stringResource(R.string.signature_default), muted = true); field() }
                                            })
                                        if (problem != null) Label(stringResource(when (problem) {
                                            Signature.Problem.Line -> R.string.signature_one_line
                                            Signature.Problem.Length -> R.string.signature_too_long
                                        }), size = 13, muted = true)
                                    }
                                    Rule()
                                    Toggle(stringResource(R.string.signature_same_line), null,
                                        signatureSameLine) { speech.signatureSameLine = it }
                                }
                            }
                            Label(stringResource(R.string.labs_keyboard), muted = true, size = 14,
                                mod = Modifier.padding(start = 16.dp))
                            Card {
                                HardwareKeyboardRows(typing, revision) { open(Page.HardwareShortcuts) }
                                Rule()
                                Toggle(stringResource(R.string.letter_symbols), stringResource(R.string.letter_symbols_detail),
                                    letterSymbols) { typing.letterSymbols = it }
                                Rule()
                                Toggle(stringResource(R.string.local_currency), stringResource(R.string.local_currency_detail),
                                    localCurrency) { typing.localCurrency = it }
                                Rule()
                                Toggle(stringResource(R.string.emoji_suggestions), stringResource(R.string.emoji_suggestions_detail),
                                    emojiSuggestions) { typing.emojiSuggestions = it }
                                Rule()
                                // Labs › Keyboard › Emoji search: off, the emoji panel has no search bar.
                                Toggle(stringResource(R.string.emoji_search), stringResource(R.string.emoji_search_detail),
                                    emojiSearch) { typing.emojiSearch = it }
                                Rule()
                                // Labs › Keyboard › Emoji favourites: off, the panel is the picker's alone and no pins are read.
                                Toggle(stringResource(R.string.emoji_favourites), stringResource(R.string.emoji_favourites_detail),
                                    emojiFavourites, noteLines = Int.MAX_VALUE) { typing.emojiFavourites = it }
                                Rule()
                                // Labs › Keyboard › Keyboard tools between words: off, the strip is as before. With the suggestions
                                // on their own line (Top row) the tools always have their line, so the lab has nothing left to do.
                                Toggle(stringResource(R.string.tools_between_words),
                                    stringResource(if (ownLine) R.string.tools_between_words_own_line else R.string.tools_between_words_detail),
                                    toolsBetweenWords, enabled = !ownLine, noteLines = Int.MAX_VALUE) { typing.toolsBetweenWords = it }
                                Rule()
                                Toggle(stringResource(R.string.smart_quotes), stringResource(R.string.smart_quotes_detail),
                                    smartQuotes) { typing.smartQuotes = it }
                                Rule()
                                Toggle(stringResource(R.string.swipe_delete_letters), stringResource(R.string.swipe_delete_letters_detail),
                                    swipeDeleteLetters) { typing.swipeDeleteLetters = it }
                                Rule()
                                DeleteWordsRows(typing, revision)
                                Rule()
                                // Labs › Keyboard › Hold delay: Default is today's timing, so it is the lab off.
                                Entry(stringResource(R.string.hold_delay), stringResource(R.string.hold_delay_detail),
                                    value = if (holdDelay == HoldDelay.Custom) stringResource(R.string.hold_delay_millis, typing.holdKeysMillis)
                                        else stringResource(holdDelay.label), action = { open(Page.HoldDelays) })
                                Rule()
                                ImportedWordsRows(typing, revision)
                                Rule()
                                Toggle(stringResource(R.string.marks_take_fix_space), stringResource(R.string.marks_take_fix_space_detail),
                                    marksTakeFixSpace) { typing.marksTakeFixSpace = it }
                                Rule()
                                Toggle(stringResource(R.string.marks_keep_space), stringResource(R.string.marks_keep_space_detail),
                                    marksKeepSpace) { typing.marksKeepSpace = it }
                                Rule()
                                Toggle(stringResource(R.string.hold_click), stringResource(R.string.hold_click_detail),
                                    holdClick) { typing.holdClick = it }
                                Rule()
                                Toggle(stringResource(R.string.slide_ticks), stringResource(R.string.slide_ticks_detail),
                                    slideTicks) { typing.slideTicks = it }
                                Rule()
                                Toggle(stringResource(R.string.closing_quote_takes_space), stringResource(R.string.closing_quote_takes_space_detail),
                                    closingQuoteTakesSpace) { typing.closingQuoteTakesSpace = it }
                                Rule()
                                Toggle(stringResource(R.string.swiftkey_layout), stringResource(R.string.swiftkey_layout_detail),
                                    swiftKeyLayout) { typing.swiftKeyLayout = it }
                                Rule()
                                Toggle(stringResource(R.string.compact_german), stringResource(R.string.compact_german_detail),
                                    compactGerman) { typing.compactGerman = it }
                                Rule()
                                Toggle(stringResource(R.string.hungarian_qwerty), stringResource(R.string.hungarian_qwerty_detail),
                                    hungarianQwerty) { typing.hungarianQwerty = it }
                                // Labs › Keyboard › Arabic layout: off, العربية is not listed in Keyboard › Keyboard layout,
                                // and a layout chosen before is kept until the lab is on again.
                                Toggle(stringResource(R.string.arabic_layout), stringResource(R.string.arabic_layout_detail),
                                    arabicLayout, noteLines = Int.MAX_VALUE) { typing.arabicLayout = it }
                                Rule()
                                // Labs › Keyboard › Korean layout (#4252): off, 한국어 is not listed in Keyboard › Keyboard
                                // layout, and a layout chosen before is kept until the lab is on again.
                                Toggle(stringResource(R.string.korean_layout), stringResource(R.string.korean_layout_detail),
                                    koreanLayout, noteLines = Int.MAX_VALUE) { typing.koreanLayout = it }
                                Rule()
                                Toggle(stringResource(R.string.learn_words), stringResource(R.string.learn_words_detail),
                                    learnWords) { typing.learnWords = it }
                                Rule()
                                // Labs › Keyboard › Looser fast taps: off, every tap is read with the same spread, nothing is tuned,
                                // and what it tuned is forgotten.
                                Toggle(stringResource(R.string.fast_taps), stringResource(R.string.fast_taps_detail),
                                    fastTaps, noteLines = Int.MAX_VALUE) { typing.fastTaps = it; if (!it) typing.forgetFastTapsGain() }
                                Rule()
                                Toggle(stringResource(R.string.letter_spaces), stringResource(R.string.letter_spaces_detail),
                                    letterSpaces) { typing.letterSpaces = it }
                                Rule()
                                Toggle(stringResource(R.string.shifted_words), stringResource(R.string.shifted_words_detail),
                                    shiftedWords) { typing.shiftedWords = it }
                                Rule()
                                // Labs › Keyboard › Adaptive touch: off, the keys read the drawn centres and learn nothing;
                                // what was learned stays on the phone until Reset touch learning or Delete what Hex learned.
                                Toggle(stringResource(R.string.adaptive_touch), stringResource(R.string.adaptive_touch_detail),
                                    adaptiveTouch) { typing.adaptiveTouch = it }
                                touchStatus?.let { (taps, active) ->
                                    Label(if (active) stringResource(R.string.adaptive_touch_active) else stringResource(
                                        R.string.adaptive_touch_learning, minOf(taps, AdaptiveTouchModel.ACTIVE_TAPS), AdaptiveTouchModel.ACTIVE_TAPS),
                                        muted = true, size = 13, mod = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp))
                                }
                                if (adaptiveTouch || touchStored) {
                                    Rule()
                                    if (resettingTouch) {
                                        Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).padding(start = 16.dp, end = 4.dp),
                                            verticalAlignment = Alignment.CenterVertically) {
                                            Label(stringResource(R.string.adaptive_touch_reset_confirm), size = 14, lines = 2,
                                                mod = Modifier.weight(1f))
                                            Action(stringResource(R.string.learn_fixes_cancel)) { resettingTouch = false }
                                            Action(stringResource(R.string.adaptive_touch_reset_action)) {
                                                AdaptiveTouchStore.clear(context); resettingTouch = false
                                            }
                                        }
                                    } else {
                                        Entry(stringResource(R.string.adaptive_touch_reset), action = { resettingTouch = true })
                                    }
                                }
                                Rule()
                                // Labs › Keyboard › Clipboard history: off deletes every kept text at once, as its line says.
                                Toggle(stringResource(R.string.clipboard_history), stringResource(R.string.clipboard_history_detail),
                                    clipboardHistory) {
                                    typing.clipboardHistory = it
                                    if (it) ClipboardHistory.begin(context) else ClipboardHistory.deleteAll(context)
                                }
                                Rule()
                                // Labs › Keyboard › Offer what I just copied: reads only what Clipboard history keeps.
                                Toggle(stringResource(R.string.offer_copied), stringResource(R.string.offer_copied_detail),
                                    offerCopied, noteLines = Int.MAX_VALUE) { typing.offerCopied = it }
                                Rule()
                                // Labs › Keyboard › Clipboard keys: off, the strip is as before; it never turns Clipboard history on.
                                Toggle(stringResource(R.string.clipboard_keys), stringResource(R.string.clipboard_keys_detail),
                                    clipboardKeys, noteLines = Int.MAX_VALUE) { typing.clipboardKeys = it }
                                Rule()
                                Toggle(stringResource(R.string.password_manager_suggestions),
                                    stringResource(R.string.password_manager_suggestions_detail),
                                    passwordManager) { typing.passwordManagerSuggestions = it }
                                Rule()
                                Toggle(stringResource(R.string.voice_only_mode), stringResource(R.string.voice_only_detail),
                                    voiceOnly, noteLines = Int.MAX_VALUE) {
                                    typing.voiceOnly = it; VoiceOnly.setEnabledFromSettings(context, it)
                                }
                                Rule()
                                Toggle(stringResource(R.string.speech_requests), stringResource(R.string.speech_requests_detail),
                                    speechRequests, noteLines = Int.MAX_VALUE) {
                                    SpeechRequests.setEnabled(context, it); speechRequests = it
                                }
                                Rule()
                                // Labs › Keyboard › Voice bar from the Hex menu: off, the Hex menu has no Voice only.
                                Toggle(stringResource(R.string.voice_bar_from_menu), stringResource(R.string.voice_bar_from_menu_detail),
                                    voiceBarFromMenu) { typing.voiceBarFromMenu = it }
                                Rule()
                                // Labs › Keyboard › Open as the voice bar: needs Voice bar from the Hex menu; off, the keys show as before.
                                Toggle(stringResource(R.string.voice_bar_first), stringResource(R.string.voice_bar_first_detail),
                                    voiceBarFirst, noteLines = Int.MAX_VALUE) { typing.voiceBarFirst = it }
                                Rule()
                                // Labs › Keyboard › Split keyboard when unfolded: off, the keys stay joined on every screen.
                                Toggle(stringResource(R.string.split_unfolded), stringResource(R.string.split_unfolded_detail),
                                    splitUnfolded) { typing.splitUnfolded = it }
                                Rule()
                                // Labs › Keyboard › Volume in the Hex menu: off, the Hex menu has no Volume row.
                                Toggle(stringResource(R.string.volume_in_menu), stringResource(R.string.volume_in_menu_detail),
                                    volumeInMenu) { typing.volumeInMenu = it }
                                Rule()
                                // Labs › Keyboard › Recent languages first: off, the Language page keeps its fixed order.
                                Toggle(stringResource(R.string.recent_languages_first),
                                    stringResource(R.string.recent_languages_first_detail),
                                    recentLanguagesFirst) { typing.recentLanguagesFirst = it }
                                Rule()
                                // Labs › Keyboard › Key click volume: upstream Hex's row, with our click's set and its
                                // vibrate-mode rule inside — one place for everything about the click's level.
                                KeyClickRows(typing, revision, keySound) { open(Page.SoundSet) }
                                Rule()
                                // Labs › Keyboard › Keypress vibration strength: upstream Hex's row, our Haptics strength inside.
                                KeyVibrationRows(typing, revision)
                                CustomHeightRows(typing, revision)
                                Rule()
                                // Labs › Keyboard › Key colors: iPhone Hex's key themes, the keys only. Off, the keys are
                                // Automatic's whatever Color says; the choice is kept for the next time it is on.
                                Toggle(stringResource(R.string.test_keyboard_on_home), stringResource(R.string.test_keyboard_on_home_detail),
                                    testOnHome) { typing.testKeyboardOnHome = it }
                            }
                            // Hex Preview and debug builds only.
                            if (BuildConfig.DIAGNOSTICS) {
                                Label(stringResource(R.string.labs_troubleshooting), muted = true, size = 14,
                                    mod = Modifier.padding(start = 16.dp))
                                Card {
                                    Entry(stringResource(R.string.diagnostics), stringResource(R.string.diagnostics_detail),
                                        action = { open(Page.Diagnostics) })
                                }
                            }
                        }
                    }
                    // Settings › Оформление › One-handed: off, or the keys hugging one side of the screen.
                    Page.OneHand -> PagePart { Card {
                        OneHand.entries.forEachIndexed { i, it ->
                            if (i != 0) Rule()
                            Entry(stringResource(it.label), value = if (it == oneHand) "✓" else "",
                                action = { typing.oneHand = it; open(Page.Appearance) })
                        }
                    } }
                    // Settings › Keyboard › Emoji key: where the emoji key shows; Both is what it always was.
                    Page.EmojiPlace -> PagePart { Card {
                        EmojiKeyPlace.entries.forEachIndexed { i, it ->
                            if (i != 0) Rule()
                            Entry(stringResource(it.label), value = if (it == emojiPlace) "✓" else "",
                                action = { typing.emojiKeyPlace = it; open(Page.Keyboard) })
                        }
                    } }
                    // Settings › Оформление › Top row: the strip's buttons, each shown or hidden and moved up
                    // and down, and the row's end. The strip shows the buttons only while it is free.
                    Page.TopRow -> PagePart {
                        Label(stringResource(if (ownLine) R.string.top_row_note_own_line else R.string.top_row_note),
                            muted = true, size = 14, lines = Int.MAX_VALUE)
                        // Keyboard tools (upstream Hex's Labs switch, off by default there) is this row's own switch:
                        // off, no tool button shows and the rows below wait as they are.
                        Card {
                            Toggle(stringResource(R.string.keyboard_tools), stringResource(R.string.keyboard_tools_detail), keyboardTools) {
                                typing.keyboardTools = it
                            }
                            // Suggestions on their own line: the word suggestions take a line above this row's while there
                            // are any (the keyboard's top edge moves for it, nothing below), and the buttons stay in sight
                            // while a word is typed. It is the tools' line that line saves, so with the tools off the
                            // switch waits.
                            Rule()
                            Toggle(stringResource(R.string.top_row_suggestions_own_line), stringResource(R.string.top_row_suggestions_own_line_note),
                                suggestionsOwnLine, enabled = keyboardTools) { typing.suggestionsOwnLine = it }
                        }
                        Card {
                            Toggle(stringResource(R.string.top_row_menu_key), stringResource(R.string.top_row_menu_key_note), topRowMenuKey) {
                                typing.topRowMenuKey = it
                            }
                            // How the button looks, asked only while it is there to look at.
                            if (topRowMenuKey) {
                                Rule(); Entry(stringResource(R.string.top_row_menu_icon), value = if (!topRowMenuLabel) "✓" else "",
                                    action = { typing.topRowMenuLabel = false })
                                Rule(); Entry(stringResource(R.string.top_row_menu_with_label), value = if (topRowMenuLabel) "✓" else "",
                                    action = { typing.topRowMenuLabel = true })
                            }
                        }
                        // Where the buttons sit when the empty place isn't between them to stretch.
                        Card {
                            Entry(stringResource(R.string.top_row_alignment), note = stringResource(R.string.top_row_alignment_detail),
                                value = stringResource(topRowAlign.label))
                            TopRowAlign.entries.forEachIndexed { i, it ->
                                Rule(); Entry(stringResource(it.label), value = if (it == topRowAlign) "✓" else "",
                                    action = { typing.topRowAlign = it })
                            }
                        }
                        Card {
                            TopRowRows(topRowOrder, topRowHidden,
                                show = { tool, on -> typing.topRowHidden = if (on) topRowHidden - tool else topRowHidden + tool },
                                move = { order -> typing.topRowOrder = order })
                        }
                        // The Hex key's own place in the strip. Between the arrows it needs them shown;
                        // hidden, it says where dictation is left.
                        Card {
                            Entry(stringResource(R.string.hex_key_place), note = stringResource(R.string.hex_key_place_detail),
                                value = stringResource(hexKeyPlace.label))
                            HexKeyPlace.entries.forEachIndexed { i, it ->
                                // Between the arrows ← and → asks for the pair itself; it is asked for only
                                // while the arrows are shown, the note saying what would turn them on.
                                val between = it == HexKeyPlace.Between && StripTool.ArrowsSide in topRowHidden
                                Rule(); Entry(stringResource(it.label),
                                    note = if (between) stringResource(R.string.hex_key_place_needs_arrows) else null,
                                    value = if (it == hexKeyPlace) "✓" else "",
                                    action = { if (!between) { typing.hexKeyPlace = it } })
                            }
                            if (hexKeyPlace == HexKeyPlace.Hidden && !spaceDictates)
                                Label(stringResource(R.string.hex_key_place_only_menu), muted = true, size = 13,
                                    mod = Modifier.padding(horizontal = 16.dp).padding(bottom = 12.dp))
                        }
                    }
                    // Settings › Оформление › Theme: the whole board's ready themes, iPhone Hex's key sets on their
                    // own boards. The background stands apart now ([Page.Background]), so every theme returns
                    // to Оформление as the key colours do.
                    Page.Themes -> PagePart {
                        Card {
                            KeyboardTheme.entries.forEachIndexed { i, it ->
                                if (i != 0) Rule()
                                Entry(stringResource(it.label), value = if (it == theme) "✓" else "",
                                    action = { typing.theme = it; open(Page.Appearance) })
                            }
                        }
                    }
                    // Settings › Dictation › Maximum recording length's choices, a whole minute each.
                    Page.DictationLength -> PagePart {
                        Card {
                            SpeechPreferences.LIMIT_MINUTES.forEachIndexed { i, minutes ->
                                if (i != 0) Rule()
                                Entry(pluralStringResource(R.plurals.dictation_limit_minutes, minutes, minutes),
                                    value = if (minutes == dictationLimit) "✓" else "",
                                    action = { speech.dictationLimitMinutes = minutes; open(Page.Dictation) })
                            }
                        }
                    }
                    // Settings › Keyboard › Translation languages: the packs on this phone, each deletable, and
                    // the Wi-Fi-only switch, on by default.
                    Page.TranslateLanguages -> TranslateLanguagesPage(context, revision)
                    // Settings › Keyboard › Личный словарь: Hex's own screen for Android's personal dictionary.
                    Page.Dictionary -> DictionaryPage(context)
                    // Settings › История and its one choice, how long entries stay; a shorter choice is written at once,
                    // and the page reads the file again to drop what it no longer keeps.
                    Page.History -> HistoryPage(context, historyRetention) { open(Page.HistoryRetention) }
                    Page.HistoryRetention -> PagePart { Card {
                        HistoryRetention.entries.forEachIndexed { i, it ->
                            if (i != 0) Rule()
                            Entry(stringResource(it.label), value = if (it == historyRetention) "✓" else "",
                                action = { History.setRetention(context, it); open(Page.History) })
                        }
                    } }
                    // Settings › Dictation › Network server's own page: the protocol, the host and the port.
                    Page.NetworkServer -> NetworkServerPage(speech) { open(Page.Dictation) }
                    // Settings › Оформление › Keyboard background: what sits under the keys whatever the theme —
                    // the theme's own board, one colour of one's own, or this phone's picture under its dim and
                    // blur. Choosing the picture stays here, so it can be picked at once; the others return.
                    Page.Background -> PagePart {
                        Card {
                            KeyboardBackground.entries.forEachIndexed { i, it ->
                                if (i != 0) Rule()
                                Entry(stringResource(it.label), value = if (it == background) "✓" else "",
                                    action = { typing.background = it; if (it != KeyboardBackground.Photo) open(Page.Appearance) })
                            }
                        }
                        // Фон клавиатуры › Цвет: the palette as circles of the colours themselves, the ones
                        // of one's own the phone remembers, and «Свой цвет…» for any colour at all. «По
                        // умолчанию» takes the colour of one's own away — nothing kept, the theme's board.
                        if (background == KeyboardBackground.Color) Card {
                            val ownColors = remember { OwnColors(context) }
                            val recents = remember(revision) { ownColors.kept() }
                            ColorHead(R.string.key_color) {
                                BigSwatch(typing.backgroundColor ?: typing.theme.board ?: context.getColor(R.color.keyboard))
                            }
                            ColorPalette(typing.backgroundColor, recents, ownColors) { color ->
                                typing.backgroundColor = color
                            }
                        }
                        if (background == KeyboardBackground.Photo) Card {
                            // The picture kept last, small: a preview of what the keys sit on, and what became of
                            // the latest pick in the note under the title. The preview is read off the main thread,
                            // and again whenever a new picture arrives.
                            val outcome by KeyboardPhoto.outcome.collectAsState()
                            val preview by produceState<ImageBitmap?>(null, photoRevision) {
                                value = withContext(Dispatchers.IO) { KeyboardPhoto.read(context)?.asImageBitmap() }
                            }
                            val note = when (val last = outcome) {
                                is KeyboardPhoto.Outcome.Failed -> stringResource(R.string.background_photo_failed) +
                                    ": " + stringResource(last.reason.label)
                                is KeyboardPhoto.Outcome.Kept -> stringResource(R.string.background_photo_set)
                                KeyboardPhoto.Outcome.Pending -> stringResource(R.string.background_photo_reading)
                                null -> stringResource(if (photoKept) R.string.background_kept else R.string.background_pick_note)
                            }
                            Row(Modifier.fillMaxWidth().clickable(role = Role.Button) {
                                    pickPhoto.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
                                .heightIn(min = 52.dp).padding(horizontal = 16.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                preview?.let {
                                    Image(it, null, Modifier.size(48.dp).clip(RoundedCornerShape(10.dp)), contentScale = ContentScale.Crop)
                                }
                                RowTitle(stringResource(R.string.background_pick), note)
                                Label("›", muted = true, size = 22)
                            }
                            Rule(); SlideRow(stringResource(R.string.background_dim), photoDim, 0..100, "%") { typing.photoDim = it }
                            Rule(); SlideRow(stringResource(R.string.background_blur), photoBlur, 0..100, "%") { typing.photoBlur = it }
                        }
                    }
                    // Settings › Оформление › Звук нажатия › Звук: the click sets. Each is four sounds of
                    // its own — the letters', space's, delete's and enter's (Пишущая машинка's enter the
                    // bell its carriage returns on) — and choosing one plays its letter click at once. The
                    // page stays open to try them against each other: a tap of the very keys' own road
                    // (KeyHaptics' tap, KeyClicks' own pool — nothing the phone's touch sounds gate) and
                    // the set's letter click, the choice marked ✓ and kept, back alone closing the page.
                    Page.SoundSet -> PagePart { Card {
                        ClickSet.entries.forEachIndexed { i, it ->
                            if (i != 0) Rule()
                            Entry(stringResource(it.label), value = if (it == soundSet) "✓" else "",
                                action = {
                                    typing.clickSet = it
                                    tap(context, typing.hapticLevel, Tap.Press)
                                    KeyClicks.sample(context, it, KeyLooks.volume(soundVolume))
                                })
                        }
                    } }
                    Page.OwnHolds -> OwnHoldsPage(context, revision)
                    Page.KeyForge -> KeyForgePage(context, typing, revision)
                    // Settings › Оформление › Key colors: iPhone Hex's themes, the keys only.
                    Page.KeyColors -> PagePart { Card {
                        KeyColor.entries.forEachIndexed { i, it ->
                            if (i != 0) Rule()
                            Entry(stringResource(it.label), value = if (it == keyColor) "✓" else "", action = { typing.keyColor = it; open(Page.Appearance) })
                        }
                    } }
                    Page.HoldDelays -> HoldDelayPage(typing, revision, holdDelay) { open(Page.Labs) }
                    // Labs › Keyboard › Hold space: what a still hold of the space bar does; the slide and the tap
                    // are the same in every choice (Settings › Keyboard › Space swipe says what the slide does).
                    Page.Holds -> PagePart { Card {
                        HoldSpace.entries.forEachIndexed { i, it ->
                            if (i != 0) Rule()
                            Entry(stringResource(it.label), stringResource(it.detail),
                                value = if (it == holdSpace) "✓" else "", action = { typing.holdSpace = it; open(Page.Labs) })
                        }
                    } }
                    Page.Sounds -> SoundSetPage(dictationSoundSet) { speech.soundSet = it }
                    Page.HardwareShortcuts -> PagePart { HardwareShortcutPage(typing, revision) { open(Page.Labs) } }
                    Page.Styles -> PagePart { Card {
                        Style.entries.forEachIndexed { i, it ->
                            if (i != 0) Rule()
                            Entry(stringResource(it.label), value = if (it == style) "✓" else "", action = { speech.style = it; open(Page.Dictation) })
                        }
                    } }
                    // Settings › Dictation › Микрофон: which microphone listens — the phone's own, Automatic, or a headset's.
                    Page.Microphone -> MicrophonePage(microphone) { speech.microphone = it; open(Page.Dictation) }
                    Page.Language, Page.Layout -> PagePart { Card {
                        val layout = page == Page.Layout
                        // Layouts and dictation languages are separate lists that happen to match today. Русский is
                        // not among the layouts: its keys are the language key's own choice (Russian layout below).
                        val choices: List<Triple<String?, Boolean, () -> Unit>> =
                            if (layout) (listOf(null) + Spoken.available(arabicLayout, koreanLayout).filter { it != Spoken.Russian })
                                .map { Triple(it?.label, it == selectedLayout, { typing.layout = it }) }
                            else (listOf(null) + DictationLanguage.entries).map { Triple(it?.label, it == selectedLanguage, { speech.language = it }) }
                        choices.forEachIndexed { i, (label, chosen, pick) ->
                            if (i != 0) Rule()
                            // Automatic dictates in one language it picks, never the one spoken: its entry says which, now.
                            // With Labs › Automatic listens for the language, Automatic's entry lists the ones it
                            // chooses among.
                            Entry(label ?: stringResource(R.string.settings_automatic),
                                if (label != null) null else if (layout) stringResource(R.string.settings_layout_automatic_detail)
                                else if (automaticChoices.size > 1) languageList
                                else automatic.label + " · " + stringResource(R.string.dictation_language_automatic_detail),
                                if (chosen) "✓" else "", { pick(); open(page.parent) })
                        }
                    } }
                    Page.Policy, Page.Licences, Page.Licence -> PagePart {
                        val asset = when (page) { Page.Policy -> "privacy-policy.txt"; Page.Licences -> "licenses/credits.txt"; else -> "licenses/$licence" }
                        val text = remember(asset) { context.assets.open(asset).bufferedReader().use { it.readText() } }
                        SelectionContainer { Column(verticalArrangement = Arrangement.spacedBy(14.dp)) { Document(text) } }
                        // The credits name these files; each opens here.
                        if (page == Page.Licences) Card {
                            licenceFiles(context).forEachIndexed { i, file ->
                                if (i != 0) Rule()
                                Entry(file, action = { licence = file; open(Page.Licence) })
                            }
                        }
                    }
                    // The translator's «Условия перевода»: Google's translation disclaimer, the same paragraph the
                    // credits carry, in full.
                    Page.TranslateTerms -> PagePart {
                        val terms = remember { TranslationTerms.disclaimer(context) }
                        SelectionContainer { Column(verticalArrangement = Arrangement.spacedBy(14.dp)) { Document(terms) } }
                    }
                }
            }
            // The preview's own field: a pixel of an EditText, transparent, that never holds anything — the
            // one thing showSoftInput needs to raise the keyboard over the page.
            // Every page's AndroidView rebinds it: the field moves to the holder just built, or — should
            // the holder leaving still keep it (an exit animation defers its removal) — a fresh field is
            // made, for a View never sits in two parents at once.
            AndroidView(factory = { preview.rebind(it) }, modifier = Modifier.size(1.dp))
        }
    } }
}

/** One page's content, in a method of its own. Not inline on purpose: written straight into [HexSettings] the pages made it
 * one method of 30,000 code units and 346 registers, and D8 mixed up its registers there — on the phone the composer was
 * null at its end and Settings crashed as it opened, which no JVM test can see. scripts/check-dex.py watches the size. */
@Composable private fun ColumnScope.PagePart(content: @Composable ColumnScope.() -> Unit) = content()

/** The screen itself, apart from the state above it, in a method of its own as [PagePart] is. */
@Composable private fun ScreenPart(content: @Composable () -> Unit) = content()

/** The stored settings the pages show, read in one go whenever a store changes: a remember for each, written straight into
 * [HexSettings], was a third of that method (see [PagePart]). */
private class KeptSettings(speech: SpeechPreferences, typing: TypingPreferences) {
    val selectedLanguage = speech.language
    val height = typing.height
    val holdSpace = typing.holdSpace
    val spaceSwipe = typing.spaceSwipeLanguage
    val keyboardTools = typing.keyboardTools
    val emojiPlace = typing.emojiKeyPlace
    val topRowOrder = typing.topRowOrder
    val topRowHidden = typing.topRowHidden
    val topRowMenuKey = typing.topRowMenuKey
    val topRowAlign = typing.topRowAlign
    val hexKeyPlace = typing.hexKeyPlace
    val topRowMenuLabel = typing.topRowMenuLabel
    val style = speech.style
    val clean = speech.clean
    val translate = speech.translation
    val fastEnglish = speech.fastEnglish
    val pickModel = speech.pickModel
    val listenForLanguage = speech.listenForLanguage
    val lowercase = speech.lowercase
    val endWithPeriod = speech.endWithPeriod
    val formatLists = speech.formatLists
    val spokenPunctuation = speech.spokenPunctuation
    val dictationLimit = speech.dictationLimitMinutes
    val microphone = speech.microphone
    val customVocabulary = speech.customVocabulary
    val networkServer = speech.networkServer
    val networkChoice = speech.networkChoice
    val modelWifiOnly = speech.modelWifiOnly
    val liveTyping = speech.liveTyping
    val signature = speech.signature
    val signatureSameLine = speech.signatureSameLine
    val learnFixes = speech.learnFixes
    val fieldWords = speech.fieldWords
    val emojiSuggestions = typing.emojiSuggestions
    val emojiSearch = typing.emojiSearch
    val emojiFavourites = typing.emojiFavourites
    val toolsBetweenWords = typing.toolsBetweenWords
    val suggestionsOwnLine = typing.suggestionsOwnLine
    val clipboardHistory = typing.clipboardHistory
    val offerCopied = typing.offerCopied
    val clipboardKeys = typing.clipboardKeys
    val smartQuotes = typing.smartQuotes
    val swipeDeleteLetters = typing.swipeDeleteLetters
    val marksTakeFixSpace = typing.marksTakeFixSpace
    val marksKeepSpace = typing.marksKeepSpace
    val holdClick = typing.holdClick
    val slideTicks = typing.slideTicks
    val closingQuoteTakesSpace = typing.closingQuoteTakesSpace
    val swiftKeyLayout = typing.swiftKeyLayout
    val compactGerman = typing.compactGerman
    val hungarianQwerty = typing.hungarianQwerty
    val arabicLayout = typing.arabicLayout
    val koreanLayout = typing.koreanLayout
    val learnWords = typing.learnWords
    val adaptiveTouch = typing.adaptiveTouch
    val fastTaps = typing.fastTaps
    val letterSpaces = typing.letterSpaces
    val shiftedWords = typing.shiftedWords
    val passwordManager = typing.passwordManagerSuggestions
    val voiceOnly = typing.voiceOnly
    val voiceBarFromMenu = typing.voiceBarFromMenu
    val voiceBarFirst = typing.voiceBarFirst
    val splitUnfolded = typing.splitUnfolded
    val volumeInMenu = typing.volumeInMenu
    val recentLanguagesFirst = typing.recentLanguagesFirst
    val theme = typing.theme
    val background = typing.background
    val photoDim = typing.photoDim
    val photoBlur = typing.photoBlur
    val photoRevision = typing.photoRevision
    val keyColor = typing.keyColor
    val keyBorders = typing.keyBorders
    val keyCorner = typing.keyCorner
    val letterSize = typing.letterSize
    val digitSize = typing.digitSize
    val keyHints = typing.keyHints
    val keySound = typing.keySound
    val soundSet = typing.clickSet
    val soundVibrate = typing.soundInVibrate
    val soundVolume = typing.soundVolume
    val oneHand = typing.oneHand
    val dictationSounds = speech.dictationSounds
    val dictationSoundSet = speech.soundSet
    val holdDelay = typing.holdDelay
    val testOnHome = typing.testKeyboardOnHome
    val autoCapitalize = typing.autoCapitalize
    val russianLayout = typing.russianLayout
    val rememberLanguage = typing.rememberAppLanguage
    val autocorrect = typing.autocorrect
    val swearWords = typing.suggestSwearWords
    val wordSuggestions = typing.wordSuggestions
    val spatial = typing.spatial
    val swipe = typing.swipe
    val popups = typing.popups
    val haptics = typing.haptics
    val letterSymbols = typing.letterSymbols
    val numberRow = typing.numberRow
    val localCurrency = typing.localCurrency
}

/** The pages whose header carries the keyboard preview: Оформление and every nested screen the keyboard's
 * look is chosen on. */
private val PREVIEW_PAGES = setOf(Page.Appearance, Page.Themes, Page.KeyColors, Page.KeyForge, Page.Background, Page.TopRow)

/** The hidden field the keyboard preview is raised over, one alive at a time however the pages rebuild
 * its [androidx.compose.ui.viewinterop.AndroidView] holder (each page change builds another). The holder
 * built next takes the same field — but only once the last holder has let it go: its removal can be
 * deferred by an exit transition, and a View cannot be given a parent while it has one (the holder would
 * crash its own addView). Held on to here, so the preview raises and lowers whatever field is showing. */
private class PreviewField(private val context: Context) {
    private var made: EditText? = null

    val field: EditText get() = made ?: make(context).also { made = it }

    /** The field a rebuilt AndroidView is to hold: the one before if it has no parent left, a fresh one
     * if the old one is still held — never one belonging to two holders at once. */
    internal fun rebind(context: Context): EditText {
        val old = made
        if (old != null) {
            // A disappearing-view transition keeps a removed View attached: end it, and only then take
            // the field with a plain removal, which is immediate.
            (old.parent as? android.view.ViewGroup)?.let { holder ->
                holder.endViewTransition(old)
                if (old.parent === holder) holder.removeView(old)
            }
            if (old.parent == null) return old
        }
        return make(context).also { made = it }
    }

    private fun make(context: Context) = EditText(context).apply {
        alpha = 0f
        layoutParams = android.view.ViewGroup.LayoutParams(1, 1)
        isFocusableInTouchMode = true
        contentDescription = context.getString(R.string.preview_keyboard)
    }
}

@Composable internal fun Label(text: String, size: Int = 16, weight: FontWeight = FontWeight.Normal,
                              muted: Boolean = false, inverted: Boolean = false, lines: Int = 1, mod: Modifier = Modifier) {
    BasicText(text, mod, style = TextStyle(fontFamily = inter, fontWeight = weight, fontSize = size.sp,
        lineHeight = (size + 5).sp, color = hexColor(if (inverted) R.color.page else if (muted) R.color.quiet else R.color.ink)),
        maxLines = lines, overflow = TextOverflow.Ellipsis)
}
/** Plain text as paragraphs: hard-wrapped lines joined so they wrap to the screen, and a short first line
 * with no closing punctuation (the policy's section names) set as a heading. */
@Composable private fun Document(text: String) {
    for (block in text.trim().split(Regex("\\n\\s*\\n"))) {
        val lines = block.lines().map { it.trim() }.filter { it.isNotEmpty() }
        if (lines.isEmpty()) continue
        val titled = lines.size > 1 && lines[0].length <= 40 && lines[0].last() !in ".,:;!?)"
        if (titled) Column { Label(lines[0], size = 15, weight = FontWeight.SemiBold); Label(reflow(lines.drop(1)), size = 14, lines = Int.MAX_VALUE) }
        else Label(reflow(lines), size = 14, lines = Int.MAX_VALUE)
    }
}
/** Joins a line to the next unless it ends a sentence or a list entry, or ends with an address. */
private fun reflow(lines: List<String>) = buildString {
    for ((i, line) in lines.withIndex()) {
        append(line)
        if (i == lines.lastIndex) break
        val ends = line.last() in ".:;!?)" || line.substringAfterLast(' ').startsWith("http")
        append(if (ends) "\n" else " ")
    }
}
/** A download's percent for its progress line, 0 when the manifest hasn't said how big it is. */
private fun percent(state: FluidModelState.Downloading): Int =
    if (state.of > 0) ((state.bytes * 100) / state.of).toInt().coerceIn(0, 100) else 0
@Composable internal fun Action(text: String, onClick: () -> Unit) {
    Box(Modifier.heightIn(min = 48.dp).clickable(role = Role.Button, onClick = onClick).padding(horizontal = 12.dp),
        contentAlignment = Alignment.Center) { Label(text, weight = FontWeight.Medium, size = 15) }
}
/** An action in the app's one red: the Delete of a question, the one tap of a dialog that can't be taken back. */
@Composable internal fun DangerAction(text: String, onClick: () -> Unit) {
    Box(Modifier.heightIn(min = 48.dp).clickable(role = Role.Button, onClick = onClick).padding(horizontal = 12.dp),
        contentAlignment = Alignment.Center) {
        BasicText(text, style = TextStyle(fontFamily = inter, fontWeight = FontWeight.Medium, fontSize = 15.sp,
            lineHeight = 20.sp, color = hexColor(R.color.danger)))
    }
}
/** The question before something can't be taken back: its title, what it costs, and the way out. The deed's own
 * button is red ([DangerAction]); Отмена, Back or a tap outside leave everything as it was. */
@Composable internal fun AskDialog(title: String, text: String, confirm: String, doIt: () -> Unit, dismiss: () -> Unit) {
    Dialog(onDismissRequest = dismiss) {
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Label(title, weight = FontWeight.Medium, size = 17, lines = 3)
                Label(text, size = 14, lines = Int.MAX_VALUE)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    Action(stringResource(R.string.words_cancel), onClick = dismiss)
                    DangerAction(confirm, onClick = doIt)
                }
            }
        }
    }
}
@Composable internal fun Card(mod: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(mod.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(hexColor(R.color.sheet)), content = content)
}
@Composable internal fun Rule() {
    Spacer(Modifier.fillMaxWidth().padding(start = 16.dp).height(1.dp).background(hexColor(R.color.rule)))
}
/** A row's name and its note. Titles wrap — "Удержание пробела: диктовка" ellipsized is a name half
 * told — and notes tell as much as fits: three lines whole, and where more waits, two lines and a
 * Подробнее that stands the whole note up (a Свернуть that takes it back down). The link is a tap of
 * its own: it never opens the row or moves its switch. */
@Composable private fun RowScope.RowTitle(title: String, note: String?, noteLines: Int = 3, titleLines: Int = Int.MAX_VALUE) {
    Column(Modifier.weight(1f)) {
        Label(title, weight = FontWeight.Medium, lines = titleLines)
        if (note == null) return@Column
        var overflow by remember(note) { mutableStateOf(false) }
        var open by rememberSaveable(note) { mutableStateOf(false) }
        val quiet = hexColor(R.color.quiet)
        val body = TextStyle(fontFamily = inter, fontSize = 13.sp, lineHeight = 18.sp, color = quiet)
        val link = body.copy(fontWeight = FontWeight.Medium)
        if (open) {
            BasicText(note, style = body)
            BasicText(stringResource(R.string.note_less), Modifier.padding(top = 2.dp)
                .clickable(role = Role.Button) { open = false }, style = link)
        } else {
            BasicText(note, style = body, maxLines = if (overflow) noteLines - 1 else noteLines,
                overflow = TextOverflow.Ellipsis, onTextLayout = { overflow = it.hasVisualOverflow })
            if (overflow) BasicText(stringResource(R.string.note_more), Modifier.padding(top = 2.dp)
                .clickable(role = Role.Button) { open = true }, style = link)
        }
    }
}
@Composable internal fun Entry(title: String, note: String? = null, value: String = "›", action: (() -> Unit)? = null,
                               titleLines: Int = Int.MAX_VALUE, noteLines: Int = 3) {
    val click = if (action != null) Modifier.clickable(role = Role.Button, onClick = action) else Modifier
    Row(Modifier.fillMaxWidth().then(click).heightIn(min = 52.dp).padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        RowTitle(title, note, noteLines, titleLines)
        if (action != null && value.isNotEmpty()) Label(value, muted = true, size = if (value == "›") 22 else 15)
    }
}
@Composable internal fun Toggle(title: String, note: String?, on: Boolean, enabled: Boolean = true, noteLines: Int = 3,
                                change: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().toggleable(on, enabled = enabled, role = Role.Switch, onValueChange = change)
        .heightIn(min = 56.dp).padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        RowTitle(title, note, noteLines)
        Box(Modifier.size(38.dp, 23.dp).background(hexColor(if (on) R.color.ink else R.color.modifier), RoundedCornerShape(50))
            .padding(3.dp), contentAlignment = if (on) Alignment.CenterEnd else Alignment.CenterStart) {
            Spacer(Modifier.size(17.dp).background(hexColor(if (on) R.color.page else R.color.key), RoundedCornerShape(50)))
        }
    }
}

/** Home's foot: the build's own mark — the version, its number, the commit and the day — small and
 * quiet at the bottom of the screen. A long press copies it, for a report or a note of what runs. */
@OptIn(ExperimentalFoundationApi::class)
@Composable private fun VersionLine(context: Context) {
    val line = stringResource(R.string.home_version, stringResource(R.string.app_name),
        BuildConfig.VERSION_NAME, BuildConfig.UPSTREAM_VERSION, BuildConfig.VERSION_CODE,
        BuildConfig.GIT_HASH, BuildConfig.BUILD_DATE)
    val quiet = hexColor(R.color.quiet)
    BasicText(line, Modifier.fillMaxWidth().padding(top = 14.dp, bottom = 10.dp)
        .combinedClickable(onLongClickLabel = stringResource(R.string.home_copy),
            onLongClick = { context.getSystemService(ClipboardManager::class.java)
                ?.setPrimaryClip(hexClip(context.getString(R.string.app_name), line)) }, onClick = {}),
        style = TextStyle(fontFamily = inter, fontSize = 12.sp, lineHeight = 17.sp, color = quiet, textAlign = TextAlign.Center))
}

/** One of Settings › Оформление's sliders: its name, the value it stands at with [unit] (dp or %) — or as the bare
 * number where a unit would only be jargon, a rounding measured in dp but shown as one. Whole dp move one by one;
 * percents five at a time, the keyboard rebuilding at each step it lands on. */
@Composable private fun SlideRow(title: String, at: Int, range: IntRange, unit: String?, note: String? = null,
                                 change: (Int) -> Unit) {
    val span = range.last - range.first
    val step = if (span <= 20) 1 else 5
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(top = 12.dp, bottom = 4.dp)) {
        Row(Modifier.fillMaxWidth().padding(bottom = 2.dp), verticalAlignment = Alignment.CenterVertically) {
            Label(title, weight = FontWeight.Medium, mod = Modifier.weight(1f))
            Label(if (unit == null) "$at" else "$at $unit", muted = true, size = 14)
        }
        note?.let { Label(it, muted = true, size = 13, mod = Modifier.padding(bottom = 6.dp)) }
        Slider(value = at.toFloat(), onValueChange = { change(it.toInt()) },
            valueRange = range.first.toFloat()..range.last.toFloat(),
            steps = (span / step - 1).coerceAtLeast(0),
            colors = SliderDefaults.colors(
                thumbColor = hexColor(R.color.ink),
                activeTrackColor = hexColor(R.color.ink),
                inactiveTrackColor = hexColor(R.color.modifier),
                activeTickColor = hexColor(R.color.sheet),
                inactiveTickColor = hexColor(R.color.sheet)))
    }
}

/** Settings › Keyboard › Top row's buttons: each its own switch, and the rows themselves dragged by a long
 * press of the ≡ handle — the row follows the finger and the rows it passes give way, the order kept when
 * the finger lifts. The empty place is one of them ([StripTool.Gap]): the buttons above it sit at the row's
 * left end, those below at its right. */
@Composable private fun TopRowRows(order: List<StripTool>, hidden: Set<StripTool>,
                                   show: (StripTool, Boolean) -> Unit, move: (List<StripTool>) -> Unit) {
    // The rows as the drag holds them, committed to the preference only when the finger lifts.
    var rows by remember(order) { mutableStateOf(order) }
    var dragging by remember { mutableStateOf<StripTool?>(null) }
    val heights = remember { mutableStateMapOf<StripTool, Int>() }
    val offsets = remember { mutableStateMapOf<StripTool, Float>() }
    fun height(tool: StripTool) = (heights[tool] ?: 0).toFloat()

    rows.forEachIndexed { i, tool ->
        if (i != 0) Rule()
        key(tool) {
            Row(Modifier.fillMaxWidth().zIndex(if (dragging == tool) 1f else 0f)
                    .graphicsLayer { translationY = offsets[tool] ?: 0f }
                    .onGloballyPositioned { heights[tool] = it.size.height }
                    .heightIn(min = 56.dp).padding(start = 16.dp, end = 4.dp, top = 10.dp, bottom = 10.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Row(Modifier.weight(1f).toggleable(tool !in hidden, role = Role.Switch, onValueChange = { show(tool, it) }),
                    verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Label(stringResource(tool.label), weight = FontWeight.Medium, lines = 2)
                        if (tool == StripTool.Gap) Label(stringResource(R.string.top_row_gap_note),
                            muted = true, size = 13, lines = Int.MAX_VALUE, mod = Modifier.padding(top = 2.dp))
                    }
                    Box(Modifier.size(38.dp, 23.dp).background(hexColor(if (tool !in hidden) R.color.ink else R.color.modifier), RoundedCornerShape(50))
                        .padding(3.dp), contentAlignment = if (tool !in hidden) Alignment.CenterEnd else Alignment.CenterStart) {
                        Spacer(Modifier.size(17.dp).background(hexColor(if (tool !in hidden) R.color.page else R.color.key), RoundedCornerShape(50)))
                    }
                }
                // The handle: a long press picks the row up, the drag carries it past the others.
                val name = stringResource(R.string.top_row_drag)
                Box(Modifier.size(44.dp).pointerInput(tool) {
                    detectDragGesturesAfterLongPress(
                        onDragStart = { dragging = tool },
                        onDrag = { change, drag ->
                            change.consume()
                            // The row's own centre passing a neighbour's swaps places with it, as far as
                            // the drag carries it in one go.
                            var offset = (offsets[tool] ?: 0f) + drag.y
                            while (true) {
                                val at = rows.indexOf(tool)
                                val mine = height(tool)
                                val above = if (at > 0) rows[at - 1] else null
                                val below = if (at < rows.lastIndex) rows[at + 1] else null
                                if (above != null && offset < (offsets[above] ?: 0f) - (height(above) + mine) / 2) {
                                    offset += height(above)
                                    offsets[above] = (offsets[above] ?: 0f) - mine
                                    rows = rows.toMutableList().also { it[at] = above; it[at - 1] = tool }
                                } else if (below != null && offset > (offsets[below] ?: 0f) + (mine + height(below)) / 2) {
                                    offset -= height(below)
                                    offsets[below] = (offsets[below] ?: 0f) + mine
                                    rows = rows.toMutableList().also { it[at] = below; it[at + 1] = tool }
                                } else break
                            }
                            offsets[tool] = offset
                        },
                        onDragEnd = { dragging = null; offsets.clear(); move(rows) },
                        onDragCancel = { dragging = null; offsets.clear(); move(rows) })
                }.semantics { contentDescription = name }, contentAlignment = Alignment.Center) {
                    Label("≡", muted = true, size = 20)
                }
            }
        }
    }
}

/** One of Личный словарь's language choices as the page names it: every language, Russian or English. */
@Composable private fun languageName(code: String?) = stringResource(when (code) {
    "ru" -> R.string.dictionary_language_ru
    "en" -> R.string.dictionary_language_en
    else -> R.string.dictionary_language_all
})

/** Settings › Keyboard › Языки перевода: what the translator has on this phone, each model with its size
 * and deletable, plus the switch that keeps downloads on Wi-Fi (on by default). */
@Composable private fun TranslateLanguagesPage(context: Context, revision: Int) {
    val options = remember { TranslatorOptions(context) }
    val locale = LocalConfiguration.current.locales[0]
    var wifiOnly by remember(revision) { mutableStateOf(options.wifiOnly) }
    // null: still reading; the read repeats after every delete.
    var models by remember { mutableStateOf<List<Pair<String, Long?>>?>(null) }
    var changed by remember { mutableStateOf(0) }
    LaunchedEffect(changed) {
        models = withContext(Dispatchers.IO) {
            val store = MlKitModels(context)
            store.downloaded().sorted().map { it to store.size(it) }
        }
    }
    // The language whose model is being deleted, once the person confirms.
    var deleting by remember { mutableStateOf<String?>(null) }
    Label(stringResource(R.string.settings_translate_languages_detail), muted = true, size = 14, lines = Int.MAX_VALUE)
    Card(Modifier.padding(top = 8.dp)) {
        Toggle(stringResource(R.string.settings_translate_wifi_only), stringResource(R.string.settings_translate_wifi_only_detail), wifiOnly) {
            options.wifiOnly = it; wifiOnly = it
        }
    }
    Label(stringResource(R.string.settings_translate_models), muted = true, size = 14, mod = Modifier.padding(start = 16.dp, top = 8.dp))
    Card(Modifier.padding(top = 8.dp)) {
        val shown = models
        if (shown != null && shown.isEmpty()) Label(stringResource(R.string.settings_translate_models_empty), size = 14, muted = true,
            lines = Int.MAX_VALUE, mod = Modifier.padding(horizontal = 16.dp, vertical = 12.dp))
        shown?.forEachIndexed { i, (code, size) ->
            if (i != 0) Rule()
            val name = TranslateLanguages.of(code)?.name(locale) ?: code
            val weight = if (size != null) stringResource(R.string.settings_translate_model_size, size / 1_000_000)
                else stringResource(R.string.settings_translate_model_size_approx)
            if (deleting == code) Row(Modifier.fillMaxWidth().padding(start = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Label(stringResource(R.string.settings_translate_delete_confirm, name), size = 14, lines = 3, mod = Modifier.weight(1f))
                Action(stringResource(R.string.words_cancel)) { deleting = null }
                Action(stringResource(R.string.settings_translate_delete)) {
                    deleting = null
                    // The list reads again once the store has answered.
                    MlKitModels(context).delete(code) { changed++ }
                }
            } else Entry(name, weight, action = { deleting = code })
        }
    }
}
/** Settings › Keyboard › Личный словарь: Android's own personal dictionary — the words, their shortcuts and
 * their languages — searched, added, changed and deleted here, as Hex being the enabled keyboard allows.
 * Where Android refuses the read (Hex not the enabled keyboard), the words say so and the system's own
 * screen is a tap away. */
@Composable private fun DictionaryPage(context: Context) {
    val dictionary = remember { PersonalDictionary(context.contentResolver) }
    var words by remember { mutableStateOf<List<UserWord>?>(null) }
    // The list reads again after each write; 0 is the first read.
    var changed by remember { mutableStateOf(0) }
    LaunchedEffect(changed) { words = withContext(Dispatchers.IO) { dictionary.read() } }
    // The form: null while the list shows, else the word it edits (-1: a new word).
    var editingId by remember { mutableStateOf<Long?>(null) }
    var wordDraft by remember { mutableStateOf("") }
    var shortcutDraft by remember { mutableStateOf("") }
    var language by remember { mutableStateOf<String?>(null) }
    var query by remember { mutableStateOf("") }
    var askingUnsaved by remember { mutableStateOf(false) }
    var askingDelete by remember { mutableStateOf(false) }
    fun edit(id: Long?, word: String, shortcut: String?, locale: String?) {
        editingId = id; wordDraft = word; shortcutDraft = shortcut.orEmpty(); language = locale
    }
    val editing = words?.find { it.id == editingId }
    val trimmed = wordDraft.trim()
    val shortcut = shortcutDraft.trim().takeIf { it.isNotEmpty() }
    val problem = words?.let { PersonalDictionary.problem(trimmed, shortcut, language, it, editingId) }
    val dirty = editingId != null && (editing?.let { it.word != trimmed || it.shortcut != shortcut || it.locale != language }
        ?: (trimmed.isNotEmpty() || shortcut != null || language != null))
    // Back out of the form: with changes waiting, they are asked after first; an ask of its own backs out
    // of the ask alone, leaving the form as it stands.
    BackHandler(editingId != null && !askingDelete) {
        if (dirty && !askingUnsaved) askingUnsaved = true else edit(null, "", null, null)
    }
    BackHandler(askingUnsaved || askingDelete) { askingUnsaved = false; askingDelete = false }
    fun save() {
        if (problem != null) return
        val id = editingId
        if (id == null || id < 0) dictionary.add(trimmed, shortcut, language) else dictionary.change(id, trimmed, shortcut, language)
        changed++; edit(null, "", null, null)
    }
    fun delete() {
        editingId?.takeIf { it >= 0 }?.let { dictionary.drop(it) }
        changed++; edit(null, "", null, null)
    }

    if (editingId == null) {
        Label(stringResource(R.string.settings_personal_dictionary_detail), muted = true, size = 14,
            lines = Int.MAX_VALUE, mod = Modifier.padding(start = 16.dp, top = 8.dp))
        Card(Modifier.padding(top = 8.dp)) {
            OwnHoldField(query, stringResource(R.string.dictionary_search)) { query = it }
        }
        Card(Modifier.padding(top = 8.dp)) {
            Entry(stringResource(R.string.dictionary_add), action = { edit(-1, "", null, null) })
        }
        when (words) {
            // Android refuses the read — Hex is not the enabled keyboard: the system's own screen stands in.
            null -> Card(Modifier.padding(top = 8.dp)) {
                Label(stringResource(R.string.dictionary_denied), size = 14, lines = Int.MAX_VALUE,
                    mod = Modifier.padding(horizontal = 16.dp).padding(top = 12.dp))
                Rule()
                Entry(stringResource(R.string.dictionary_open_system), value = "↗",
                    action = { context.startActivity(Intent(Settings.ACTION_USER_DICTIONARY_SETTINGS)) })
            }
            else -> {
                val kept = words ?: return
                val shown = PersonalDictionary.matching(kept, query)
                if (kept.isEmpty()) Label(stringResource(R.string.dictionary_empty), muted = true, size = 14,
                    mod = Modifier.padding(start = 16.dp, top = 12.dp))
                if (shown.isNotEmpty()) Card(Modifier.padding(top = 8.dp)) {
                    shown.forEachIndexed { i, word ->
                        if (i != 0) Rule()
                        Entry(word.word, note = word.shortcut, value = languageName(word.locale),
                            action = { edit(word.id, word.word, word.shortcut, word.locale) })
                    }
                }
            }
        }
        return
    }

    // The form itself. An ask sits over it: unsaved changes when back asked for them, the delete's confirm.
    Card(Modifier.padding(top = 8.dp)) {
        OwnHoldField(wordDraft, stringResource(R.string.dictionary_word)) { wordDraft = it }
        if (problem == PersonalDictionary.Problem.Duplicate || problem == PersonalDictionary.Problem.Length)
            Label(stringResource(when (problem) {
                PersonalDictionary.Problem.Duplicate -> R.string.dictionary_duplicate
                else -> R.string.dictionary_too_long
            }), size = 13, muted = true, mod = Modifier.padding(start = 16.dp))
        Rule()
        OwnHoldField(shortcutDraft, stringResource(R.string.dictionary_shortcut)) { shortcutDraft = it }
        Label(stringResource(R.string.dictionary_shortcut_help), size = 13, muted = true, lines = Int.MAX_VALUE,
            mod = Modifier.padding(start = 16.dp, top = 6.dp))
        Rule()
        Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
            Label(stringResource(R.string.dictionary_language), muted = true, size = 14)
            Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PersonalDictionary.LANGUAGES.forEach { code ->
                    val picked = language == code
                    Box(Modifier.clip(RoundedCornerShape(8.dp))
                        .background(hexColor(if (picked) R.color.ink else R.color.page))
                        .clickable(role = Role.Button) { language = code }
                        .padding(horizontal = 12.dp, vertical = 8.dp)) {
                        Label(languageName(code), size = 14, inverted = picked)
                    }
                }
            }
        }
        Rule()
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            if (askingUnsaved) {
                Label(stringResource(R.string.changes_unsaved), weight = FontWeight.Medium, mod = Modifier.weight(1f))
                Action(stringResource(R.string.dictionary_save)) { save() }
                Action(stringResource(R.string.changes_discard)) { edit(null, "", null, null) }
            } else if (askingDelete) {
                Label(stringResource(R.string.dictionary_delete_confirm), weight = FontWeight.Medium,
                    mod = Modifier.weight(1f), lines = 3)
                Action(stringResource(R.string.dictionary_delete)) { delete() }
                Action(stringResource(R.string.words_cancel)) { askingDelete = false }
            } else {
                if (editing != null) Action(stringResource(R.string.dictionary_delete), onClick = { askingDelete = true })
                Spacer(Modifier.weight(1f))
                Action(stringResource(R.string.words_cancel)) { edit(null, "", null, null) }
                // An empty word is nothing to save; a duplicate or an overlong one waits for a fix.
                if (problem == null) Action(stringResource(R.string.dictionary_save), onClick = ::save)
                else Label(stringResource(R.string.dictionary_save), muted = true, size = 15,
                    mod = Modifier.padding(horizontal = 12.dp))
            }
        }
    }
}

/** Settings › Оформление › Own hold symbols: the editor where any letter key of the Russian and Latin rows
 * takes its own hold options, one a line, and the kept entries under it, each with its Remove. */

/** Settings › Dictation › Network server's own page: the protocol — HTTP, the OpenAI-compatible transcriber;
 * https; or Wyoming, Home Assistant's — the host and the port, kept as drafts, checked as they are typed,
 * asked of the server with Проверить and saved together, so the switch never works on a half-choice. Plain
 * http and Wyoming name a host on the phone's own network only ([ServerAddress] refuses the rest in code),
 * and the port follows the protocol's own until the person chooses one. */
@Composable private fun NetworkServerPage(speech: SpeechPreferences, leave: () -> Unit) {
    val saved = remember { speech.networkChoice }
    var protocol by remember { mutableStateOf(saved.protocol) }
    var host by remember { mutableStateOf(saved.host) }
    var port by remember { mutableStateOf(saved.port.toString()) }
    var protocolsOpen by remember { mutableStateOf(false) }
    // Проверить's answer: what it learned, asked — or nothing yet: nothing is said of the server before it is.
    var answer by remember { mutableStateOf<ServerAnswer?>(null) }
    var asked by remember { mutableStateOf(false) }
    var checking by remember { mutableStateOf(false) }
    var askingUnsaved by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val kept = host.trim()
    val number = port.trim().toIntOrNull()
    val problem = ServerAddress.problem(protocol, kept, number ?: 0)
    val dirty = protocol != saved.protocol || kept != saved.host || (number ?: -1) != saved.port
    fun choose(next: ServerProtocol) {
        if (next == protocol) return
        // The port keeps the person's own choice; a protocol's default follows the protocol.
        port = ServerAddress.port(protocol, next, number ?: 0).toString()
        protocol = next
        answer = null
    }
    fun save() {
        if (number == null || problem != null) return
        speech.networkChoice = ServerChoice(protocol, kept, number)
    }
    fun check() {
        if (checking || kept.isEmpty() || number == null || problem != null) return
        checking = true
        answer = null
        scope.launch {
            answer = withContext(Dispatchers.IO) { NetworkServerStatus.check(protocol, kept, number) }
            asked = true
            checking = false
        }
    }
    // Back out of the page: with changes waiting, they are asked after first.
    BackHandler(dirty && !askingUnsaved) { askingUnsaved = true }
    BackHandler(askingUnsaved) { askingUnsaved = false }

    Card {
        Entry(stringResource(R.string.network_protocol), value = if (protocolsOpen) "▴" else "▾",
            action = { protocolsOpen = !protocolsOpen })
        if (protocolsOpen) ServerProtocol.entries.forEach { pick ->
            Rule()
            Entry(stringResource(pick.label), value = if (pick == protocol) "✓" else "",
                action = { choose(pick); protocolsOpen = false })
        }
        Rule()
        OwnHoldField(host, stringResource(R.string.network_server_hint)) { host = it; answer = null }
        Rule()
        OwnHoldField(port, stringResource(R.string.network_port)) { typed ->
            port = typed.filter(Char::isDigit).take(5)
            answer = null
        }
        when (problem) {
            ServerAddress.Problem.NotHost -> Label(stringResource(R.string.network_server_scheme), size = 13, muted = true,
                lines = Int.MAX_VALUE, mod = Modifier.padding(horizontal = 16.dp).padding(top = 6.dp))
            ServerAddress.Problem.BadPort -> Label(stringResource(R.string.network_server_bad_port), size = 13, muted = true,
                mod = Modifier.padding(horizontal = 16.dp).padding(top = 6.dp))
            ServerAddress.Problem.NotPrivate -> Label(stringResource(R.string.network_server_private), size = 13, muted = true,
                lines = Int.MAX_VALUE, mod = Modifier.padding(horizontal = 16.dp).padding(top = 6.dp))
            null -> if (kept.isEmpty()) Label(stringResource(R.string.network_server_address_help), size = 13, muted = true,
                lines = Int.MAX_VALUE, mod = Modifier.padding(horizontal = 16.dp).padding(top = 6.dp))
        }
    }
    Card(Modifier.padding(top = 8.dp)) {
        Column(Modifier.padding(horizontal = 16.dp).padding(top = 12.dp)) {
            when {
                checking -> Label(stringResource(R.string.network_server_checking), muted = true, size = 14)
                answer != null -> {
                    val model = answer?.model
                    Label(model?.let { stringResource(R.string.network_server_answers_model, it) }
                        ?: stringResource(R.string.network_server_answers), muted = true, size = 14)
                }
                // Asked and nothing answered: the address it asked of, said plainly.
                asked -> Label(stringResource(R.string.network_server_no_answer, "$kept:$number"), muted = true, size = 14)
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (askingUnsaved) {
                    Label(stringResource(R.string.changes_unsaved), weight = FontWeight.Medium, mod = Modifier.weight(1f))
                    Action(stringResource(R.string.dictionary_save)) { save(); leave() }
                    Action(stringResource(R.string.changes_discard)) { leave() }
                } else {
                    Spacer(Modifier.weight(1f))
                    // Nothing is asked of a choice that fails its checks, or while an answer is waited for.
                    if (checking || kept.isEmpty() || number == null || problem != null)
                        Label(stringResource(R.string.network_server_check), muted = true, size = 15,
                            mod = Modifier.padding(horizontal = 12.dp))
                    else Action(stringResource(R.string.network_server_check), onClick = ::check)
                    // Save stands only over unsaved changes that pass the checks.
                    if (dirty && problem == null && number != null) Action(stringResource(R.string.dictionary_save), onClick = ::save)
                    else Label(stringResource(R.string.dictionary_save), muted = true, size = 15,
                        mod = Modifier.padding(horizontal = 12.dp))
                }
            }
        }
    }
}

@Composable private fun OwnHoldsPage(context: Context, revision: Int) {
    val own = remember { OwnHolds(context) }
    val kept = remember(revision) { own.entries() }
    var letter by remember { mutableStateOf("") }
    var options by remember { mutableStateOf("") }
    var problem by remember { mutableStateOf<OwnHoldProblem?>(null) }
    // The holds asked to be removed, until Remove or Cancel in the dialog.
    var removing by remember { mutableStateOf<Char?>(null) }
    Label(stringResource(R.string.own_holds_intro), muted = true, size = 14, lines = Int.MAX_VALUE)
    Card {
        OwnHoldField(letter, stringResource(R.string.own_holds_key_hint)) { typed ->
            // One letter of the keys, the last one typed or pasted.
            letter = typed.filter { it.lowercaseChar() in OwnHolds.letters }.takeLast(1); problem = null
        }
        Rule()
        OwnHoldField(options, stringResource(R.string.own_holds_options_hint), singleLine = false) { options = it; problem = null }
        Rule()
        Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).padding(start = 16.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Label(problem?.let { when (it) {
                OwnHoldProblem.TooMany -> stringResource(R.string.own_holds_problem_many, OwnHolds.MOST)
                OwnHoldProblem.TooLong -> stringResource(R.string.own_holds_problem_long, OwnHolds.LONGEST)
                else -> stringResource(problemText(it))
            } } ?: "", muted = true, size = 13, lines = 3, mod = Modifier.weight(1f))
            Action(stringResource(R.string.words_add)) {
                val typed = options.split('\n').map { it.trim() }.filter { it.isNotEmpty() }
                problem = OwnHolds.problem(letter, typed)
                if (problem == null) { own.put(letter[0], typed); letter = ""; options = "" }
            }
        }
    }
    if (kept.isNotEmpty()) Card {
        kept.forEachIndexed { i, (key, holds) ->
            if (i != 0) Rule()
            Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).padding(start = 16.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Label(key.uppercaseChar() + " → " + holds.joinToString(" · "), lines = 3, mod = Modifier.weight(1f))
                Action(stringResource(R.string.words_remove)) { removing = key }
            }
        }
    }
    // The holds go for good: the dialog names the key and what it holds.
    removing?.let { key ->
        AskDialog(stringResource(R.string.own_holds_remove_confirm_title, key.uppercaseChar()),
            stringResource(R.string.own_holds_remove_confirm_text,
                key.uppercaseChar() + " → " + kept.firstOrNull { it.first == key }?.second.orEmpty().joinToString(" · ")),
            confirm = stringResource(R.string.words_remove),
            doIt = { own.drop(key); removing = null },
            dismiss = { removing = null })
    }
}

/** One of Own hold symbols' fields: a letter, or the options a line each. */
@Composable private fun OwnHoldField(value: String, hint: String, singleLine: Boolean = true, change: (String) -> Unit) {
    val ink = hexColor(R.color.ink)
    BasicTextField(value = value, onValueChange = change, singleLine = singleLine,
        maxLines = if (singleLine) 1 else OwnHolds.MOST,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
        textStyle = TextStyle(color = ink, fontFamily = inter, fontSize = 16.sp), cursorBrush = SolidColor(ink),
        decorationBox = { field -> Box { if (value.isEmpty()) Label(hint, muted = true); field() } })
}

private fun problemText(problem: OwnHoldProblem) = when (problem) {
    OwnHoldProblem.NoLetter -> R.string.own_holds_problem_letter
    OwnHoldProblem.NotAKey -> R.string.own_holds_problem_key
    OwnHoldProblem.NoOptions -> R.string.own_holds_problem_options
    else -> R.string.own_holds_problem_letter
}

/** The Test keyboard… field: Keyboard's practice field, or Home's with Labs › Keyboard › Test keyboard on Home. */
@Composable
private fun PracticeCard(practice: String, mod: Modifier = Modifier, change: (String) -> Unit) {
    val ink = hexColor(R.color.ink)
    Card(mod) {
        BasicTextField(value = practice, onValueChange = change, maxLines = 4,
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            textStyle = TextStyle(color = ink, fontFamily = inter, fontSize = 16.sp),
            cursorBrush = SolidColor(ink), decorationBox = { field ->
                Box { if (practice.isEmpty()) Label(stringResource(R.string.settings_test_keyboard), muted = true); field() }
            })
    }
}

/** A single key's scope in the Key constructor, before its group's own key. */
private const val KEY_SCOPE = "key:"

/** What the Key constructor asks to reset: the scope picked in the board, or every key's choice. */
private enum class Resetting { Choice, Everything }

/** Settings › Оформление › Key constructor: the board's rows live above the editor of the scope picked
 * in them — a group, or the one key tapped — where the shape, the colour, the transparency and the label
 * ink each take their turn, and an empty choice takes the scope back to the board's own keys. */
@Composable private fun KeyForgePage(context: Context, typing: TypingPreferences, revision: Int) {
    val designs = remember { KeyDesigns(context) }
    // The colours of one's own the pickers remember, reread as one more joins them.
    val ownColors = remember { OwnColors(context) }
    val recents = remember(revision) { ownColors.kept() }
    val paints = remember(revision) {
        // The preview's board is the board the keys really sit on: the background choice's own colour,
        // or the picture's average where one is kept.
        val backdrop = when (typing.background) {
            KeyboardBackground.None -> null
            KeyboardBackground.Color -> typing.backgroundColor
            KeyboardBackground.Photo -> KeyboardPhoto.average(context, typing.photoDim)
        }
        KeyPaints(context, typing.keyColor, typing.keyCorner, typing.keyBorders, typing.theme, designs, backdrop)
    }
    var scope by rememberSaveable { mutableStateOf(KeyGroup.Letters.key) }
    val group = KeyGroup.entries.firstOrNull { scope == it.key } ?: KeyGroup.Letters
    val key = scope.removePrefix(KEY_SCOPE).takeIf { scope.startsWith(KEY_SCOPE) }
    // A reset asks first: a choice made by hand has no way back.
    var resetting by remember { mutableStateOf<Resetting?>(null) }
    Label(stringResource(R.string.key_forge_intro), muted = true, size = 14, lines = Int.MAX_VALUE)
    KeyForgePreview(paints, scope) { picked, pickedKey -> scope = if (pickedKey == null) picked.key else KEY_SCOPE + pickedKey }
    Card {
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            key?.let { ForgeChip(stringResource(R.string.key_forge_this_key, it), true) { scope = KEY_SCOPE + it } }
            KeyGroup.entries.forEach { picked ->
                ForgeChip(stringResource(picked.label), key == null && group == picked) { scope = picked.key }
            }
        }
        val kept = designs.kept(group, key)
        fun put(choice: KeyChoice) = designs.put(group, key, choice)
        // A colour as it is kept, opaque — whatever alpha the palette's circles carry.
        fun whole(color: Int) = 0xFF000000.toInt() or (color and 0xFFFFFF)
        Rule()
        ForgeLabel(R.string.key_forge_shape)
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            KeyShape.entries.forEach { shape ->
                ForgeChip(stringResource(shape.label), (kept.shape ?: KeyShape.Plain) == shape) {
                    put(kept.copy(shape = shape.takeIf { it != KeyShape.Plain }))
                }
            }
        }
        Rule()
        // The fill: the head's own swatch carries the colour with its transparency, over a checkerboard
        // so the see-through shows as see-through; the palette picks a colour in a tap, the tapped one
        // again taken back.
        ColorHead(R.string.key_forge_fill) {
            BigSwatch(kept.fill ?: if (group == KeyGroup.Service || group == KeyGroup.Enter) paints.modifier else paints.key,
                kept.alpha ?: 100)
        }
        ColorPalette(kept.fill, recents, ownColors) { color ->
            // «По умолчанию» — or the kept colour tapped once more — takes the fill of one's own away.
            put(kept.copy(fill = if (color == null || color and 0xFFFFFF == kept.fill?.and(0xFFFFFF)) null else whole(color)))
        }
        Rule()
        SlideRow(stringResource(R.string.key_forge_alpha), kept.alpha ?: 100, 0..100, "%") {
            put(kept.copy(alpha = it.takeIf { clear -> clear != 100 }))
        }
        Rule()
        // The label's ink: «По умолчанию» leaves it the one that reads against the key, or a colour of
        // anyone's choosing — the palette's own first circle, as everywhere it is offered.
        ColorHead(R.string.key_forge_ink) {
            BigSwatch(kept.ink ?: if (group == KeyGroup.Space) paints.quiet else paints.ink)
        }
        ColorPalette(kept.ink, recents, ownColors) { color ->
            put(kept.copy(ink = if (color == null || color and 0xFFFFFF == kept.ink?.and(0xFFFFFF)) null else whole(color)))
        }
        Rule()
        Action(stringResource(R.string.key_forge_reset)) { resetting = Resetting.Choice }
    }
    Card { Action(stringResource(R.string.key_forge_reset_all)) { resetting = Resetting.Everything } }
    resetting?.let { what ->
        val everything = what == Resetting.Everything
        AskDialog(stringResource(if (everything) R.string.key_forge_reset_all_confirm_title else R.string.key_forge_reset_confirm_title),
            stringResource(if (everything) R.string.key_forge_reset_all_confirm_text else R.string.key_forge_reset_confirm_text,
                key?.let { stringResource(R.string.key_forge_this_key, it) } ?: stringResource(group.label)),
            confirm = stringResource(R.string.key_forge_reset_action),
            doIt = {
                if (everything) designs.clear() else designs.put(group, key, KeyChoice())
                resetting = null
            },
            dismiss = { resetting = null })
    }
}

/** One of the Key constructor's section names. */
@Composable private fun ForgeLabel(text: Int) =
    Label(stringResource(text), weight = FontWeight.Medium, size = 14, mod = Modifier.padding(start = 16.dp, top = 12.dp))

/** One of the colour sections' names, with the large swatch of the colour the section stands at now
 * beside it — the colour whole, or as far as it carries transparency over a checkerboard. */
@Composable private fun ColorHead(text: Int, swatch: @Composable () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Label(stringResource(text), weight = FontWeight.Medium, size = 14, mod = Modifier.weight(1f))
        swatch()
    }
}

/** The Key constructor's live preview: the digit row, the Russian rows between shift and delete, and the
 * bottom row under them, each key drawn as its choice takes it. Tapping a key picks it for the editor —
 * the space and Enter keys are their groups' only keys, so they pick the group itself. */
@Composable private fun KeyForgePreview(paints: KeyPaints, scope: String, pick: (KeyGroup, String?) -> Unit) {
    val board = paints.board ?: LocalContext.current.getColor(R.color.keyboard)
    val ring = Color(Contrast.inkOn(board))
    Column(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 8.dp)
        .clip(RoundedCornerShape(12.dp)).background(Color(board)).padding(4.dp)) {
        val rows = KeyboardLetters.rows("ru")
        @Composable fun row(keys: @Composable RowScope.() -> Unit) = Row(Modifier.fillMaxWidth(), content = keys)
        row { KeyboardLetters.DIGITS.forEach { ForgeKey(it.toString(), null, KeyGroup.Digits, it.toString(), 1f, paints, scope, ring, pick) } }
        row { rows[0].forEach { ForgeKey(it.toString(), null, KeyGroup.Letters, it.toString(), 1f, paints, scope, ring, pick) } }
        row { rows[1].forEach { ForgeKey(it.toString(), null, KeyGroup.Letters, it.toString(), 1f, paints, scope, ring, pick) } }
        row {
            ForgeKey(null, R.drawable.ic_shift, KeyGroup.Service, "shift", 1.5f, paints, scope, ring, pick)
            rows[2].forEach { ForgeKey(it.toString(), null, KeyGroup.Letters, it.toString(), 1f, paints, scope, ring, pick) }
            ForgeKey(null, R.drawable.ic_delete, KeyGroup.Service, "delete", 1.5f, paints, scope, ring, pick)
        }
        row {
            ForgeKey(stringResource(R.string.keyboard_numbers_label), null, KeyGroup.Service, "mode", 1.5f, paints, scope, ring, pick)
            ForgeKey(",", null, KeyGroup.Service, "comma", 1f, paints, scope, ring, pick)
            ForgeKey(null, R.drawable.ic_emoji, KeyGroup.Service, "emoji", 1f, paints, scope, ring, pick)
            ForgeKey("РУ", null, KeyGroup.Service, "language", 1f, paints, scope, ring, pick)
            ForgeKey("Русский", null, KeyGroup.Space, null, 4f, paints, scope, ring, pick)
            ForgeKey(".", null, KeyGroup.Service, "period", 1f, paints, scope, ring, pick)
            ForgeKey(null, R.drawable.ic_enter, KeyGroup.Enter, null, 1.5f, paints, scope, ring, pick)
        }
    }
}

/** One key of the Key constructor's preview: the rectangle stays the touch target, the shape drawn
 * over it only as a picture — as on the board itself. */
@Composable private fun RowScope.ForgeKey(text: String?, icon: Int?, group: KeyGroup, id: String?, side: Float,
                                          paints: KeyPaints, scope: String, ring: Color, pick: (KeyGroup, String?) -> Unit) {
    val own = paints.drawn(group, id)
    val shape = forgeShape(own?.shape, paints)
    val fill = own?.fill ?: (if (group == KeyGroup.Letters || group == KeyGroup.Digits || group == KeyGroup.Space) paints.key else paints.modifier)
    val ink = own?.ink ?: if (group == KeyGroup.Space) paints.quiet else paints.ink
    val whole = group == KeyGroup.Space || group == KeyGroup.Enter
    val chosen = scope == (if (whole || id == null) group.key else KEY_SCOPE + id)
    Box(Modifier.padding(1.dp).weight(side).height(36.dp).clip(shape).background(Color(fill))
        .let { if (chosen) it.border(2.dp, ring, shape) else it }
        .clickable(role = Role.Button) { pick(group, if (whole) null else id) }, contentAlignment = Alignment.Center) {
        if (icon != null)
            Image(painterResource(icon), null, Modifier.size(20.dp), colorFilter = ColorFilter.tint(Color(ink)))
        else BasicText(text.orEmpty(), style = TextStyle(color = Color(ink), fontFamily = inter, textAlign = TextAlign.Center,
            fontSize = (13f * (own?.shape?.takeIf { it != KeyShape.Plain }?.letterScale ?: 1f)).sp),
            maxLines = 1, overflow = TextOverflow.Clip, modifier = Modifier.padding(horizontal = 1.dp))
    }
}

/** A preview key's shape as Compose takes it, from the same paths the board's keys draw. */
@Composable private fun forgeShape(shape: KeyShape?, paints: KeyPaints): Shape = when (val s = shape ?: KeyShape.Plain) {
    KeyShape.Plain -> with(LocalDensity.current) { RoundedCornerShape(paints.corner.toDp()) }
    KeyShape.Circle -> CircleShape
    KeyShape.Square -> RoundedCornerShape(35)
    else -> FigureShape(s)
}

/** One of the drawn shapes for Compose, from the keyboard's own path of it. */
private class FigureShape(private val shape: KeyShape) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density) =
        Outline.Generic(shapePath(shape, size.width, size.height).asComposePath())
}

/** One of the Key constructor's choices, a chip of the row it sits in. */
@Composable private fun ForgeChip(text: String, selected: Boolean, tap: () -> Unit) {
    Box(Modifier.clip(RoundedCornerShape(50)).background(hexColor(if (selected) R.color.ink else R.color.modifier))
        .clickable(role = Role.Button, onClick = tap)) {
        Label(text, size = 13, inverted = selected, mod = Modifier.padding(horizontal = 12.dp, vertical = 7.dp))
    }
}

/** One colour circle of a palette: the colour itself fills it — no name to read — and the chosen one
 * wears a ring and a check. */
@Composable private fun Swatch(color: Int, selected: Boolean, side: Int = 36, tap: () -> Unit) {
    val fill = 0xFF000000.toInt() or (color and 0xFFFFFF)
    val name = hexOf(fill)
    Box(Modifier.size(side.dp).clip(CircleShape).background(Color(fill))
        .border(if (selected) 2.dp else 1.dp, hexColor(if (selected) R.color.ink else R.color.rule), CircleShape)
        .clickable(role = Role.Button, onClick = tap).semantics { contentDescription = name },
        contentAlignment = Alignment.Center) {
        if (selected) Image(painterResource(R.drawable.ic_check), null, Modifier.size((side * 11 / 20).dp),
            colorFilter = ColorFilter.tint(Color(Contrast.inkOn(fill))))
    }
}

/** The rainbow the «Свой цвет…» circle wears: the hues once round, red meeting red. */
private val rainbow = List(7) { Color(hsvToColor(it * 60f, 1f, 1f)) }

/** The palette a colour section offers, as a grid of circles filled with the colours themselves:
 * «По умолчанию» first — no colour of one's own, what the section draws without one coming back — then
 * the ready colours ([KeyDesigns.palette]), the ones of one's own this phone remembers after them, and
 * «Свой цвет…» last — the rainbow circle that stands any colour of anyone's choosing up. */
@Composable private fun ColorPalette(current: Int?, recents: List<Int>, own: OwnColors, choose: (Int?) -> Unit) {
    val ready = KeyDesigns.palette.map { it and 0xFFFFFF }
    val remembered = recents.map { it and 0xFFFFFF }.filter { it !in ready }
    var picking by remember { mutableStateOf(false) }
    Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        (listOf<Int?>(null) + ready + remembered).chunked(5).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { color ->
                    if (color == null) NoColorSwatch(current == null) { choose(null) }
                    else Swatch(color, current != null && current and 0xFFFFFF == color) { choose(color) }
                }
            }
        }
        Row(Modifier.clip(RoundedCornerShape(50)).background(hexColor(R.color.modifier))
            .clickable(role = Role.Button) { picking = true }, verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.padding(7.dp).size(20.dp).clip(CircleShape).background(Brush.sweepGradient(rainbow)))
            Label(stringResource(R.string.key_forge_own_color), size = 13,
                mod = Modifier.padding(end = 12.dp))
        }
    }
    if (picking) OwnColorPicker(current ?: ready.first(), own, choose) { picking = false }
}

/** The palette's «По умолчанию» circle: no colour of one's own — a slash through the empty circle, the
 * keys taking the colour of whoever paints them again. */
@Composable private fun NoColorSwatch(selected: Boolean, side: Int = 36, tap: () -> Unit) {
    val name = stringResource(R.string.key_forge_default_color)
    val rim = hexColor(if (selected) R.color.ink else R.color.rule)
    Box(Modifier.size(side.dp).clip(CircleShape)
        .drawBehind { drawLine(rim, Offset.Zero, Offset(size.width, size.height), 2.dp.toPx(), StrokeCap.Round) }
        .border(if (selected) 2.dp else 1.dp, rim, CircleShape)
        .clickable(role = Role.Button, onClick = tap)
        .semantics { contentDescription = name })
}

/** The picker a colour of one's own opens into: a hue–saturation field with a brightness slide under
 * it — the thumb carried by the finger — the colour as #RRGGBB beside a live swatch of what it reads,
 * and Готово and Отмена. What Готово lands on joins the colours this phone remembers ([own]). */
@Composable private fun OwnColorPicker(start: Int, own: OwnColors, choose: (Int) -> Unit, close: () -> Unit) {
    val begin = colorToHsv(start)
    var hue by remember { mutableStateOf(begin[0]) }
    var sat by remember { mutableStateOf(begin[1]) }
    var value by remember { mutableStateOf(begin[2]) }
    var typed by remember { mutableStateOf(hexOf(start).removePrefix("#")) }
    fun colour() = hsvToColor(hue, sat, value)
    fun fromColour(color: Int) {
        val hsv = colorToHsv(color)
        hue = hsv[0]; sat = hsv[1]; value = hsv[2]; typed = hexOf(color).removePrefix("#")
    }
    fun carried(drag: Offset, across: Float, down: Float) {
        hue = (drag.x / across * 360f).coerceIn(0f, 360f)
        sat = (1f - drag.y / down).coerceIn(0f, 1f)
        typed = hexOf(colour()).removePrefix("#")
    }
    fun lifted(drag: Offset, across: Float) {
        value = (drag.x / across).coerceIn(0f, 1f)
        typed = hexOf(colour()).removePrefix("#")
    }
    val hueField = stringResource(R.string.color_picker_hue)
    val valueSlide = stringResource(R.string.color_picker_value)
    Dialog(onDismissRequest = close) {
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    BigSwatch(colour(), side = 40)
                    val ink = hexColor(R.color.ink)
                    BasicTextField(value = typed, onValueChange = { t ->
                        typed = t.filter { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }.take(6).uppercase()
                        if (typed.length == 6) KeyDesigns.color("#$typed")?.let(::fromColour)
                    }, singleLine = true, maxLines = 1, modifier = Modifier.weight(1f),
                        textStyle = TextStyle(color = ink, fontFamily = inter, fontSize = 17.sp),
                        cursorBrush = SolidColor(ink),
                        decorationBox = { field ->
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Label("#", size = 17); Spacer(Modifier.width(3.dp)); field()
                            }
                        })
                }
                // The hue–saturation field: the hues run across it, the colour pales to white toward the bottom.
                Box(Modifier.fillMaxWidth().height(170.dp).clip(RoundedCornerShape(12.dp))
                    .drawBehind {
                        drawRect(Brush.horizontalGradient(List(7) { Color(hsvToColor(it * 60f, 1f, 1f)) }))
                        drawRect(Brush.verticalGradient(listOf(Color.Transparent, Color.White)))
                        val at = Offset((hue % 360f) / 360f * size.width, (1f - sat) * size.height)
                        drawCircle(Color.White, radius = 10.dp.toPx(), center = at)
                        drawCircle(Color(colour()), radius = 7.dp.toPx(), center = at)
                    }
                    .pointerInput(Unit) {
                        detectTapGestures { carried(it, size.width.toFloat(), size.height.toFloat()) }
                    }
                    .pointerInput(Unit) {
                        detectDragGestures(
                            onDragStart = { carried(it, size.width.toFloat(), size.height.toFloat()) },
                            onDrag = { change, _ ->
                                change.consume()
                                carried(change.position, size.width.toFloat(), size.height.toFloat())
                            })
                    }
                    .semantics { contentDescription = hueField })
                // The brightness slide: black at its left end, the field's colour whole at its right.
                Box(Modifier.fillMaxWidth().height(28.dp).clip(RoundedCornerShape(14.dp))
                    .drawBehind {
                        drawRect(Brush.horizontalGradient(listOf(Color.Black, Color(hsvToColor(hue, sat, 1f)))))
                        val at = Offset(value * size.width, size.height / 2f)
                        drawCircle(Color.White, radius = 9.dp.toPx(), center = at)
                        drawCircle(Color(colour()), radius = 6.dp.toPx(), center = at)
                    }
                    .pointerInput(Unit) {
                        detectTapGestures { lifted(it, size.width.toFloat()) }
                    }
                    .pointerInput(Unit) {
                        detectDragGestures(
                            onDragStart = { lifted(it, size.width.toFloat()) },
                            onDrag = { change, _ ->
                                change.consume()
                                lifted(change.position, size.width.toFloat())
                            })
                    }
                    .semantics { contentDescription = valueSlide })
                if (typed.isNotEmpty() && typed.length != 6)
                    Label(stringResource(R.string.key_forge_fill_bad), muted = true, size = 13)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    Action(stringResource(R.string.words_cancel), onClick = close)
                    if (typed.length == 6) Action(stringResource(R.string.words_done)) {
                        own.keep(colour()); choose(colour()); close()
                    } else Label(stringResource(R.string.words_done), muted = true, size = 15,
                        mod = Modifier.padding(horizontal = 12.dp))
                }
            }
        }
    }
}

/** The large swatch beside a colour section's name: the colour as it stands now — over a checkerboard
 * where it carries transparency, so the see-through shows as see-through whatever sits behind it. */
@Composable private fun BigSwatch(color: Int, transparency: Int = 100, side: Int = 30) {
    val alpha = transparency.coerceIn(0, 100) * Contrast.SOLID / 100
    Box(Modifier.size(side.dp).clip(CircleShape)
        .let { if (alpha < Contrast.SOLID) it.checker() else it }
        .background(Color((alpha shl 24) or (color and 0xFFFFFF)))
        .border(1.dp, hexColor(R.color.rule), CircleShape))
}

/** A checkerboard under a see-through swatch — the pixels' own way of saying "no colour of mine here". */
private fun Modifier.checker(square: Dp = 4.dp): Modifier = drawBehind {
    val light = Color(0xFFF1F1F4)
    val dark = Color(0xFFC7C7CC)
    val side = square.toPx()
    var y = 0f
    var row = 0
    while (y < size.height) {
        var x = 0f
        var col = 0
        while (x < size.width) {
            drawRect(if ((row + col) % 2 == 0) light else dark, topLeft = Offset(x, y),
                size = Size(minOf(side, size.width - x), minOf(side, size.height - y)))
            x += side; col++
        }
        y += side; row++
    }
}

/** What a model writes, in the few words Settings' list and setup's both say under its name. */
internal val LocalModel.detail get() = when (this) {
    LocalModel.Fluid -> R.string.dictation_local_fluid_detail
    LocalModel.GigaAmV4 -> R.string.dictation_local_gigaam_v4_detail
    LocalModel.GigaAmDev -> R.string.dictation_local_gigaam_dev_detail
    LocalModel.GigaAmDev10K -> R.string.dictation_local_gigaam_dev_10k_detail
    LocalModel.Whisper -> R.string.dictation_local_whisper_detail
    LocalModel.WhisperTiny -> R.string.dictation_local_whisper_tiny_detail
    LocalModel.Parakeet -> R.string.dictation_local_parakeet_detail
    LocalModel.TinyAsr -> R.string.dictation_local_tinyasr_detail
    LocalModel.Custom -> R.string.dictation_local_custom_detail
    LocalModel.None -> R.string.dictation_local_none_detail
}
