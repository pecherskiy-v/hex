package ly.anoma.hex

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.net.ConnectivityManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.inputmethod.InputMethodManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import kotlinx.coroutines.delay
import ly.anoma.hex.bubble.DictationBubble
import ly.anoma.hex.keyboard.speechNote
import ly.anoma.hex.speech.*
import ly.anoma.hex.typing.TypingPreferences
import ly.anoma.hex.updates.Updates
import ly.anoma.hex.upstream.UpstreamWatcher

internal data class Setup(val mic: Boolean = false, val enabled: Boolean = false, val chosen: Boolean = false,
                         val micNeedsSettings: Boolean = false) {
    val ready get() = mic && enabled && chosen
    /** Setup's one button: the next step Android needs a person for, in order, so a step already done is skipped. */
    val next get() = when {
        !mic -> if (micNeedsSettings) Next.MicrophoneSettings else Next.Microphone
        !enabled -> Next.Keyboard
        !chosen -> Next.Choose
        else -> Next.Try
    }
}
internal enum class Next(val label: Int) {
    Microphone(R.string.setup_next_microphone), MicrophoneSettings(R.string.setup_next_settings),
    Keyboard(R.string.setup_next_keyboard), Choose(R.string.setup_next_choose), Try(R.string.setup_next_try)
}

