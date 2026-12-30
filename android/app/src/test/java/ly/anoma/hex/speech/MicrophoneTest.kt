package ly.anoma.hex.speech

import android.content.Context
import android.media.AudioDeviceInfo
import androidx.test.core.app.ApplicationProvider
import ly.anoma.hex.speech.HeadsetKind.Bluetooth
import ly.anoma.hex.speech.HeadsetKind.Usb
import ly.anoma.hex.speech.HeadsetKind.Wired
import ly.anoma.hex.speech.LinkWait.Outcome
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.AudioDeviceInfoBuilder
import org.robolectric.util.ReflectionHelpers

/** Settings › Диктовка › Микрофон: Гарнитура's pick among the connected devices, the plan each choice asks of Android,
 * the Bluetooth link's wait, and the communication device cleared exactly when it was set, on every exit path. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class MicrophoneTest {
    private fun device(type: Int, id: Int) = MicDevice(type, id)
    private val phone = device(AudioDeviceInfo.TYPE_BUILTIN_MIC, 1)
    private val wired = device(AudioDeviceInfo.TYPE_WIRED_HEADSET, 2)
    private val usb = device(AudioDeviceInfo.TYPE_USB_HEADSET, 3)
    private val dongle = device(AudioDeviceInfo.TYPE_USB_DEVICE, 4)
    private val sco = device(AudioDeviceInfo.TYPE_BLUETOOTH_SCO, 5)
    private val ble = device(AudioDeviceInfo.TYPE_BLE_HEADSET, 6)
    private val speaker = device(AudioDeviceInfo.TYPE_BUILTIN_SPEAKER, 7)

    @Test fun theKindsOfDevices() {
        assertEquals(Bluetooth, sco.kind); assertEquals(Bluetooth, ble.kind)
        assertEquals(Usb, usb.kind); assertEquals(Usb, dongle.kind)
        assertEquals(Wired, wired.kind)
        assertEquals(HeadsetKind.None, phone.kind); assertEquals(HeadsetKind.None, speaker.kind)
        assertEquals(HeadsetKind.None, headsetKind(AudioDeviceInfo.TYPE_TELEPHONY))
    }

    @Test fun headsetPrefersBluetoothThenUsbThenWiredTheFirstOfItsKind() {
        assertEquals(wired, pickHeadset(listOf(phone, wired)))
        assertEquals(usb, pickHeadset(listOf(wired, phone, usb)))
        // A USB audio device (a dongle with a microphone on it) is USB too; of a kind, Android's first is taken.
        assertEquals(dongle, pickHeadset(listOf(phone, dongle)))
        assertEquals(dongle, pickHeadset(listOf(dongle, usb)))
        assertEquals(usb, pickHeadset(listOf(usb, dongle)))
        assertEquals(sco, pickHeadset(listOf(wired, usb, sco, ble)))
        assertEquals(ble, pickHeadset(listOf(ble)))
    }

    @Test fun headsetWithNoneConnectedIsThePhones() {
        assertNull(pickHeadset(emptyList()))
        assertNull(pickHeadset(listOf(phone, speaker)))
    }

    /** The keyboard menu's Microphone page: the Headset row's headset is the pick's own entry, with its name, and
     * Automatic's is the Bluetooth communication device it would ask for now. */
    @Test fun thePageNamesTheHeadsetsPickAndAutomaticsBluetoothDevice() {
        val sony = NamedDevice(sco, "Sony WH-1000XM4"); val wiredNameless = NamedDevice(wired, ""); val pixel = NamedDevice(phone, "Pixel 7")
        assertEquals(sony, headsetNow(listOf(pixel, wiredNameless, sony)))
        assertEquals(wiredNameless, headsetNow(listOf(wiredNameless, pixel)))
        assertNull(headsetNow(listOf(pixel))); assertNull(headsetNow(emptyList()))
        assertEquals(sony, automaticNow(listOf(pixel, sony)))
        // A wired headset is no communication device: Automatic leaves the choice to Android.
        assertNull(automaticNow(listOf(wiredNameless))); assertNull(automaticNow(emptyList()))
    }

    /** A device's name is Android's product name (no permission needed) — never the phone's own model, which is what
     * Android answers where it has no name. */
    @Test fun aDevicesNameIsAndroidsProductNameNeverThePhonesOwnModel() {
        val info = AudioDeviceInfoBuilder.newBuilder().setType(AudioDeviceInfo.TYPE_BLUETOOTH_SCO).build()
        assertEquals("", NamedDevice.of(info).name)
        ReflectionHelpers.setField(ReflectionHelpers.getField<Any>(info, "mPort"), "mName", "  Sony WH-1000XM4 ")
        assertEquals(NamedDevice(MicDevice(AudioDeviceInfo.TYPE_BLUETOOTH_SCO, info.id), "Sony WH-1000XM4"), NamedDevice.of(info))
    }

    @Test fun thePhoneChoicePrefersTheBuiltInMicrophoneAndAsksForNoCommunicationDevice() {
        assertEquals(MicPlan(null, phone), micPlan(Microphone.Phone, listOf(wired, phone, sco), listOf(sco, phone)))
        // No built-in microphone listed (a phone that says nothing of its devices): Android chooses, still no communication device.
        assertEquals(MicPlan(null, null), micPlan(Microphone.Phone, listOf(wired), listOf(sco)))
    }

    @Test fun automaticIsWhatEveryDictationDidBefore() {
        assertEquals(MicPlan(ble, sco), micPlan(Microphone.Automatic, listOf(phone, sco), listOf(phone, ble)))
        assertEquals(MicPlan.None, micPlan(Microphone.Automatic, listOf(phone, wired), listOf(phone)))
        // A Bluetooth input with no communication device to ask for: nothing is set, as before.
        assertEquals(MicPlan.None, micPlan(Microphone.Automatic, listOf(sco), emptyList()))
    }

    @Test fun theHeadsetChoiceTakesThePick() {
        assertEquals(MicPlan(sco, ble), micPlan(Microphone.Headset, listOf(phone, wired, ble), listOf(sco, phone)))
        assertEquals(MicPlan(null, usb), micPlan(Microphone.Headset, listOf(phone, usb, wired), listOf(phone)))
        assertEquals(MicPlan(null, dongle), micPlan(Microphone.Headset, listOf(phone, dongle), listOf(phone)))
        assertEquals(MicPlan(null, wired), micPlan(Microphone.Headset, listOf(phone, wired), emptyList()))
        assertEquals(MicPlan(null, phone), micPlan(Microphone.Headset, listOf(phone), emptyList()))
        // Nothing connected at all, no phone microphone in the list either: Android chooses.
        assertEquals(MicPlan.None, micPlan(Microphone.Headset, emptyList(), emptyList()))
    }

    @Test fun onlyABluetoothCommunicationDeviceWaitsForALink() {
        assertTrue(MicPlan(sco, ble).waitsLink)
        assertFalse(MicPlan(null, usb).waitsLink)
        assertFalse(MicPlan(null, phone).waitsLink)
        // A Bluetooth headset Android offers no communication device for: its input is preferred, nobody waits.
        assertFalse(micPlan(Microphone.Headset, listOf(ble), emptyList()).waitsLink)
    }

    /** A clock the wait asks and moves itself, as the recorder's thread would. */
    private class Clock(var time: Long = 0L) {
        val slept = mutableListOf<Long>()
        fun now() = time
        fun sleep(ms: Long) { slept.add(ms); time += ms }
        fun wait(timeoutMs: Long = LINK_WAIT_MS) = LinkWait(::now, ::sleep, timeoutMs)
    }

    @Test fun theWaitEndsOnceTheLinkIsUp() {
        val clock = Clock()
        var polls = 0
        val outcome = clock.wait().await(linkUp = { clock.time >= 400 }, stopped = { false }, each = { polls++ })
        assertEquals(Outcome.Ready, outcome)
        assertEquals(400L, clock.time)
        // Asked at every poll from the first, and never slept past the moment it held.
        assertEquals(17, polls)
        assertTrue(clock.slept.all { it == LINK_POLL_MS })
    }

    @Test fun theWaitGivesUpAfterItsTimeoutWithWhatThereIs() {
        val clock = Clock()
        var polls = 0
        val outcome = clock.wait().await(linkUp = { false }, stopped = { false }, each = { polls++ })
        assertEquals(Outcome.TimedOut, outcome)
        assertEquals(LINK_WAIT_MS, clock.time)
        assertEquals(61, polls)
    }

    @Test fun theWaitEndsAtOnceWhenTheDictationIsFinishedOrDiscarded() {
        val clock = Clock()
        val outcome = clock.wait().await(linkUp = { false }, stopped = { clock.time >= 100 })
        assertEquals(Outcome.Stopped, outcome)
        assertEquals(100L, clock.time)
        // ✓ or ✕ before the first poll: nothing is asked of the link, nothing is slept.
        val early = Clock()
        var asked = 0
        assertEquals(Outcome.Stopped, early.wait().await(linkUp = { asked++; false }, stopped = { true }))
        assertEquals(0, asked); assertTrue(early.slept.isEmpty())
    }

    /** The phone as the route drives it: every call written down, the devices it lists, and what setting takes. */
    private class FakeRoute(var accepts: Boolean = true, var throws: Boolean = false) : RouteAudio {
        var inputs = listOf<MicDevice>()
        var communication = listOf<MicDevice>()
        var current: MicDevice? = null
        var routed: MicDevice? = MicDevice(AudioDeviceInfo.TYPE_BUILTIN_MIC, 1)
        val cleared = mutableListOf<Unit>()
        val preferred = mutableListOf<MicDevice>()
        val set = mutableListOf<MicDevice>()
        override fun inputs() = inputs
        override fun communication() = communication
        override fun setCommunication(device: MicDevice): Boolean { set.add(device); if (throws) throw IllegalStateException("refused"); return accepts }
        override fun clearCommunication() { cleared.add(Unit) }
        override fun communicationNow() = current
        override fun prefer(device: MicDevice) { preferred.add(device) }
        override fun routed() = routed
    }

    private fun route(audio: FakeRoute, clock: Clock = Clock()) = MicRoute(audio, clock.wait())

    @Test fun aBluetoothPlanSetsTheCommunicationDevicePrefersTheHeadsetAndIsClearedOnceOnTheWayOut() {
        val audio = FakeRoute().apply { inputs = listOf(phone, ble); communication = listOf(sco, phone); routed = ble }
        val clock = Clock()
        val route = route(audio, clock)
        val plan = route.apply(Microphone.Headset)
        assertEquals(MicPlan(sco, ble), plan)
        assertEquals(listOf(sco), audio.set)
        assertEquals(listOf(ble), audio.preferred)
        // The record already hears the headset: the wait is over at its first poll, before any sleep.
        assertEquals(Outcome.Ready, route.awaitLink(plan, stopped = { false }).also { assertEquals(0L, clock.time) })
        assertTrue(route.communicationSet)
        route.close(); route.close()
        assertEquals(1, audio.cleared.size)
        assertFalse(route.communicationSet)
    }

    @Test fun aSetAndroidRefusedLeavesNothingToClear() {
        for (refusal in listOf(FakeRoute(accepts = false), FakeRoute(throws = true))) {
            refusal.apply { inputs = listOf(phone, ble); communication = listOf(sco) }
            val route = route(refusal)
            val plan = route.apply(Microphone.Headset)
            assertEquals(MicPlan(sco, ble), plan)
            assertEquals(listOf(sco), refusal.set)
            assertEquals(listOf(ble), refusal.preferred)
            assertFalse(route.communicationSet)
            // Nobody waits for a link nobody managed to ask for: the recording goes on with what there is.
            assertEquals(Outcome.Ready, route.awaitLink(plan, stopped = { false }))
            route.close()
            assertTrue(refusal.cleared.isEmpty())
        }
    }

    @Test fun thePhoneAndWiredPlansSetNoCommunicationDeviceAndClearNothing() {
        val phoneRoute = FakeRoute().apply { inputs = listOf(phone, wired); communication = listOf(sco, phone) }
        val route = route(phoneRoute)
        val plan = route.apply(Microphone.Phone)
        assertNull(plan.communication)
        assertEquals(listOf(phone), phoneRoute.preferred)
        assertEquals(Outcome.Ready, route.awaitLink(plan, stopped = { false }))
        route.close(); assertTrue(phoneRoute.cleared.isEmpty())
        val audio = FakeRoute().apply { inputs = listOf(phone, usb); communication = listOf(usb) }
        val usbRoute = route(audio)
        val usbPlan = usbRoute.apply(Microphone.Headset)
        assertEquals(MicPlan(null, usb), usbPlan)
        assertEquals(Outcome.Ready, usbRoute.awaitLink(usbPlan, stopped = { false }))
        usbRoute.close(); assertTrue(audio.cleared.isEmpty())
    }

    @Test fun theLinkIsTheRecordsOwnRouteNotAndroidsWordAlone() {
        val audio = FakeRoute().apply { inputs = listOf(phone, ble); communication = listOf(sco) }
        val clock = Clock()
        val route = route(audio, clock)
        val plan = route.apply(Microphone.Headset)
        // Android says the communication device is the chosen one while the record still hears the phone: not up.
        audio.current = sco
        var outcome = route.awaitLink(plan, stopped = { clock.time >= 200 })
        assertEquals(Outcome.Stopped, outcome)
        assertEquals(200L, clock.time)
        // The record's route reaches the headset: up, at once.
        clock.time = 0; audio.routed = ble
        outcome = route.awaitLink(plan, stopped = { false })
        assertEquals(Outcome.Ready, outcome); assertEquals(0L, clock.time)
        // A record that says nothing of its route: Android's word counts then.
        clock.time = 0; audio.routed = null; audio.current = null
        assertEquals(Outcome.TimedOut, route.awaitLink(plan, stopped = { false }))
        assertEquals(LINK_WAIT_MS, clock.time)
        clock.time = 0; audio.current = sco
        assertEquals(Outcome.Ready, route.awaitLink(plan, stopped = { false }))
        assertEquals(0L, clock.time)
        route.close()
        assertEquals(1, audio.cleared.size)
    }

    @Test fun theWaitDrainsTheWrongMicrophoneAtEveryPoll() {
        val audio = FakeRoute().apply { inputs = listOf(phone, ble); communication = listOf(sco) }
        val clock = Clock()
        val route = route(audio, clock)
        val plan = route.apply(Microphone.Headset)
        var drained = 0
        route.awaitLink(plan, stopped = { false }, each = { drained++ })
        assertEquals(61, drained)
        route.close()
    }

    @Test fun thePreferenceIsThePhonesMicrophoneByDefaultAndKeepsEachChoice() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = SpeechPreferences(context)
        assertEquals(Microphone.Phone, prefs.microphone)
        for (choice in Microphone.entries) {
            prefs.microphone = choice
            assertEquals(choice, SpeechPreferences(context).microphone)
        }
        // A name an older Hex doesn't know is the default, not a crash.
        context.getSharedPreferences("speech", Context.MODE_PRIVATE).edit().putString("microphone", "Throat").commit()
        assertEquals(Microphone.Phone, SpeechPreferences(context).microphone)
    }
}
