package ly.anoma.hex.keyboard

import android.content.Context
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import ly.anoma.hex.R
import ly.anoma.hex.label
import ly.anoma.hex.speech.ConnectedDevices
import ly.anoma.hex.speech.DictationLanguage
import ly.anoma.hex.speech.Microphone
import ly.anoma.hex.speech.SpokenCleanup
import ly.anoma.hex.speech.Style
import ly.anoma.hex.speech.automaticNow
import ly.anoma.hex.speech.headsetNow
import ly.anoma.hex.useInter
import kotlin.math.roundToInt

/** Stays inside the IME window; opening a choice never changes the active editor. */
internal class SpeechMenu(context: Context, private val ime: HexKeyboard, private val paints: KeyPaints,
                          private val title: (String) -> Unit, private val close: () -> Unit) : ScrollView(context) {
    private enum class Page(val title: Int) {
        Home(R.string.keyboard_menu), Style(R.string.keyboard_menu_style), Language(R.string.keyboard_menu_language),
        Microphone(R.string.microphone), Feedback(R.string.keyboard_menu_feedback), Accents(R.string.keyboard_menu_accents),
        Clipboard(R.string.keyboard_menu_clipboard), More(R.string.keyboard_menu_extras),
        NextDictation(R.string.keyboard_menu_next_dictation),
    }
    private val body = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
    private var page = Page.Home
    /** Labs › Keyboard › Clipboard history's page; [direct]: opened from the strip's tool, so going back leaves the menu. */
    private val clipboard = ClipboardPage(context, body, paints, paste = { close(); ime.pasteCopied(it) }, redraw = { show(Page.Clipboard) })
    private var direct = false
    private val prefs get() = ime.preferences
    /** Android's audio service: the connected devices, read for the Microphone page's labels and followed while it shows. */
    private val audioManager = context.getSystemService(AudioManager::class.java)
    /** The connected devices, for the Microphone page's labels: what each choice would listen with now. */
    private val devices = ConnectedDevices(audioManager)
    /** The Microphone page's labels as last drawn: a device coming or going draws it again only when one of them moved. */
    private var microphonePage: List<String>? = null
    /** Whether [deviceChange] is registered: only while the Microphone page is shown and the menu is on screen. */
    private var following = false
    /** The keyboard's window is hidden (the keyboard dismissed): nothing is followed meanwhile. */
    private var windowHidden = false
    private val deviceChange = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>) = devicesChanged()
        override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>) = devicesChanged()
    }
    init { addView(body); isFillViewport = true }
    private fun dp(n: Int) = (resources.displayMetrics.density * n).roundToInt()
    private fun s(id: Int) = context.getString(id)
    private fun more(value: String) = context.getString(R.string.keyboard_menu_more_value, value)
    private fun onOff(on: Boolean) = s(if (on) R.string.keyboard_on else R.string.keyboard_off)
    private val chosen get() = s(R.string.keyboard_menu_chosen)
    /** The Language page opened from the More menu (a held Enter), so going back returns there. */
    private var fromMore = false
    fun home() { fromMore = false; show(Page.Home) }
    fun language() = show(Page.Language)
    /** A held Enter's small menu: the keyboard's own settings, the dictation language and the next keyboard. */
    fun more() { fromMore = true; show(Page.More) }
    fun accents(values: List<String>, pick: (String) -> Unit) {
        page = Page.Accents; title(s(page.title)); body.removeAllViews(); scrollTo(0, 0)
        values.forEach { v -> row(v, "") { pick(v) } }
    }
    /** Automatic with the language it dictates in now, in that language's own name ("Automatic · English"): it
     * follows the keyboard layout or the phone, never the speech, so the menu says which one it is. */
    private fun automatic(): String =
        s(R.string.keyboard_menu_automatic) + " · " + prefs.spoken.label
    /** More characters came from a key, so going back leaves the menu. */
    fun back() {
        if (page == Page.Home || page == Page.More || page == Page.Accents || page == Page.Clipboard && direct) close()
        else if ((page == Page.Language || page == Page.Microphone) && fromMore) show(Page.More) else home()
    }
    /** The menu closed (KeyboardView.closeMenu): the Microphone page's device callback goes with it. */
    fun closed() = followDevices()
    /** The Microphone page says what is connected now, so while it is shown the connected devices are followed and the
     * page is drawn again when a name on it moved. The callback is registered as the page shows and taken back as the
     * page is left ([show]), the menu closes ([closed]), the keyboard's window hides or the view goes: never left
     * behind to draw a page that is not on screen. */
    private fun followDevices() {
        val want = page == Page.Microphone && visibility == VISIBLE && !windowHidden
        if (want == following) return
        if (want) {
            following = true
            runCatching { audioManager?.registerAudioDeviceCallback(deviceChange, Handler(Looper.getMainLooper())) }
        } else stopFollowing()
    }
    private fun stopFollowing() {
        if (!following) return
        following = false
        runCatching { audioManager?.unregisterAudioDeviceCallback(deviceChange) }
    }
    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility); windowHidden = visibility != VISIBLE; followDevices()
    }
    override fun onAttachedToWindow() { super.onAttachedToWindow(); followDevices() }
    override fun onDetachedFromWindow() { super.onDetachedFromWindow(); stopFollowing() }
    /** A device came or went while the Microphone page is shown. Android's first call at the registration lists what is
     * already there: the labels are the page's own, so nothing is drawn again. */
    private fun devicesChanged() {
        if (page != Page.Microphone) return
        if (microphones() != microphonePage) show(Page.Microphone)
    }
    fun clipboardPage(direct: Boolean) {
        this.direct = direct; clipboard.holding = null; clipboard.clearing = false; show(Page.Clipboard)
    }

    /** The Microphone page's labels, in the page's order, from the devices connected now. The Headset's carries the
     * connected headset's own name where Android gives it without a permission (AudioDeviceInfo.productName), the
     * choice alone where it gives none, and "not connected" when there is none — the choice stays, and the phone's
     * microphone is used until one connects. Automatic says which microphone it would take now, as the automatic
     * language says its language: the Bluetooth headset's name, else Android's own choice. */
    private fun microphones(): List<String> {
        val headset = headsetNow(devices.inputs()); val automatic = automaticNow(devices.communication())
        return Microphone.entries.map { choice ->
            when (choice) {
                Microphone.Phone -> s(R.string.microphone_phone)
                Microphone.Automatic -> s(R.string.settings_automatic) + " · " + when {
                    automatic == null -> s(R.string.microphone_android_choice)
                    automatic.name.isEmpty() -> s(R.string.microphone_kind_bluetooth)
                    else -> automatic.name
                }
                Microphone.Headset -> when {
                    headset == null -> s(R.string.microphone_headset) + " · " + s(R.string.microphone_headset_none)
                    headset.name.isEmpty() -> s(R.string.microphone_headset)
                    else -> s(R.string.microphone_headset) + " · " + headset.name
                }
            }
        }
    }
    /** Settings › Диктовка › Микрофон's choice as the menus' row shows it. */
    private fun microphone() = microphones()[prefs.microphone.ordinal]

    private fun show(next: Page) {
        // The Clipboard page redraws in place after a hold, Pin or Clear, and the Microphone page as a device comes or
        // goes: they keep their scroll.
        val again = next == page && (next == Page.Clipboard || next == Page.Microphone)
        page = next; title(s(next.title)); body.removeAllViews(); if (!again) scrollTo(0, 0)
        when (next) {
            Page.Home -> {
                // Labs › Keyboard › Clipboard history; never in a password field.
                if (ime.feedback.clipboardHistory && !ime.engine.secure)
                    row(s(R.string.keyboard_menu_clipboard), s(R.string.keyboard_menu_arrow)) { clipboardPage(direct = false) }
                row(s(R.string.keyboard_menu_style), more(s(prefs.style.label))) { show(Page.Style) }
                row(s(R.string.keyboard_menu_language), more(prefs.language?.label ?: automatic())) { show(Page.Language) }
                // Settings › Диктовка › Микрофон: the choice as the devices stand now.
                row(s(R.string.microphone), more(microphone())) { show(Page.Microphone) }
                row(s(R.string.keyboard_menu_feedback), s(R.string.keyboard_menu_arrow)) { show(Page.Feedback) }
                // Cleanup repairs English, Spanish, German and Norwegian: another language says so rather
                // than an On that would never run (SpokenCleanup.supports).
                if (SpokenCleanup.supports(prefs.spoken.code))
                    row(s(R.string.keyboard_menu_clean), onOff(prefs.clean)) { prefs.clean = !prefs.clean; home() }
                else row(s(R.string.keyboard_menu_clean), s(R.string.keyboard_menu_clean_unavailable)) {}
                // Settings › Dictation › Translate what I say (upstream Hex's row): the next dictation pastes in English or
                // as spoken, for the one dictation only.
                if (prefs.translation && prefs.translatable)
                    row(s(R.string.keyboard_menu_next_dictation),
                        more(s(if (ime.nextEnglish != false) R.string.keyboard_paste_english else R.string.keyboard_paste_spoken))) {
                        show(Page.NextDictation)
                    }
                row(s(R.string.keyboard_menu_translate), onOff(prefs.translation)) {
                    prefs.translation = !prefs.translation; ime.nextEnglish = null; home()
                }
                // Labs › Keyboard › Volume in the Hex menu: Android's own volume panel, as a volume key shows it. The
                // volume stays as it is until the person moves a slider; the keyboard and its field stay open.
                if (ime.feedback.volumeInMenu) row(s(R.string.keyboard_menu_volume), "") { close(); showVolumePanel() }
                // Labs › Keyboard › Voice bar from the Hex menu: the keys collapse into a dictation bar in this field.
                if (ime.feedback.voiceBarFromMenu && !ime.engine.secure)
                    row(s(R.string.voice_only), "") { close(); ime.collapseKeys() }
                // The system's own switcher sits in the navigation bar; this reaches the next keyboard without it.
                row(s(R.string.keyboard_next), "") { close(); ime.nextIme() }
            }
            Page.Feedback -> {
                val f = ime.feedback
                row(s(R.string.keyboard_menu_popups), onOff(f.popups)) { f.popups = !f.popups; show(next) }
                row(s(R.string.keyboard_menu_haptics), onOff(f.haptics)) { f.haptics = !f.haptics; show(next) }
            }
            Page.Style -> Style.entries.forEach { value -> row(s(value.label), if (prefs.style == value) chosen else "") {
                prefs.style = value; home()
            } }
            // Labs › Keyboard › Recent languages first: the last languages picked here lead, after Automatic. Off, the
            // order is fixed and nothing is recorded.
            Page.Language -> {
                val recent = ime.feedback.recentLanguagesFirst
                val languages = if (recent) DictationLanguage.recentFirst(prefs.recentLanguages) else DictationLanguage.entries
                (listOf(null) + languages).forEach { value ->
                    row(value?.label ?: automatic(), if (prefs.language == value) chosen else "") {
                        prefs.language = value; ime.nextEnglish = null
                        if (recent && value != null) prefs.recentLanguages = DictationLanguage.recorded(prefs.recentLanguages, value)
                        close()
                    }
                }
            }
            Page.NextDictation -> listOf(true, false).forEach { english ->
                row(s(if (english) R.string.keyboard_paste_english else R.string.keyboard_paste_spoken),
                    if ((ime.nextEnglish ?: true) == english) chosen else "") {
                    ime.nextEnglish = english; close()
                }
            }
            // Settings › Диктовка › Микрофон: the same three choices as its page in Settings, the current one marked,
            // each as the devices stand now; a tap keeps the choice for the next dictation and closes the menu, as the
            // Language page does. A dictation already recording goes on with the microphone it opened.
            Page.Microphone -> {
                val labels = microphones(); microphonePage = labels
                Microphone.entries.forEach { choice ->
                    row(labels[choice.ordinal], if (prefs.microphone == choice) chosen else "") {
                        prefs.microphone = choice; close()
                    }
                }
            }
            Page.Accents -> Unit
            Page.Clipboard -> clipboard.fill()
            // A held Enter's menu: what the keys themselves can reach without the strip.
            Page.More -> {
                row(s(R.string.keyboard_tool_settings), s(R.string.keyboard_menu_arrow)) { close(); ime.openKeyboardSettings() }
                row(s(R.string.keyboard_menu_dictation_language), more(prefs.language?.label ?: automatic())) { show(Page.Language) }
                // Settings › Диктовка › Микрофон, under the language: the choice as the devices stand now.
                row(s(R.string.microphone), more(microphone())) { show(Page.Microphone) }
                // The system's own switcher sits in the navigation bar; this reaches the next keyboard without it.
                row(s(R.string.keyboard_next), "") { close(); ime.nextIme() }
            }
        }
        followDevices()
    }

    /** Android chooses the stream (media while something plays, else its default), as a volume key would; ADJUST_SAME
     * changes nothing, so it needs no permission or Do Not Disturb access. */
    private fun showVolumePanel() {
        context.getSystemService(AudioManager::class.java)?.adjustSuggestedStreamVolume(
            AudioManager.ADJUST_SAME, AudioManager.USE_DEFAULT_STREAM_TYPE, AudioManager.FLAG_SHOW_UI)
    }

    private fun row(label: String, value: String, click: () -> Unit) {
        val line = LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL; setPadding(dp(16), dp(4), dp(16), dp(4))
            minimumHeight = dp(44); isFocusable = true
            contentDescription = if (value.isEmpty()) label else label + ", " + value.trimEnd(' ', '›')
            setOnClickListener { click() }
        }
        fun text(s: String, weight: Int, color: Int) = TextView(context).apply {
            text = s; setTextSize(TypedValue.COMPLEX_UNIT_DIP, 15f); useInter(weight); includeFontPadding = false
            setTextColor(color); importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        // The rows sit on the board, not on a key: their ink follows the board (dark on a light one,
        // light on a dark one) whatever colour the keys' own labels take.
        line.addView(text(label, 500, paints.boardInk), LinearLayout.LayoutParams(0, -2, 1f))
        line.addView(text(value, 450, paints.boardQuiet))
        body.addView(line)
    }
}
