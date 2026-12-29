package ly.anoma.hex.speech

import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build

/** Settings › Диктовка › Микрофон: the microphone a dictation listens with. The page's order. */
internal enum class Microphone {
    /** The phone's own microphone, whatever headset is connected: neither a wired nor a USB headset's wins either. */
    Phone,
    /** A connected Bluetooth headset when there is one, else whatever Android chooses — usually a wired headset's
     * microphone. What every dictation did before the setting existed. */
    Automatic,
    /** A connected headset — Bluetooth first, then USB, then wired — else the phone's own microphone. */
    Headset;
}

/** A connected audio device as the choice reads it: Android's AudioDeviceInfo type and id (its port). The name the
 * Microphone page shows is kept apart ([NamedDevice]), as a recording's plan never needs it. */
internal data class MicDevice(val type: Int, val id: Int) {
    val kind get() = headsetKind(type)
}

/** A connected device as the Microphone page names it: [MicDevice] and the name Android gives it — its product name
 * (AudioDeviceInfo.productName, which needs no permission) — or blank where Android gives none: it answers the phone's
 * own model name then, which says nothing of the headset. */
internal data class NamedDevice(val device: MicDevice, val name: String) {
    companion object {
        /** [info] as a [NamedDevice]. */
        fun of(info: AudioDeviceInfo) = NamedDevice(MicDevice(info.type, info.id), nameOf(info))
    }
}

/** Android's own name for [info], or blank where it is empty or the phone's model. */
internal fun nameOf(info: AudioDeviceInfo): String {
    val name = runCatching { info.productName?.toString() }.getOrNull()?.trim().orEmpty()
    return if (name.isEmpty() || name == Build.MODEL) "" else name
}

/** The microphone an input device is: the phone's own ([None]) or a headset's, ranked as the Headset choice prefers them. */
internal enum class HeadsetKind { None, Wired, Usb, Bluetooth }

/** Which kind of headset an AudioDeviceInfo type is: a Bluetooth one over SCO or LE, a USB one (a headset, or a USB
 * audio device such as a dongle with a microphone on it), a wired one, or none of these. */
internal fun headsetKind(type: Int): HeadsetKind = when (type) {
    AudioDeviceInfo.TYPE_BLUETOOTH_SCO, AudioDeviceInfo.TYPE_BLE_HEADSET -> HeadsetKind.Bluetooth
    AudioDeviceInfo.TYPE_USB_HEADSET, AudioDeviceInfo.TYPE_USB_DEVICE -> HeadsetKind.Usb
    AudioDeviceInfo.TYPE_WIRED_HEADSET -> HeadsetKind.Wired
    else -> HeadsetKind.None
}

/** The Headset choice's pick among the connected input devices: Bluetooth first, then USB, then wired, the first of that kind
 * in Android's order; null when no headset is connected — the phone's own microphone. */
internal fun pickHeadset(inputs: List<MicDevice>): MicDevice? {
    val best = inputs.maxOfOrNull { it.kind }?.takeIf { it != HeadsetKind.None } ?: return null
    return inputs.first { it.kind == best }
}

/** The Headset choice's connected headset now — the pick's own entry, with its name — or null: none is, and the
 * phone's microphone is used until one connects. */
internal fun headsetNow(inputs: List<NamedDevice>): NamedDevice? {
    val pick = pickHeadset(inputs.map { it.device }) ?: return null
    return inputs.first { it.device == pick }
}

/** The Bluetooth communication device Automatic would ask for now, with its name, or null: there is none, and what
 * it takes is Android's own choice. */
internal fun automaticNow(communication: List<NamedDevice>): NamedDevice? =
    communication.firstOrNull { it.device.kind == HeadsetKind.Bluetooth }

/** The devices connected now as Android lists them, with the names it gives them: what the Microphone page says of the
 * choices. Refused by Android: an empty list, as if nothing were connected. */
internal class ConnectedDevices(private val audio: AudioManager?) {
    fun inputs(): List<NamedDevice> = runCatching { audio?.getDevices(AudioManager.GET_DEVICES_INPUTS)?.toList().orEmpty() }
        .getOrDefault(emptyList()).map { NamedDevice.of(it) }
    fun communication(): List<NamedDevice> = runCatching { audio?.availableCommunicationDevices.orEmpty() }
        .getOrDefault(emptyList()).map { NamedDevice.of(it) }
}

/** What a recording asks Android for: the communication device to set ([communication], null for none) and the input
 * device the record is to prefer ([preferred], null: Android's own choice). A Bluetooth communication device is a link
 * that takes time to come up: the recording waits for it ([waitsLink]) once Android took the request. */
internal data class MicPlan(val communication: MicDevice?, val preferred: MicDevice?) {
    val waitsLink get() = communication?.kind == HeadsetKind.Bluetooth
    companion object {
        /** Nothing asked of Android: it chooses. */
        val None = MicPlan(null, null)
    }
}

/** The plan for [setting] from the input devices and the communication devices Android lists now. Phone prefers the
 * built-in microphone and sets no communication device. Automatic is what every dictation did before: the first
 * Bluetooth communication device and its input, nothing when there is none. Headset takes the pick above: a
 * Bluetooth headset as Automatic's, a USB or wired one preferred alone, and the phone's microphone when none is. */