class MainActivity : ComponentActivity() {
    companion object {
        /** The keyboard's Settings tool opens Hex on this page, not Home: [PAGE_KEYBOARD] names it. The model
         * download's notification opens [PAGE_DICTATION] the same way, and the dictation bubble's double tap
         * [PAGE_HISTORY]. The extra is named for the application id, which the fork made its own. */
        val EXTRA_PAGE = BuildConfig.APPLICATION_ID + ".extra.page"
        const val PAGE_KEYBOARD = "keyboard"
        const val PAGE_DICTATION = "dictation"
        const val PAGE_HISTORY = "history"
        /** The keyboard's "model not loaded" line opens the model step on this: the list to pick one from. */
        const val PAGE_MODEL = "model"
        /** The translator's language panel opens «Условия перевода» on this page: Google's disclaimer in full. */
        const val PAGE_TRANSLATION_TERMS = "translation_terms"
        /** Labs › Diagnostics speed test, run from the keyboard, opens this page when its line is tapped. */
        const val PAGE_DIAGNOSTICS = "diagnostics"
    }
    private val prefs by lazy { getSharedPreferences("setup", MODE_PRIVATE) }
    private val imm by lazy { getSystemService(InputMethodManager::class.java) }
    private var setup by mutableStateOf(Setup())
    private var page by mutableIntStateOf(0)
    /** Whether the phone's network charges for data, so setup's model step asks instead of starting. Reread as
     * setup refreshes; no answer counts as metered, as the download itself counts it. */
    private var metered by mutableStateOf(true)
    /** Setup's model step has had its chance: a model was picked there, or "Not now" was — setup doesn't stop at it
     * again by itself. */
    private var modelOffered: Boolean
        get() = prefs.getBoolean("modelOffered", false)
        set(value) { prefs.edit().putBoolean("modelOffered", value).apply() }
    private val speech by lazy { SpeechPreferences(this) }
    private val typing by lazy { TypingPreferences(this) }
    private var phase by mutableStateOf(SpeechPhase.Idle)
    private var transcript by mutableStateOf("")
    private var notice by mutableStateOf<String?>(null)
    /** Enable was tapped: back from Android's keyboard list with Hex on, the keyboard picker opens by itself. Kept in
     * preferences, so it still does when Android ended Hex's process while its list was open. */
    private var enabling: Boolean
        get() = prefs.getBoolean("enabling", false)
        set(value) { prefs.edit().putBoolean("enabling", value).apply() }
    private lateinit var capture: MicCapture
    private val changed = object : ContentObserver(Handler(Looper.getMainLooper())) {
        override fun onChange(selfChange: Boolean) = refresh()
    }
    private val permission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { refresh() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // The daily look for a new original Hex (Settings › Приватность): its day is kept whole whatever
        // brings the app up, so an update or a force-stop never loses it.
        if (UpstreamWatcher.enabled(this)) UpstreamWatcher.schedule(this)
        capture = MicCapture(applicationContext, speechRecognizer(applicationContext), DictationPlace.Home,
            // Home's Dictate bar too: onStop cancels, so the screen mustn't sleep mid-dictation.
            update = { next, reason -> phase = next; notice = speechNote(reason); window.keepAwake(next) },
            meter = {}, insert = { text, _, _, _ -> transcript = text })
        // Setup is page 1, its model step 4 (it came later; the numbers of the pages before it stay), its try
        // page 2 and Home 3 (page 0, the welcome before them, is now part of page 1).
        page = prefs.getInt("page", 1).coerceIn(1, 4)
        // The keyboard's Settings tool opens Hex on its Keyboard page for the launch that carried the extra.
        // The task keeps its base intent, so a Recents relaunch still carries it: a restored or history
        // launch ignores it.
        val fromHistory = (intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY) != 0
        val startPage = if (savedInstanceState == null && !fromHistory) intent.getStringExtra(EXTRA_PAGE) else null
        intent.removeExtra(EXTRA_PAGE)
        if (startPage == PAGE_MODEL) { modelReturn = 3; page = 4 }
        // Debug builds only: am start --es cpu_capacity 300,300,1024,1024 (right after a force-stop, before any dictation)
        // rates the cores as given, so an emulator, which the kernel doesn't rate, keeps dictation's threads pinned.
        if (BuildConfig.DEBUG) intent.getStringExtra("cpu_capacity")?.let { given ->
            SpeechThreads.capacityOverride = given.split(',').map { it.trim().toIntOrNull() }
        }
        for (name in listOf(Settings.Secure.DEFAULT_INPUT_METHOD, Settings.Secure.ENABLED_INPUT_METHODS))
            contentResolver.registerContentObserver(Settings.Secure.getUriFor(name), false, changed)
        refresh()
        setContent {
            // The app follows the keyboard's theme, turning the whole UI the moment it changes.
            val dark by keyboardDark(typing)
            HexTheme(dark) {
                BackHandler(page == 4) { modelBack() }
                BackHandler(page == 2) { go(1) }
                BackHandler(page == 1 && setup.ready) { go(3) }
                if (page == 3) HexSettings(setup, speech, typing,
                    phase, transcript, notice, ::dictate, { capture.cancel(sound = true) }, { transcript = "" }, { go(it) },
                    { startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS)) },
                    startPage = startPage)
                else SetupScreen(page, setup, ::go, ::askForMic,
                    enable = { enabling = true; startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS)) },
                    choose = { imm.showInputMethodPicker() },
                    language = remember(LocalConfiguration.current) { speech.phoneLanguage },
                    metered = metered, modelOffered = modelOffered, modelOfferedNow = { modelOffered = true },
                    modelDone = { go(modelReturn) }, modelBack = ::modelBack)
            }
        }
    }

    private fun dictate() {
        when (phase) {
            SpeechPhase.Idle -> if (setup.mic) {
                transcript = ""; capture.start(speech.options())
            } else askForMic()
            SpeechPhase.Opening, SpeechPhase.Listening -> capture.finish()
            SpeechPhase.Transcribing -> Unit
        }
    }
    /** Where the model step goes when it is over: setup's try page, or back Home when Home's card opened it. Kept, so
     * the step still returns there when Android ended Hex's process under it. */
    private var modelReturn: Int
        get() = prefs.getInt("modelReturn", 2)
        set(value) { prefs.edit().putInt("modelReturn", value).apply() }
    private fun modelBack() = go(if (modelReturn == 3) 3 else 1)
    private fun go(target: Int) {
        val next = target.coerceIn(1, 4)
        if (next == 4) modelReturn = if (page == 3) 3 else 2
        if (page == 3 && next != 3) { capture.cancel(); transcript = "" }
        page = next
        prefs.edit().putInt("page", next).apply()
    }
    private fun refresh() {
        val id = imm.enabledInputMethodList.firstOrNull { it.packageName == packageName }?.id
        val selected = Settings.Secure.getString(contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD)
        val granted = checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        metered = getSystemService(ConnectivityManager::class.java)?.isActiveNetworkMetered ?: true
        if (granted && prefs.getBoolean("asked", false)) prefs.edit().remove("asked").apply()
        setup = Setup(granted, id != null, id != null && id == selected,
            prefs.getBoolean("asked", false) && !granted && !shouldShowRequestPermissionRationale(Manifest.permission.RECORD_AUDIO))
    }

    private fun askForMic() {
        if (setup.micNeedsSettings) startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + packageName)))
        else {
            prefs.edit().putBoolean("asked", true).apply()
            permission.launch(Manifest.permission.RECORD_AUDIO)
        }
    }
    override fun onResume() {
        super.onResume(); refresh(); Updates.appOpened(this)
        // The dictation button follows its switch and its permissions, either of which may have changed in Android's
        // settings while the app was away.
        DictationBubble.sync(this)
        // Labs › Pick the English model for this phone acts here, on a Hex screen, never from the keyboard.
        ModelChoiceStore(this).opened()
    }
    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (!hasFocus) return
        refresh()
        // Android asks for two steps (turn Hex on, then pick it); this saves the second tap. Android only shows
        // the picker to the window it already treats as focused, which it learns just after this call.
        if (enabling && page == 1) {
            enabling = false
            if (setup.enabled && !setup.chosen) window.decorView.postDelayed({
                if (hasWindowFocus() && page == 1 && !setup.chosen) imm.showInputMethodPicker()
            }, 300)
        }
    }
    override fun onStop() { capture.cancel(); super.onStop() }
    override fun onDestroy() { capture.close(); contentResolver.unregisterContentObserver(changed); super.onDestroy() }
}

