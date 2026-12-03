package ly.anoma.hex.speech

import android.content.Context

/** The recognizer every dictation runs on, whichever made it (the keyboard, Home, the Quick Settings sheet): with
 * Settings › Dictation › Network server switched on, that server while it answers, and whenever it doesn't the
 * phone's own model — the one Settings › Dictation › Model on the phone chose (LocalModel), a long recording reaching it in pieces cut at its
 * pauses. The switch is read as each dictation starts, so turning it changes the next one without restarting the
 * keyboard. */
internal fun speechRecognizer(app: Context): Recognizer = NetworkSpeech(app, PiecewiseDictation(FluidDictation(app)))

/** The model that wrote a dictation, for Labs › Diagnostics' last dictation. */
internal enum class RanOn { Server, Fluid, GigaAm, Whisper }

/** Custom vocabulary as the recognizers' prompt: the terms themselves, as the network server's request takes them. */
internal fun dictationPrompt(vocabulary: List<String>) = vocabulary.takeIf { it.isNotEmpty() }?.joinToString(", ")

/** A dictation shows one note. The 1-minute stop ([recording]) explains words that are missing, so it wins. */
internal fun dictationNote(recording: String?, other: String?) = recording ?: other
