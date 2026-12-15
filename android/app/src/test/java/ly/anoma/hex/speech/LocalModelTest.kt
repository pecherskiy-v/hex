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

/** Model on the phone: the choice is kept in the "speech" preferences and read back whole; an unknown or missing
 * key is Fluid again. Every model but Fluid starts its life not on the phone. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "en")
class LocalModelTest {
    private val context: Context = RuntimeEnvironment.getApplication()

    @Before fun clearChoice() {
        context.getSharedPreferences("speech", Context.MODE_PRIVATE).edit().clear().commit()
    }

    @Test fun aChoiceIsKeptAndReadBack() {
        LocalModel.entries.forEach { model ->
            LocalModel.write(context, model)
            assertEquals(model, LocalModel.read(context))
        }
    }

    @Test fun theRetiredGigaAmV3ChoiceBecomesV4() {
        // A phone that chose GigaAM v3 CTC before v4 took its place reads as v4, and the key is rewritten to say so;
        // v3's own files, under models/gigaam, are what the cleanup thread removes.
        context.getSharedPreferences("speech", Context.MODE_PRIVATE).edit().putString(LocalModel.PREF, "gigaam").commit()
        assertEquals(LocalModel.GigaAmV4, LocalModel.read(context))
        assertEquals("gigaam-v4", context.getSharedPreferences("speech", Context.MODE_PRIVATE).getString(LocalModel.PREF, null))
        assertEquals(LocalModel.GigaAmV4, LocalModel.read(context))
    }

    @Test fun nothingChosenOrUnknownMeansFluid() {
        assertEquals(LocalModel.Fluid, LocalModel.read(context))
        LocalModel.write(context, LocalModel.WhisperTiny)
        context.getSharedPreferences("speech", Context.MODE_PRIVATE).edit()
            .putString(LocalModel.PREF, "whisper-huge").commit()
        assertEquals(LocalModel.Fluid, LocalModel.read(context))
    }

    @Test fun onlyFluidCouldBeThereFromTheStart() {
        // The models that download have nothing on the phone until they do; Fluid's files are pushed or downloaded
        // by its own card, and the present check here is the files', not the choice's.
        context.getSharedPreferences("speech", Context.MODE_PRIVATE).edit().clear().commit()
        LocalModel.entries.filter { it != LocalModel.Fluid }.forEach { model ->
            assertFalse(model.recognizer.present(context))
        }
        assertTrue(LocalModel.Fluid.recognizer is NemoTdtModel)
    }
}