@Composable
internal fun HexTheme(dark: Boolean, content: @Composable () -> Unit) {
    // The window's bars turn with the app, not only with the phone: light marks over a dark app at
    // once, dark ones over a light app, whatever the system itself is.
    val view = LocalView.current
    val window = (view.context as? Activity)?.window
    CompositionLocalProvider(LocalHexDark provides dark) {
        val ink = hexColor(R.color.ink)
        val page = hexColor(R.color.page)
        val scheme = if (dark) darkColorScheme() else lightColorScheme()
        SideEffect {
            val bars = window?.let { WindowCompat.getInsetsController(it, view) } ?: return@SideEffect
            bars.isAppearanceLightStatusBars = !dark
            bars.isAppearanceLightNavigationBars = !dark
        }
        MaterialTheme(typography = hexTypography, colorScheme = scheme.copy(primary = ink, onPrimary = page, surface = page,
            background = page, onSurface = ink, onBackground = ink, onSurfaceVariant = hexColor(R.color.quiet),
            surfaceVariant = hexColor(R.color.sheet), outline = hexColor(R.color.rule)), content = content)
    }
}

@Composable
private fun SetupScreen(page: Int, setup: Setup, go: (Int) -> Unit, ask: () -> Unit, enable: () -> Unit, choose: () -> Unit,
                        language: PhoneLanguage, metered: Boolean, modelOffered: Boolean, modelOfferedNow: () -> Unit,
                        modelDone: () -> Unit, modelBack: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    var text by remember(page) { mutableStateOf("") }
    val keyboard = LocalSoftwareKeyboardController.current
    val context = LocalContext.current
    // The chosen model's files and the download, as the step and the welcome's row both read them: the state is live
    // (every report recomposes), and the files are looked at again with each of its kinds and with another choice.
    val modelState = FluidModelDownload.state
    var model by remember(page) { mutableStateOf(LocalModel.read(context)) }
    val modelPresent = remember(model, modelState::class) { model.onPhone(context) }
    // "Another model" was tapped: the list again, whatever the download left behind it.
    var picking by rememberSaveable(page) { mutableStateOf(false) }
    val step = modelStep(modelPresent, modelState, picking)
    Surface(Modifier.fillMaxSize()) {
        Box(Modifier.safeDrawingPadding(), contentAlignment = Alignment.TopCenter) {
            Column(Modifier.widthIn(max = 520.dp).fillMaxWidth().fillMaxHeight().padding(horizontal = 24.dp)) {
                Row(Modifier.fillMaxWidth().height(64.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (page == 2 || page == 4) IconButton(onClick = { if (page == 4) modelBack() else go(1) }) {
                        Icon(painterResource(R.drawable.ic_back), stringResource(R.string.back), Modifier.size(22.dp))
                    } else {
                        Icon(painterResource(R.drawable.hex_mark), null, Modifier.size(24.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.app_name), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                    }
                }
                Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState())) {
                    when {
                        page == 4 -> ModelStepContent(step, metered, picked = { picked ->
                            modelOfferedNow(); LocalModel.write(context, picked); model = picked; picking = false
                        }, another = { FluidModelDownload.cancel(context); picking = true }, done = modelDone)
                        page == 2 -> Practice(text, { text = it }, setup, choose)
                        else -> {
                            // Moves on by itself once the last step is done here, as iPhone Hex's setup does
                            // (not when Back returns to a page that was already done) — to the model step when
                            // the model's files are missing, else straight to the try page.
                            var wasReady by remember { mutableStateOf(setup.ready) }
                            LaunchedEffect(setup.ready) {
                                if (setup.ready && !wasReady) {
                                    delay(800)
                                    go(if (modelStepNeeded(modelPresent, modelState, modelOffered)) 4 else 2)
                                }
                                wasReady = setup.ready
                            }
                            Spacer(Modifier.height(20.dp))
                            OnDevice()
                            Spacer(Modifier.height(14.dp))
                            Heading(stringResource(R.string.setup_welcome_title))
                            Spacer(Modifier.height(24.dp))
                            Column(Modifier.fillMaxWidth().background(colors.surfaceVariant, RoundedCornerShape(16.dp))
                                .padding(horizontal = 16.dp)) {
                                SetupRow(stringResource(R.string.setup_microphone), stringResource(
                                    if (setup.micNeedsSettings) R.string.setup_microphone_blocked else R.string.setup_microphone_note), setup.mic)
                                HorizontalDivider(color = colors.outline)
                                SetupRow(stringResource(R.string.setup_keyboard), stringResource(when {
                                    setup.chosen -> R.string.setup_keyboard_chosen
                                    setup.enabled -> R.string.setup_keyboard_enabled
                                    else -> R.string.setup_keyboard_off
                                }), setup.chosen)
                                HorizontalDivider(color = colors.outline)
                                ModelRow(model, modelPresent, modelState, modelOffered)
                                HorizontalDivider(color = colors.outline)
                                SetupRow(stringResource(R.string.setup_language), languageNote(language), false)
                            }
                            // Said before Android's own warning, which every keyboard gets, so it isn't a surprise.
                            if (setup.next == Next.Keyboard) Detail(stringResource(R.string.setup_keyboard_warning))
                            Spacer(Modifier.height(16.dp))
                        }
                    }
                }
                if (page == 4) {
                    // The list's own way on is to pick a model, so leaving without one is the quiet button.
                    if (step == ModelStep.Choose) TextButton(onClick = { modelOfferedNow(); modelDone() },
                        modifier = Modifier.fillMaxWidth().height(52.dp)) { Text(stringResource(R.string.setup_model_later)) }
                    else Button(onClick = modelDone, shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth().height(52.dp)) {
                        Text(stringResource(R.string.setup_model_continue), style = MaterialTheme.typography.titleMedium)
                    }
                } else if (page == 2 && text.isBlank()) {
                    TextButton(onClick = { keyboard?.hide(); go(3) }, modifier = Modifier.align(Alignment.End)) {
                        Text(stringResource(R.string.setup_skip))
                    }
                } else {
                    val next = setup.next
                    Button(onClick = {
                        if (page == 2) { keyboard?.hide(); go(3) }
                        else {
                            when (next) {
                                Next.Microphone, Next.MicrophoneSettings -> ask()
                                Next.Keyboard -> enable()
                                Next.Choose -> choose()
                                Next.Try -> go(if (modelStepNeeded(modelPresent, modelState, modelOffered)) 4 else 2)
                            }
                        }
                    }, shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth().height(52.dp)) {
                        Text(stringResource(if (page == 2) R.string.setup_done else next.label), style = MaterialTheme.typography.titleMedium)
                    }
                }
                Spacer(Modifier.height(16.dp))
            }
        }
    }
}