internal fun micPlan(setting: Microphone, inputs: List<MicDevice>, communication: List<MicDevice>): MicPlan {
    val bluetoothInput = inputs.firstOrNull { it.kind == HeadsetKind.Bluetooth }
    val bluetoothCommunication = communication.firstOrNull { it.kind == HeadsetKind.Bluetooth }
    val phone = inputs.firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_MIC }
    return when (setting) {
        Microphone.Phone -> MicPlan(null, phone)
        Microphone.Automatic -> bluetoothCommunication?.let { MicPlan(it, bluetoothInput) } ?: MicPlan.None
        Microphone.Headset -> when (val headset = pickHeadset(inputs)) {
            null -> MicPlan(null, phone)
            // A Bluetooth headset without a communication device to ask for (Android lists none): its input is
            // preferred, and nothing waits for a link nobody asked for.
            else -> MicPlan(bluetoothCommunication?.takeIf { headset.kind == HeadsetKind.Bluetooth }, headset)
        }
    }
}

/** How long a recording waits for a Bluetooth headset's link before it counts as started. */
internal const val LINK_WAIT_MS = 1_500L
/** How often it looks. */
internal const val LINK_POLL_MS = 25L

/** The wait for a Bluetooth link before a recording counts as started ([MicCapture.record]): [linkUp] is asked at every
 * poll until it holds ([Ready]), the dictation is finished or discarded meanwhile ([Stopped]) or [timeoutMs] pass
 * ([TimedOut]: the recording goes on with what there is). [each] runs at every poll — there the recorder drains what
 * it read from the microphone it is not waiting for. The waiting thread is the recorder's: ✓ and ✕ stay responsive
 * because nothing waits on the main thread, only [stopped] is asked. */
internal class LinkWait(private val now: () -> Long, private val sleep: (Long) -> Unit,
                        private val timeoutMs: Long = LINK_WAIT_MS, private val pollMs: Long = LINK_POLL_MS) {
    enum class Outcome { Ready, Stopped, TimedOut }

    fun await(linkUp: () -> Boolean, stopped: () -> Boolean, each: () -> Unit = {}): Outcome {
        val until = now() + timeoutMs
        while (true) {
            each()
            if (stopped()) return Outcome.Stopped
            if (linkUp()) return Outcome.Ready
            val left = until - now()
            if (left <= 0) return Outcome.TimedOut
            sleep(minOf(pollMs, left))
        }
    }
}

/** The phone's communication device and the record's own route, as [MicRoute] drives them: Android's (MicCapture)
 * or a test's. */
internal interface RouteAudio {
    /** The input devices connected now. */
    fun inputs(): List<MicDevice>
    /** The communication devices Android offers now. */
    fun communication(): List<MicDevice>
    /** Asks for [device] as the communication device: whether Android took it. */
    fun setCommunication(device: MicDevice): Boolean
    fun clearCommunication()
    /** The communication device Android has now, null for none. */
    fun communicationNow(): MicDevice?
    /** Prefers [device] as the record's input. */
    fun prefer(device: MicDevice)
    /** Where the record's audio really comes from now; null while it says nothing of its route. */
    fun routed(): MicDevice?
}

/** A recording's microphone route: the plan asked of Android for the setting, the wait for a Bluetooth link, and the
 * communication device cleared exactly when setting it succeeded — however the recording ends. A set that fails or
 * throws leaves nothing to clear. */
internal class MicRoute(private val audio: RouteAudio, private val wait: LinkWait) {
    /** Whether Android took our request for a communication device: the one thing [close] takes back. */
    var communicationSet = false
        private set

    /** Settings › Диктовка › Микрофон, asked of Android from the devices connected now. */
    fun apply(setting: Microphone): MicPlan {
        val plan = micPlan(setting, audio.inputs(), audio.communication())
        plan.communication?.let { communicationSet = runCatching { audio.setCommunication(it) }.getOrDefault(false) }
        plan.preferred?.let { runCatching { audio.prefer(it) } }
        return plan
    }

    /** The link's wait, when the plan asked for one and Android took it; [Ready] at once otherwise. */
    fun awaitLink(plan: MicPlan, stopped: () -> Boolean, each: () -> Unit = {}): LinkWait.Outcome =
        if (communicationSet && plan.waitsLink) wait.await(linkUp = { linkUp(plan) }, stopped = stopped, each = each)
        else LinkWait.Outcome.Ready

    /** The link is up once the record's audio really comes from the headset. Android's own word on the communication
     * device counts only while the record says nothing of its route: the word may answer the request before the link
     * is up, and it never stands against a route the record does report. */
    private fun linkUp(plan: MicPlan): Boolean {
        val routed = runCatching(audio::routed).getOrNull()
        return if (routed != null) routed.kind == HeadsetKind.Bluetooth else audio.communicationNow() == plan.communication
    }

    /** Takes the communication device back if we set one. Called on every exit path. */
    fun close() {
        if (!communicationSet) return
        communicationSet = false
        runCatching { audio.clearCommunication() }
    }
}
