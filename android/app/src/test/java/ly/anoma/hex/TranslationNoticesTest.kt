package ly.anoma.hex

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.security.MessageDigest
import javax.xml.parsers.DocumentBuilderFactory

/** What Google asks of an app that translates with ML Kit, as this app carries it: the official
 * "powered by Google Translate" badge, unaltered, at every density; the "Translate with Google" name of the
 * translation in both of the app's languages; Google's disclaimer in the credits; what ML Kit sends to Google,
 * as the privacy policy tells it in both languages. */
class TranslationNoticesTest {
    private fun module(): File {
        var dir: File? = File(System.getProperty("user.dir"))
        repeat(6) {
            val res = File(dir!!, "src/main/res")
            if (File(res, "values/strings.xml").isFile) return res.parentFile.parentFile.parentFile
            dir = dir.parentFile
        }
        throw IllegalStateException("cannot find src/main/res from ${System.getProperty("user.dir")}")
    }

    /** A PNG's IHDR: its width and height. */
    private fun pngSize(file: File): Pair<Int, Int> {
        val bytes = file.readBytes()
        assertTrue("${file.path} is a PNG", bytes.copyOfRange(0, 8).contentEquals(byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)))
        fun be(at: Int) = ((bytes[at].toInt() and 0xFF) shl 24) or ((bytes[at + 1].toInt() and 0xFF) shl 16) or
            ((bytes[at + 2].toInt() and 0xFF) shl 8) or (bytes[at + 3].toInt() and 0xFF)
        return be(16) to be(20)
    }

    private fun md5(file: File) = MessageDigest.getInstance("MD5").digest(file.readBytes()).joinToString("") { "%02x".format(it) }

    @Test fun theOfficialBadgeIsInAllThreeDensitiesUnchanged() {
        // Google's archive: "powered by Google Translate" (regular, 176 × 16 at 1x) and "translated by Google" /
        // "Google" (short, 122 × 16), in Google's colours for a light keyboard and white for a dark one, each
        // at 1x, 2x and 3x as mdpi, xhdpi and xxhdpi. The files are the archive's own: their bytes are checked.
        val official = mapOf(
            "mdpi" to mapOf("google_translate_color_regular" to "409dff703f1c36039e68c2c582c2c94d", "google_translate_color_short" to "79169fb28ae9ec58a1e8e813e48efe47",
                "google_translate_white_regular" to "b2f240a96fe42ab024804d1a3f27db6a", "google_translate_white_short" to "09e8cf62eec26efb8da7518216a2912e"),
            "xhdpi" to mapOf("google_translate_color_regular" to "6c29406822359d40522a3e45ec3272d8", "google_translate_color_short" to "b09d311d4a1aefea55fdff401c9a9bac",
                "google_translate_white_regular" to "17250306a8c3c4c79a075610fb0264bb", "google_translate_white_short" to "4f1e04a043326729349987b80ca8fa15"),
            "xxhdpi" to mapOf("google_translate_color_regular" to "1736d466f064267248b1953c18406ebe", "google_translate_color_short" to "c8e4cf27896ede3591abdf06134a92a0",
                "google_translate_white_regular" to "055d422ffa8482b46ab17c03ef7f8dbe", "google_translate_white_short" to "4c45fa2d338e86f1166eb66be964db4f"))
        val scale = mapOf("mdpi" to 1, "xhdpi" to 2, "xxhdpi" to 3)
        val res = File(module(), "src/main/res")
        for ((density, files) in official) {
            val dir = File(res, "drawable-$density")
            assertTrue("$density has no drawables", dir.isDirectory)
            for ((name, sum) in files) {
                val file = File(dir, "$name.png")
                assertTrue("$name is missing at $density", file.isFile)
                assertEquals("$name at $density is not Google's own file", sum, md5(file))
                val base = if (name.endsWith("regular")) 176 to 16 else 122 to 16
                assertEquals("$name at $density", base.first * scale.getValue(density) to base.second * scale.getValue(density), pngSize(file))
            }
        }
    }

    /** Every <string> of one values file by name. */
    private fun strings(file: File): Map<String, String> {
        val root = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file).documentElement
        val entries = mutableMapOf<String, String>()
        for (i in 0 until root.childNodes.length) {
            val node = root.childNodes.item(i)
            if (node.nodeName == "string") entries[node.attributes.getNamedItem("name").nodeValue] = node.textContent
        }
        return entries
    }

    @Test fun theTranslationsNameIsGooglesInBothLanguagesAndTheBadgesNameIsGoogles() {
        val res = File(module(), "src/main/res")
        val english = strings(File(res, "values/strings.xml"))
        val russian = strings(File(res, "values-ru/strings.xml"))
        assertEquals("Translate with Google", english["translator_button_google"])
        assertEquals("Перевести с помощью Google", russian["translator_button_google"])
        // The badge's own name for screen readers is Google's phrase, the same in both.
        assertEquals("Powered by Google Translate", english["translator_attribution_full"])
        assertEquals("Powered by Google Translate", russian["translator_attribution_full"])
        // No plain text stands in for the badge any more.
        assertTrue("translator_attribution_short" !in english && "translator_attribution_short" !in russian)
    }

    /** Google's disclaimer, verbatim and in capitals. */
    private val disclaimer = "THIS SERVICE MAY CONTAIN TRANSLATIONS POWERED BY GOOGLE. GOOGLE DISCLAIMS ALL WARRANTIES RELATED TO THE " +
        "TRANSLATIONS, EXPRESS OR IMPLIED, INCLUDING ANY WARRANTIES OF ACCURACY, RELIABILITY, AND ANY IMPLIED WARRANTIES OF " +
        "MERCHANTABILITY, FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT."

    /** A text with its line breaks and runs of spaces made single spaces, as a screen would join them. */
    private fun joined(text: String) = text.replace(Regex("\\s+"), " ").trim()

    @Test fun theCreditsCarryGooglesDisclaimerVerbatim() {
        val credits = File(module(), "src/main/assets/licenses/credits.txt").readText()
        assertTrue("credits.txt lacks Google's disclaimer", joined(credits).contains(disclaimer))
        // And it speaks of ML Kit: whose translation it is, that the text stays on the phone, and where the models come from.
        assertTrue(credits.contains("Google ML Kit Translation"))
        assertTrue(credits.contains("is not sent to Google"))
        assertTrue(credits.contains("downloaded from Google's servers"))
    }

    /** The privacy policy's translation sections: the text stays on the phone, and what ML Kit does send — Google's
     * own list, from its data disclosure — is told in full, in English and in Russian. */
    @Test fun thePrivacyPolicyTellsWhatMlKitSendsInBothLanguages() {
        val policy = File(module().parentFile, "play/policy/privacy-policy.txt").readText()
        val english = policy.substringAfter("\nTranslation\n").substringBefore("\nПеревод\n")
        val russian = policy.substringAfter("\nПеревод\n").substringBefore("\nFeedback you send\n")
        for (text in listOf(english, russian)) assertTrue(text.contains("Google ML Kit Translation"))

        for (phrase in listOf("is not sent to Google", "phone's model and manufacturer", "Android version, Hex's name and version",
            "installation ID that doesn't identify you", "the languages you chose, and errors and performance", "HTTPS",
            "doesn't pass them to third parties", "downloaded from Google's servers", "https://developers.google.com/ml-kit/terms",
            "https://cloud.google.com/translate/attribution"))
            assertTrue("English policy lacks: $phrase", joined(english).contains(phrase))
        assertTrue(joined(english).contains(disclaimer))

        for (phrase in listOf("в Google не отправляется", "модель и производителя телефона", "название и версию Hex",
            "идентификатор установки, по которому вас нельзя узнать", "выбранные языки, ошибки и скорость работы", "HTTPS",
            "третьим лицам не передаёт", "скачиваются с серверов Google", "https://developers.google.com/ml-kit/terms",
            "https://cloud.google.com/translate/attribution", "ЭТА СЛУЖБА МОЖЕТ СОДЕРЖАТЬ ПЕРЕВОДЫ, ВЫПОЛНЕННЫЕ GOOGLE."))
            assertTrue("Русская политика не содержит: $phrase", joined(russian).contains(phrase))
    }

    /** The README's two Hex RU sections, English and Russian, name ML Kit Translation by its current page and carry
     * Google's notice. */
    @Test fun theReadmeNamesMlKitAndCarriesGooglesNoticeInBothLanguages() {
        val readme = File(module().parentFile.parentFile, "README.md").readText()
        val english = readme.substringAfter("## Hex RU\n").substringBefore("## Hex RU (по-русски)\n")
        val russian = readme.substringAfter("## Hex RU (по-русски)\n").substringBefore("## Contributing\n")
        for (text in listOf(english, russian)) {
            assertTrue(text.contains("https://developers.google.com/ml-kit/language/translation"))
            assertTrue(text.contains("https://cloud.google.com/translate"))
            assertTrue(text.contains("THIS SERVICE MAY CONTAIN TRANSLATIONS POWERED BY GOOGLE."))
        }
        assertTrue(readme.contains("Google ML Kit Translation"))
    }
}