/** Setup's model step, the one after the microphone and the keyboard, and what Home's card opens: every model there is
 * to download, each with what it writes and its size — nothing comes down before one is picked, and mobile data is
 * asked about first. Then the Hex mark breathes while it goes, one friendly line says where it is and a thin bar how
 * far; a failure is a short human sentence first, its precise reason behind Подробнее. Leaving the step stops
 * nothing: the download is a foreground service with its own notification. */
@Composable
private fun ModelStepContent(step: ModelStep, metered: Boolean, picked: (LocalModel) -> Unit, another: () -> Unit, done: () -> Unit) {
    val context = LocalContext.current
    // The download's notification is part of it, so Android 13+ is asked to show it — the one system dialog in
    // the step, and the download runs all the same when it is refused, followed here.
    var pending by rememberSaveable { mutableStateOf<String?>(null) }
    var pendingMetered by rememberSaveable { mutableStateOf(false) }
    val askNotifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        pending?.let { FluidModelDownload.start(context, pendingMetered, it) }
        pending = null
    }
    fun begin(dir: String, allowMetered: Boolean) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            pending = dir; pendingMetered = allowMetered
            askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else FluidModelDownload.start(context, allowMetered, dir)
    }
    fun pick(model: LocalModel, allowMetered: Boolean) {
        picked(model)
        if (!model.onPhone(context)) begin(model.dir ?: return, allowMetered)
    }
    LaunchedEffect(step) { if (step == ModelStep.Complete) { delay(800); done() } }
    if (step == ModelStep.Choose) {
        // On mobile data a tap asks first, with the size of the very model tapped.
        var asking by rememberSaveable { mutableStateOf<LocalModel?>(null) }
        ModelList { if (metered && !it.onPhone(context)) asking = it else pick(it, false) }
        asking?.let { model ->
            AlertDialog(onDismissRequest = { asking = null }, title = { Text(model.title(context)) },
                text = { Text(stringResource(R.string.setup_model_ask, downloadMb(context, model))) },
                confirmButton = { TextButton(onClick = { asking = null; pick(model, true) }) { Text(stringResource(R.string.setup_model_download)) } },
                dismissButton = { TextButton(onClick = { asking = null }) { Text(stringResource(R.string.home_cancel)) } })
        }
        return
    }
    var details by rememberSaveable { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().padding(top = 44.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        BreathingMark(step !is ModelStep.Failed)
        Spacer(Modifier.height(28.dp))
        // The model by name: the download's own, which a download begun elsewhere may have picked.
        val name = remember(step) { downloadTitle(context) }
        Text(name, fontSize = 26.sp, lineHeight = 31.sp,
            letterSpacing = (-0.5).sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
        Spacer(Modifier.height(10.dp))
        val line = when (step) {
            is ModelStep.Downloading -> stringResource(R.string.setup_model_downloading, megabytes(step.bytes), megabytes(step.of))
            is ModelStep.Failed -> stringResource(step.failure.line)
            ModelStep.Complete -> stringResource(R.string.setup_model_done)
            ModelStep.WaitForWifi -> stringResource(R.string.setup_model_waiting_wifi)
            ModelStep.Preparing, ModelStep.Choose -> stringResource(R.string.setup_model_preparing)
            ModelStep.Verifying -> stringResource(R.string.setup_model_verifying)
        }
        Text(line, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyLarge,
            textAlign = TextAlign.Center)
        Spacer(Modifier.height(20.dp))
        if (step !is ModelStep.Failed) ThinProgress(when (step) {
            is ModelStep.Downloading -> if (step.of > 0) step.bytes.toFloat() / step.of else 0f
            ModelStep.Complete -> 1f
            else -> null
        })
        Spacer(Modifier.height(20.dp))
        if (step is ModelStep.Failed) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = { begin(FluidModelDownload.target, metered) }) { Text(stringResource(R.string.setup_model_retry)) }
                TextButton(onClick = { details = !details }) {
                    Text(stringResource(if (details) R.string.setup_model_hide else R.string.setup_model_details))
                }
            }
            if (details) Text(step.reason, color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center)
        }
        if (step != ModelStep.Complete) TextButton(onClick = another) { Text(stringResource(R.string.setup_model_another)) }
    }
}

