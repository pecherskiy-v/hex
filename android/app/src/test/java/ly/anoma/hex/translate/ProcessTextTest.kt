package ly.anoma.hex.translate

import android.content.Intent
import ly.anoma.hex.keyboard.TranslateLang
import ly.anoma.hex.keyboard.TranslatePair
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The text-selection menu's own logic (ProcessText.kt): what another app's intent hands over, and the pair the menu
 * translates with from the selection's writing and the translator's setting. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ProcessTextTest {
    private fun intent(text: String?, readonly: Boolean? = null) = Intent(ProcessText.ACTION).apply {
        if (text != null) putExtra(ProcessText.EXTRA_TEXT, text)
        if (readonly != null) putExtra(ProcessText.EXTRA_READONLY, readonly)
    }

    @Test fun theIntentCarriesTheSelectionAndWhetherItsFieldTakesAReplacement() {
        assertEquals(Intent.ACTION_PROCESS_TEXT, ProcessText.ACTION)
        assertEquals(Intent.EXTRA_PROCESS_TEXT, ProcessText.EXTRA_TEXT)
        assertEquals(Intent.EXTRA_PROCESS_TEXT_READONLY, ProcessText.EXTRA_READONLY)
        val editable = ProcessText.read(intent("Привет").getCharSequenceExtra(ProcessText.EXTRA_TEXT), null)
        assertEquals(ProcessTextRequest("Привет", editable = true), editable)
        val readonly = ProcessText.read(intent("Hello", readonly = true).getCharSequenceExtra(ProcessText.EXTRA_TEXT),
            intent("Hello", readonly = true).getBooleanExtra(ProcessText.EXTRA_READONLY, false))
        assertEquals(ProcessTextRequest("Hello", editable = false), readonly)
    }

    @Test fun aSelectionIsTrimmedAndAnEmptyOneIsNothingToTranslate() {
        assertEquals(ProcessTextRequest("hello", editable = true), ProcessText.read("  hello\n", readonly = false))
        assertNull(ProcessText.read("", null))
        assertNull(ProcessText.read("   \n\t", null))
        assertNull(ProcessText.read(null, null))
    }

    @Test fun aSelectionIsCutAtTheLimitAndSaysSo() {
        val (kept, cut) = ProcessText.source("x".repeat(ProcessText.MAX_CHARS + 500))
        assertEquals(ProcessText.MAX_CHARS, kept.length)
        assertTrue(cut)
        val (whole, notCut) = ProcessText.source("коротко")
        assertEquals("коротко", whole)
        assertFalse(notCut)
    }

    // The direction.

    @Test fun theWritingOfASelectionTellsRussianFromTheLatinLanguagesAndChinese() {
        assertEquals(Script.Cyrillic, Script.of("Привет, мир"))
        assertEquals(Script.Latin, Script.of("Hello, world"))
        assertEquals(Script.Latin, Script.of("Größe, café, señor"))
        assertEquals(Script.Han, Script.of("你好，世界"))
        assertNull(Script.of("1234 !!!"))
        // Mostly one script wins.
        assertEquals(Script.Cyrillic, Script.of("Привет world"))
        assertEquals(Script.Latin, Script.of("Hello мир"))
    }

    @Test fun withThePairNeverChosenAnythingNotRussianGoesIntoRussianAndRussianIntoEnglish() {
        val start = TranslatePair(TranslateLang.Ru, TranslateLang.En)
        assertEquals(TranslatePair(TranslateLang.En, TranslateLang.Ru), menuPair(start, chosen = false, text = "Hello"))
        assertEquals(TranslatePair(TranslateLang.Ru, TranslateLang.En), menuPair(start, chosen = false, text = "Привет"))
        assertEquals(TranslatePair(TranslateLang.Zh, TranslateLang.Ru), menuPair(start, chosen = false, text = "你好"))
        // Nothing to go by: the keyboard's own pair, into English.
        assertEquals(TranslatePair(TranslateLang.En, TranslateLang.Ru), menuPair(start, chosen = false, text = "1234"))
    }

    @Test fun aChosenPairGivesItsTargetUnlessTheSelectionIsWrittenInThatLanguage() {
        // The person swapped the keyboard's pair to write Russian from English: the menu follows the setting.
        val enRu = TranslatePair(TranslateLang.En, TranslateLang.Ru)
        assertEquals(enRu, menuPair(enRu, chosen = true, text = "Hello"))
        assertEquals(TranslatePair(TranslateLang.Ru, TranslateLang.En), menuPair(enRu, chosen = true, text = "Привет"))
        // German: the pair's languages don't include it, so the target stays and the source is the pair's own.
        assertEquals(TranslatePair(TranslateLang.En, TranslateLang.Ru), menuPair(enRu, chosen = true, text = "Guten Tag"))
        // A pair with German as its target: Cyrillic goes into German, and the Latin text is read as German into Russian.
        val ruDe = TranslatePair(TranslateLang.Ru, TranslateLang.De)
        assertEquals(ruDe, menuPair(ruDe, chosen = true, text = "Привет"))
        assertEquals(TranslatePair(TranslateLang.De, TranslateLang.Ru), menuPair(ruDe, chosen = true, text = "Guten Tag"))
        // Ukrainian shares Russian's script: the menu can't tell the two apart, so the pair's own direction stands
        // whatever was selected.
        val ruUk = TranslatePair(TranslateLang.Ru, TranslateLang.Uk)
        assertEquals(ruUk, menuPair(ruUk, chosen = true, text = "Привет"))
        assertEquals(ruUk, menuPair(ruUk, chosen = true, text = "Доброго дня"))
    }
}
