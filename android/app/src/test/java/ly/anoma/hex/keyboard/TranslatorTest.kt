package ly.anoma.hex.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class TranslatorTest {
    private val ruEn = TranslatePair(TranslateLang.Ru, TranslateLang.En)

    @Test fun requestNamesThePairAndModel() {
        val r = OllamaTranslator.request("Привет", ruEn)
        assertEquals("ministral-3:3b", r.getString("model"))
        assertEquals(false, r.getBoolean("stream"))
        val messages = r.getJSONArray("messages")
        assertEquals(true, messages.getJSONObject(0).getString("content").contains("from Russian to English"))
        assertEquals("Привет", messages.getJSONObject(1).getString("content"))
    }

    @Test fun cleanDropsMarkdownAndQuotes() {
        assertEquals("The meeting is at 5:00 PM.", OllamaTranslator.clean("  The meeting is at **5:00 PM**.\n"))
        assertEquals("Hello", OllamaTranslator.clean("\"Hello\""))
        assertEquals("Привет", OllamaTranslator.clean("«Привет»"))
    }

    @Test fun serverFirstThenPhone() {
        val viaServer = ChainTranslator({ _, _ -> "hi" }, { _, _ -> "phone" }).translate("привет", ruEn)
        assertEquals(Translation("hi", TranslatedBy.Server), viaServer)
        val down = ChainTranslator({ _, _ -> throw java.io.IOException("down") }, { _, _ -> "hi" }).translate("привет", ruEn)
        assertEquals(Translation("hi", TranslatedBy.Phone), down)
        val noServer = ChainTranslator(null, { _, _ -> "hi" }).translate("привет", ruEn)
        assertEquals(TranslatedBy.Phone, noServer?.by)
        assertNull(ChainTranslator({ _, _ -> null }, { _, _ -> "" }).translate("привет", ruEn))
        assertNull(ChainTranslator({ _, _ -> "x" }, null).translate("  ", ruEn))
    }

    @Test fun pairCyclesTargetsAndSwaps() {
        assertEquals(TranslateLang.Uk, ruEn.nextTarget().to)
        assertEquals(TranslatePair(TranslateLang.En, TranslateLang.Ru), ruEn.swapped())
        assertEquals("RU→EN", ruEn.label)
        // The target never equals the source.
        var p = TranslatePair(TranslateLang.En, TranslateLang.Zh)
        repeat(20) { p = p.nextTarget(); assert(p.to != p.from) }
    }

    @Test fun sourceIsTextSinceLastTranslation() {
        assertEquals("привет мир", TranslatorText.source("  привет мир ", null))
        assertEquals("как дела", TranslatorText.source("Hello world как дела", "Hello world"))
        assertNull(TranslatorText.source("Hello world ", "Hello world"))
        assertEquals("abc", TranslatorText.source("abc", "missing"))
        assertNull(TranslatorText.source("", null))
    }
}