/** The models to download, the lightest first: each one's name, what it writes and its size. */
@Composable
private fun ModelList(pick: (LocalModel) -> Unit) {
    val context = LocalContext.current
    val colors = MaterialTheme.colorScheme
    Spacer(Modifier.height(16.dp))
    Heading(stringResource(R.string.setup_model_choose))
    Detail(stringResource(R.string.setup_model_choose_note))
    Spacer(Modifier.height(20.dp))
    Column(Modifier.fillMaxWidth().background(colors.surfaceVariant, RoundedCornerShape(16.dp))) {
        val models = remember { setupModels { ModelSizes.manifest(context, it)?.bytes } }
        models.forEachIndexed { i, model ->
            if (i > 0) HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = colors.outline)
            val here = remember(model) { model.onPhone(context) }
            Row(Modifier.fillMaxWidth().clickable(role = Role.Button) { pick(model) }.heightIn(min = 68.dp)
                .padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(model.title(context), fontWeight = FontWeight.Medium)
                    Text(stringResource(model.detail), color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                }
                Text(if (here) stringResource(R.string.setup_ready) else stringResource(R.string.setup_model_size, downloadMb(context, model)),
                    color = colors.onSurfaceVariant, style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(start = 12.dp))
            }
        }
    }
    Spacer(Modifier.height(16.dp))
}

