package ly.anoma.hex.keyboard

import android.app.Activity
import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.text.InputType
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.TextView
import androidx.core.view.children
import ly.anoma.hex.R
import ly.anoma.hex.speech.Microphone
import ly.anoma.hex.speech.SpeechPreferences
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.shadows.AudioDeviceInfoBuilder
import org.robolectric.shadows.ShadowAudioManager
import org.robolectric.util.ReflectionHelpers

/** Settings › Диктовка › Микрофон from the keyboard's menus: a held Enter's Ещё has a Микрофон row under the dictation
 * language and the Hex menu has it after Language, each with the current choice as its value; the page lists the
 * phone's microphone, Automatic and Headset as the devices stand now — the connected headset's name, or "not
 * connected" — with the current one marked, follows the devices while it is open, and a tap keeps the choice and
 * closes the menu as the Language page does, asking nothing of a recording that is already running. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class MicrophoneMenuTest {
    private val context: Context = RuntimeEnvironment.getApplication()
    private lateinit var ime: HexKeyboard
    private val text = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
    private val audio get() = context.getSystemService(AudioManager::class.java)
    private val shadow get() = Shadows.shadowOf(audio)
    private val microphone get() = SpeechPreferences(context).microphone

    @Before fun keyboard() {
        ime = Robolectric.buildService(HexKeyboard::class.java).create().get()
        SpeechPreferences(context).microphone = Microphone.Phone
    }
    @After fun noDevicesLeft() { shadow.setInputDevices(emptyList()); shadow.setAvailableCommunicationDevices(emptyList()) }

    /** The field starts as the IME starts it, so the engine knows what it may suggest in it. */
    private fun field() = ime.engine.startInput(EditorInfo().apply { inputType = text; packageName = context.packageName; fieldId = 1 })
    /** The keys as the IME builds them for the field. */
    private fun build() = KeyboardView(context, ime).also { ime.engine.surface = it; ime.engine.configureTyping() }
    private fun views(view: View): Sequence<View> = sequenceOf(view) +
        ((view as? ViewGroup)?.children?.flatMap(::views) ?: emptySequence())
    private fun menu(view: KeyboardView) = views(view).filterIsInstance<SpeechMenu>().single()
    private fun keys(view: KeyboardView) = views(view).filterIsInstance<KeyPlaneView>().single()
    private fun strip(view: KeyboardView) = views(view).filterIsInstance<StripView>().single()
    /** The page's rows, top to bottom, as TalkBack names each: its label, then its value. */
    private fun rows(view: KeyboardView): List<View> = (menu(view).getChildAt(0) as ViewGroup).children.toList()
    private fun named(view: KeyboardView) = rows(view).map { it.contentDescription.toString() }
    /** Each row's label: its name up to the value. */
    private fun labels(view: KeyboardView) = named(view).map { it.substringBefore(", ") }
    private fun row(view: KeyboardView, described: String) = rows(view).first { it.contentDescription.toString() == described }
    private fun tap(row: View) { row.performClick() }
    /** The strip's title says [text]. */
    private fun titled(view: KeyboardView, text: Int) = views(strip(view)).filterIsInstance<TextView>().any { it.text.toString() == context.getString(text) }

    /** A connected device as Robolectric builds it; [name] is what Android would give it as its product name. */
    private fun device(type: Int, name: String? = null): AudioDeviceInfo {
        val info = AudioDeviceInfoBuilder.newBuilder().setType(type).build()
        if (name != null) ReflectionHelpers.setField(ReflectionHelpers.getField<Any>(info, "mPort"), "mName", name)
        return info
    }
    private fun connect(input: AudioDeviceInfo? = null, communication: AudioDeviceInfo? = null) {
        input?.let { shadow.addInputDevice(it, true) }
        communication?.let { shadow.addAvailableCommunicationDevice(it, true) }
    }
    private fun disconnect(input: AudioDeviceInfo? = null, communication: AudioDeviceInfo? = null) {
        input?.let { shadow.removeInputDevice(it, true) }
        communication?.let { shadow.removeAvailableCommunicationDevice(it, true) }
    }

    @Test fun theMoreMenuHasTheMicrophoneUnderTheDictationLanguageWithTheChoiceAsItsValue() {
        field(); val view = build()
        view.openMoreMenu()
        assertEquals(listOf("Keyboard settings", "Dictation language", "Microphone", "Next keyboard"), labels(view))
        assertEquals("Microphone, Phone microphone", named(view)[2])
        // Settings' choice, whichever it is, is the row's value.
        SpeechPreferences(context).microphone = Microphone.Headset
        view.openMoreMenu()
        assertEquals("Microphone, Headset · not connected", named(view)[2])
    }

    @Test fun theHexMenuHasTheMicrophoneAfterLanguage() {
        field(); val view = build()
        view.openMenu()
        val language = labels(view).indexOf("Language")
        assertTrue(language >= 0)
        assertEquals("Microphone", labels(view)[language + 1])
        assertEquals("Microphone, Phone microphone", named(view)[language + 1])
    }

    @Test fun thePageListsTheThreeChoicesWithTheCurrentOneMarkedAndAPickKeepsItAndClosesTheMenu() {
        field(); val view = build()
        SpeechPreferences(context).microphone = Microphone.Automatic
        view.openMoreMenu(); tap(row(view, "Microphone, Automatic · whatever Android chooses"))
        assertEquals(listOf("Phone microphone", "Automatic · whatever Android chooses, ✓", "Headset · not connected"), named(view))
        assertTrue(titled(view, R.string.microphone))
        // Each row is one focusable thing for TalkBack, named by its label and value.
        assertTrue(rows(view).all { it.isFocusable && it.contentDescription.isNotBlank() })
        tap(row(view, "Headset · not connected"))
        assertEquals(Microphone.Headset, microphone)
        assertFalse(menu(view).visibility == View.VISIBLE); assertTrue(keys(view).visibility == View.VISIBLE)
        // The menus say the new choice; the page marks it.
        view.openMenu()
        assertEquals("Microphone, Headset · not connected", named(view).last { it.startsWith("Microphone") })
        tap(row(view, "Microphone, Headset · not connected"))
        assertEquals(listOf("Phone microphone", "Automatic · whatever Android chooses", "Headset · not connected, ✓"), named(view))
        tap(row(view, "Phone microphone"))
        assertEquals(Microphone.Phone, microphone)
        assertFalse(menu(view).visibility == View.VISIBLE)
    }

    @Test fun theHeadsetRowCarriesTheConnectedHeadsetsNameAndThePageFollowsTheDevices() {
        field(); val view = build()
        val headset = device(AudioDeviceInfo.TYPE_BLUETOOTH_SCO, name = "Sony WH-1000XM4")
        connect(input = headset)
        view.openMenu(); tap(row(view, "Microphone, Phone microphone"))
        // Connected, but no communication device Automatic could ask for: Android's own choice.
        assertEquals(listOf("Phone microphone, ✓", "Automatic · whatever Android chooses", "Headset · Sony WH-1000XM4"), named(view))
        // Android offers it as a communication device while the page is open: Automatic says it would take it.
        val drawn = rows(view)
        connect(communication = headset)
        assertEquals(listOf("Phone microphone, ✓", "Automatic · Sony WH-1000XM4", "Headset · Sony WH-1000XM4"), named(view))
        assertTrue(rows(view).zip(drawn).all { (a, b) -> a !== b })
        // A device that moves no label draws nothing again: the rows stay as they are.
        val kept = rows(view)
        shadow.addOutputDevice(device(AudioDeviceInfo.TYPE_BUILTIN_SPEAKER), true)
        assertTrue(rows(view).zip(kept).all { (a, b) -> a === b })
        // It goes: back to not connected, the choice kept.
        disconnect(input = headset, communication = headset)
        assertEquals(listOf("Phone microphone, ✓", "Automatic · whatever Android chooses", "Headset · not connected"), named(view))
        assertEquals(Microphone.Phone, microphone)
        // A headset Android gives no name: the choice alone, still selectable.
        val wired = device(AudioDeviceInfo.TYPE_WIRED_HEADSET)
        connect(input = wired)
        assertEquals("Headset", named(view)[2])
        tap(row(view, "Headset"))
        assertEquals(Microphone.Headset, microphone)
    }

    @Test fun backReturnsToTheMenuThePageCameFrom() {
        field(); val view = build()
        val more = listOf("Keyboard settings", "Dictation language", "Microphone", "Next keyboard")
        view.openMoreMenu(); tap(row(view, "Microphone, Phone microphone"))
        view.backInMenu()
        assertEquals(more, labels(view))
        // And from there, Back leaves the menu.
        view.backInMenu(); assertFalse(menu(view).visibility == View.VISIBLE)
        view.openMenu()
        val home = labels(view)
        assertTrue(titled(view, R.string.keyboard_menu))
        tap(row(view, "Microphone, Phone microphone"))
        assertTrue(titled(view, R.string.microphone))
        view.backInMenu()
        assertEquals(home, labels(view))
        assertTrue(menu(view).visibility == View.VISIBLE)
    }

    @Test fun theDeviceCallbackGoesWhenTheMenuClosesTheWindowHidesOrTheViewGoes() {
        field(); val view = build()
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        activity.setContentView(view)
        assertTrue(view.isAttachedToWindow)
        view.openMenu(); tap(row(view, "Microphone, Phone microphone"))
        val wired = device(AudioDeviceInfo.TYPE_WIRED_HEADSET)
        connect(input = wired)
        assertEquals("Headset", named(view)[2])
        // The keyboard's window hides (the keyboard dismissed): nothing is followed meanwhile, and it is again as
        // the window shows.
        menu(view).dispatchWindowVisibilityChanged(View.GONE)
        var kept = rows(view)
        disconnect(input = wired)
        assertTrue(rows(view).zip(kept).all { (a, b) -> a === b })
        menu(view).dispatchWindowVisibilityChanged(View.VISIBLE)
        assertEquals("Headset · not connected", named(view)[2])
        // The menu closes: the callback goes with it.
        kept = rows(view)
        view.closeMenu()
        connect(input = wired)
        assertTrue(rows(view).zip(kept).all { (a, b) -> a === b })
        // Open again, followed again; then the view goes: not any more.
        view.openMenu(); tap(row(view, "Microphone, Phone microphone"))
        assertEquals("Headset", named(view)[2])
        disconnect(input = wired)
        assertEquals("Headset · not connected", named(view)[2])
        kept = rows(view)
        (view.parent as ViewGroup).removeView(view)
        assertFalse(view.isAttachedToWindow)
        connect(input = wired)
        assertTrue(rows(view).zip(kept).all { (a, b) -> a === b })
    }

    @Test fun thePageAsksNothingOfThePhoneWhileARecordingRuns() {
        field(); val view = build()
        val headset = device(AudioDeviceInfo.TYPE_BLUETOOTH_SCO, name = "Sony WH-1000XM4")
        connect(input = headset, communication = headset)
        assertTrue(audio.setCommunicationDevice(headset))
        view.openMenu(); tap(row(view, "Microphone, Phone microphone"))
        assertEquals(listOf("Phone microphone, ✓", "Automatic · Sony WH-1000XM4", "Headset · Sony WH-1000XM4"), named(view))
        tap(row(view, "Headset · Sony WH-1000XM4"))
        view.openMenu(); tap(row(view, "Microphone, Headset · Sony WH-1000XM4")); view.backInMenu(); view.closeMenu()
        // The communication device a recording holds is left as it is: the page only reads.
        assertSame(headset, audio.communicationDevice)
        assertEquals(Microphone.Headset, microphone)
    }

    /** A held Enter's menu with its fourth row: at the smallest height turned, the page takes the keys' height, the
     * keyboard's height never moves, and the rows, taller than the page, scroll to the last one's end. */
    @Test @Config(qualifiers = "land")
    fun theMoreMenuScrollsAtTheSmallestHeightTurned() {
        ime.feedback.height = KeyboardHeight.of(KeyboardHeight.MIN)
        field(); val view = build(); layOut(view)
        val height = view.measuredHeight
        view.openMoreMenu(); layOut(view)
        val menu = menu(view)
        assertEquals(keys(view).menuHeight, menu.height)
        assertEquals(height, view.measuredHeight)
        assertEquals(listOf("Keyboard settings", "Dictation language", "Microphone", "Next keyboard"), labels(view))
        val body = menu.getChildAt(0)
        assertTrue(body.height > menu.height)
        menu.scrollTo(0, body.height)
        assertEquals(body.height - menu.height, menu.scrollY)
        assertEquals(body.height, menu.scrollY + menu.height)
        // The rows' heights: the last one whole in the body.
        assertEquals(body.height, rows(view).sumOf { it.height })
    }

    private fun layOut(view: KeyboardView, width: Int = 1080) {
        view.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        view.layout(0, 0, width, view.measuredHeight)
    }
}
