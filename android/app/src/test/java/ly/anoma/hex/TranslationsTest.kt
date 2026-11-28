package ly.anoma.hex

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/**
 * Every translatable string in values (and in Hex Preview's own values, which override some of them) has a Russian
 * one in values-ru, with the same placeholders and every plural form Russian needs. Keeps a new string from shipping
 * without its translation: the check runs with the rest of the unit tests.
 */
class TranslationsTest {
    /** One <string>'s text, or a <plurals>'s quantity names to text. */
    private data class Entry(val text: Map<String, String>, val plurals: Boolean, val formatted: Boolean)

    /** Russian has these plural forms; a translated <plurals> carries them all. */
    private val pluralForms = setOf("one", "few", "many", "other")

    private fun resRoot(): File {
        var dir: File? = File(System.getProperty("user.dir"))
        repeat(6) {
            val res = File(dir!!, "src/main/res")
            if (File(res, "values/strings.xml").isFile) return res
            dir = dir.parentFile
        }
        throw IllegalStateException("cannot find src/main/res from ${System.getProperty("user.dir")}")
    }

    private fun read(file: File): Map<String, Entry> {
        val root = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file).documentElement
        val entries = mutableMapOf<String, Entry>()
        for (i in 0 until root.childNodes.length) {
            val node = root.childNodes.item(i)
            when (node.nodeName) {
                "string" -> {
                    if (node.attributes.getNamedItem("translatable")?.nodeValue == "false") continue
                    entries[node.attributes.getNamedItem("name").nodeValue] =
                        Entry(mapOf("" to node.textContent), false, node.attributes.getNamedItem("formatted")?.nodeValue != "false")
                }
                "plurals" -> {
                    val items = mutableMapOf<String, String>()
                    for (j in 0 until node.childNodes.length) {
                        val item = node.childNodes.item(j)
                        if (item.nodeName == "item") items[item.attributes.getNamedItem("quantity").nodeValue] = item.textContent
                    }
                    entries[node.attributes.getNamedItem("name").nodeValue] = Entry(items, true, true)
                }
            }
        }
        return entries
    }

    /** The placeholder specifiers (%1$s, %d…) a string carries, so a translation can't lose one. */
    private fun placeholders(text: String) = Regex("%\\d+\\$[sd]|%[sd]|%%").findAll(text).map { it.value }.sorted().joinToString(",")

    private fun check(res: File, locale: String) {
        val translated = File(res, locale)
        val files = File(res, "values").listFiles { f -> f.isFile && f.name.endsWith(".xml") }!!
            .filter { translated.resolve(it.name).isFile }.sortedBy { it.name }
        assertTrue("no translated files in $translated", files.isNotEmpty())
        for (file in files) {
            val base = read(file)
            val russian = read(translated.resolve(file.name))
            assertTrue("$locale/${file.name} is missing: ${base.keys - russian.keys}", base.keys.none { it !in russian })
            assertTrue("$locale/${file.name} has strings of its own: ${russian.keys - base.keys}", russian.keys.none { it !in base })
            for ((name, entry) in base) {
                val other = russian.getValue(name)
                if (entry.formatted) assertEquals("$locale/${file.name}: $name placeholders",
                    entry.text.values.map(::placeholders).toSet(), other.text.values.map(::placeholders).toSet())
                if (entry.plurals) assertEquals("$locale/${file.name}: $name plural forms", pluralForms, other.text.keys)
            }
        }
    }

    @Test fun everyStringHasARussianOne() = check(resRoot(), "values-ru")

    /** Hex Preview's strings override some of main's; they are translated too. */
    @Test fun hexPreviewStringsAreTranslated() {
        val res = resRoot().parentFile.resolve("preview/res")
        if (File(res, "values/strings.xml").isFile) check(res, "values-ru")
    }
}