/** What [model]'s download takes, in megabytes rounded as Settings' list rounds them; a small one to the megabyte. */
private fun downloadMb(context: Context, model: LocalModel): Int {
    val bytes = when (val size = ModelSizes.of(context, model, null)) {
        is ModelSize.Ahead -> size.left ?: size.bytes
        else -> 0L
    }
    return if (bytes < 100_000_000L) ModelSizes.wholeMb(bytes) else ModelSizes.approxMb(bytes)
}

/** The try page: a field with Hex's keyboard up. A first dictation is confirmed. */
@Composable
private fun Practice(text: String, change: (String) -> Unit, setup: Setup, choose: () -> Unit) {
    val keyboard = LocalSoftwareKeyboardController.current
    Spacer(Modifier.height(16.dp))
    Heading(stringResource(R.string.setup_try_title))
    Detail(stringResource(R.string.setup_try_detail))
    Spacer(Modifier.height(20.dp))
    val focus = remember { FocusRequester() }
    OutlinedTextField(value = text, onValueChange = change,
        modifier = Modifier.fillMaxWidth().focusRequester(focus),
        placeholder = { Text(stringResource(R.string.setup_try_hint)) }, minLines = 2, maxLines = 4,
        shape = RoundedCornerShape(12.dp), keyboardOptions = KeyboardOptions(
            capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.None))
    val windowFocused = LocalWindowInfo.current.isWindowFocused
    LaunchedEffect(windowFocused) {
        if (windowFocused) { focus.requestFocus(); keyboard?.show() }
    }
    if (!setup.chosen) TextButton(onClick = choose) { Text(stringResource(R.string.setup_choose_hex)) }
    // The keyboard and this page share Hex's process: a dictation the keyboard put in since the page opened.
    val before = remember { lastDictation.value }
    val last by lastDictation.collectAsState()
    var tried by remember { mutableStateOf(false) }
    LaunchedEffect(last) {
        val dictation = last
        if (dictation != null && dictation !== before && dictation.place == DictationPlace.Keyboard && dictation.insertedMs != null)
            tried = true
    }
    if (tried) {
        Spacer(Modifier.height(16.dp))
        Text(stringResource(R.string.setup_try_done), style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
    }
}

@Composable private fun Heading(text: String) = Text(text, fontSize = 34.sp, lineHeight = 39.sp,
    letterSpacing = (-1).sp, fontWeight = FontWeight.SemiBold)

@Composable private fun Detail(text: String) {
    Spacer(Modifier.height(10.dp))
    Text(text, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyLarge)
}

@Composable
private fun SetupRow(title: String, note: String, ready: Boolean) {
    Row(Modifier.fillMaxWidth().heightIn(min = 76.dp).padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, fontWeight = FontWeight.Medium)
            Text(note, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
        }
        if (ready) Text(stringResource(R.string.setup_ready), color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(start = 12.dp))
    }
}

