package ly.anoma.hex.speech

import android.content.Context
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** «Без запасной модели» (LocalModel.None): the person dictates only while the server answers. When it can't be
 * reached, the dictation says so — every time ([SERVER_UNAVAILABLE_NOTE]), never a phone model speaking instead;
 * with no server to ask either, it says there is no model chosen ([NO_FALLBACK_NOTE]). */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "en")
class NoFallbackModelTest {
    private val context: Context = RuntimeEnvironment.getApplication()

    @Before fun clearChoice() {
        context.getSharedPreferences("speech", Context.MODE_PRIVATE).edit().clear().commit()
        LocalModel.write(context, LocalModel.None)
    }

    private fun options(): SpeechOptions = SpeechPreferences(context).options()

    private fun silence(count: Int = 8_000) = ShortArray(count)

    @Test fun anUnreachableServerIsSaidInsteadOfAnyModel() {
        SpeechPreferences(context).networkServer = true
        SpeechPreferences(context).networkChoice = // Loopback with nothing listening: the connection refuses at once, no network wait.
        ServerChoice(ServerProtocol.Http, "127.0.0.1", 1)
        // Through the same road a dictation takes, built fresh as each one is.
        val heard = speechRecognizer(context).decode(silence(), silence().size, options(), 1)
        assertEquals(SERVER_UNAVAILABLE_NOTE, heard.note)
        assertEquals(null, heard.text)
    }

    @Test fun theSayingRepeatsEveryDictationNotOnceADay() {
        SpeechPreferences(context).networkServer = true
        SpeechPreferences(context).networkChoice = // Loopback with nothing listening: the connection refuses at once, no network wait.
        ServerChoice(ServerProtocol.Http, "127.0.0.1", 1)
        val recognizer = speechRecognizer(context)
        repeat(3) { assertEquals(SERVER_UNAVAILABLE_NOTE, recognizer.decode(silence(), silence().size, options(), it.toLong()).note) }
    }

    @Test fun noServerEitherSaysThereIsNoModel() {
        SpeechPreferences(context).networkServer = false
        assertEquals(NO_FALLBACK_NOTE, speechRecognizer(context).decode(silence(), silence().size, options(), 1).note)
    }

    @Test fun theNoneChoiceIsKeptAndFollowsTheNextDictation() {
        assertEquals(LocalModel.None, LocalModel.read(context))
        LocalModel.write(context, LocalModel.Fluid)
        SpeechPreferences(context).networkServer = false
        // Fluid chosen: the fallback is the phone's model again — its files being absent, the dictation says that.
        assertEquals(MODEL_MISSING_NOTE, speechRecognizer(context).decode(silence(), silence().size, options(), 1).note)
    }

    @Test fun aDictationBuiltBeforeTheChoiceSeesNoModelEither() {
        // A FluidDictation already alive reads the choice per decode: None means nothing is on the phone.
        val dictation = FluidDictation(context)
        assertEquals(MODEL_MISSING_NOTE, dictation.decode(silence(), silence().size, options(), 1).note)
    }

    @Test fun noModelIsNeverPresentAndNeverPrepares() {
        SpeechPreferences(context).networkServer = true
        SpeechPreferences(context).networkChoice = // Loopback with nothing listening: the connection refuses at once, no network wait.
        ServerChoice(ServerProtocol.Http, "127.0.0.1", 1)
        val recognizer = speechRecognizer(context)
        assertFalse(recognizer.prepare(options()))
        // Nothing was decoded, so there are no times to report.
        assertEquals(null, recognizer.spent(1))
    }
}