/** "100% on device", as the welcome page had it. */
@Composable private fun OnDevice() {
    Row(Modifier.height(28.dp).background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(50))
        .padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(painterResource(R.drawable.ic_lock), null, Modifier.size(13.dp))
        Spacer(Modifier.width(6.dp))
        Text(stringResource(R.string.setup_on_device), fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
    }
}

/** The language row's line: what Automatic dictates in and why, or the language chosen in Settings. */
@Composable private fun languageNote(language: PhoneLanguage): String {
    val spoken = language.spoken.label
    val others = language.others.map { it.label }
    return when {
        !language.automatic -> spoken
        language.unsupported != null -> stringResource(R.string.setup_language_unsupported, spoken, language.unsupported)
        others.size >= 2 -> stringResource(R.string.setup_language_first, spoken, stringResource(R.string.setup_language_or, others[0], others[1]))
        others.size == 1 -> stringResource(R.string.setup_language_first, spoken, others[0])
        else -> stringResource(R.string.setup_language_phone, spoken)
    }
}

/** The on-device model's state in a few words, the same in setup and in Dictation: Fluid Speech Pro's files, their
 * size when they are there, and where they go when they are not. */
@Composable internal fun fluidStatus(status: FluidSpeechPro.Status): String = if (status.present)
    stringResource(R.string.dictation_model_present, String.format(java.util.Locale.ROOT, "%.0f MB", status.bytes / 1e6))
else stringResource(R.string.dictation_model_missing)

/** Setup's model row: the chosen model once its files are on the phone, its download running (followed by the step
 * after these), or the line that says the next step is where one is chosen (or that none is on the phone, once that
 * step was left without one). */
@Composable private fun ModelRow(model: LocalModel, present: Boolean, state: FluidModelState, offered: Boolean) {
    val context = LocalContext.current
    val note = when {
        present -> model.title(context)
        state is FluidModelState.Downloading -> stringResource(R.string.dictation_model_progress,
            FluidModelFiles.progress(state.bytes, state.of), FluidModelFiles.percent(state.bytes, state.of))
        state is FluidModelState.WaitingForWifi -> stringResource(R.string.setup_model_waiting_wifi)
        state.active -> stringResource(R.string.dictation_model_checking)
        !offered -> stringResource(R.string.setup_model_next)
        else -> stringResource(R.string.setup_model_none)
    }
    SetupRow(stringResource(R.string.setup_model_row), note, present)
}
