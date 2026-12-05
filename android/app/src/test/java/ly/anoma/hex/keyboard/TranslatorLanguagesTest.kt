package ly.anoma.hex.keyboard

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkInfo
import android.os.Looper
import android.text.TextUtils
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.view.children
import com.google.mlkit.nl.translate.TranslateLanguage
import ly.anoma.hex.MainActivity
import ly.anoma.hex.R
import ly.anoma.hex.translate.TranslationTerms
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowNetworkInfo
import java.text.Collator
import java.util.Locale
import kotlin.math.roundToInt

/** The translator's languages: every language ML Kit translates, sorted by its name in the keyboard's language
 * (Translator.kt); the pair, its recents and the Wi-Fi rule (TranslateOptions.kt); the panel that chooses them in
 * the keys' place (TranslatorPanel.kt); the bar's direction and Google's attribution (TranslatorBar.kt); and
 * the keyboard handing its place over (KeyboardView.kt). ML Kit's own store is a fake: nothing downloads. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class TranslatorLanguagesTest {
    private val context: Context = RuntimeEnvironment.getApplication()
    private val ruEn = TranslatePair(TranslateLang.Ru, TranslateLang.En)
    private val modes = mutableListOf<TranslatorMode>()

    @After fun close() { modes.forEach { it.close() }; modes.clear() }

    /** A stand-in for ML Kit's store: which packs are on the phone, and what was asked of it. */
    private class FakeStore(private var there: Set<String> = setOf("ru", "en")) : TranslateModels {
        val asked = mutableListOf<Pair<String, Boolean>>()
        override fun downloaded(): Set<String> = there
        override fun download(code: String, wifiOnly: Boolean, progress: (Int) -> Unit, done: (Boolean) -> Unit) {
            asked += code to wifiOnly; progress(50)
        }
        override fun delete(code: String, done: (Boolean) -> Unit) { there = there - code; done(true) }
        override fun size(code: String): Long? = if (code in there) 29_500_000L else null
    }

    private class Shown(val panel: TranslatorPanel, val mode: TranslatorMode, val store: FakeStore) {
        var closed = 0
        var terms = 0
    }

    private fun pair(from: String, to: String) = TranslatePair(TranslateLang(from), TranslateLang(to))

    private fun dp(v: Int) = (v * context.resources.displayMetrics.density).roundToInt()

    /** A panel over a mode with the fake store, opened, its first states heard. [setup] runs before it opens. */
    private fun panel(store: FakeStore = FakeStore(), onTerms: () -> Unit = {},
                      setup: (TranslatorMode) -> Unit = {}): Shown {
        val mode = TranslatorMode(context, store).also { modes += it; setup(it) }
        val paints = KeyPaints(context, KeyColor.Automatic, 0, false)
        lateinit var shown: Shown
        val panel = TranslatorPanel(context, mode, paints, onTerms = { shown.terms++; onTerms() }) { shown.closed++ }
        shown = Shown(panel, mode, store)
        panel.opened()
        // The downloaded languages' rows say their pack is there.
        await { rows(panel).count { stateText(it) == "✓" } >= 2 }
        return shown
    }

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()
    /** Lets the mode's worker and the main looper finish what they were asked, up to a few seconds. */
    private fun await(done: () -> Boolean) {
        val until = System.currentTimeMillis() + 5_000
        while (!done()) {
            idle()
            if (System.currentTimeMillis() > until) return
            Thread.sleep(10)
        }
    }

    // Every view in and under [view], the view itself first, in order.
    private fun views(view: View): Sequence<View> = sequenceOf(view) +
        ((view as? ViewGroup)?.let { group -> group.children.asSequence().flatMap(::views) } ?: emptySequence())
    private fun texts(view: View): List<String> = views(view).filterIsInstance<TextView>().map { it.text.toString() }.toList()
    private fun text(view: View, value: String): TextView = views(view).filterIsInstance<TextView>().first { it.text.toString() == value }
    private fun same(view: View, value: String): List<TextView> = views(view).filterIsInstance<TextView>().filter { it.text.toString() == value }.toList()
    private fun described(view: View, id: Int, vararg args: Any): View =
        views(view).first { it.contentDescription == context.getString(id, *args) }
    /** The drawable an ImageView shows, as the resource it was made from. */
    private fun imageOf(view: ImageView): Int = shadowOf(view.drawable).createdFromResId
    /** Whether [view] and everything above it is left visible. */
    private fun visible(view: View): Boolean {
        var current: View? = view
        while (current != null) { if (current.visibility != View.VISIBLE) return false; current = current.parent as? View }
        return true
    }
    /** The panel's language rows, in order. */
    private fun rows(view: View): List<LinearLayout> =
        views(view).filterIsInstance<LinearLayout>().filter { it.isFocusable && it.childCount == 2 }.toList()
    private fun names(view: View): List<String> = rows(view).map { (it.children.first() as TextView).text.toString() }
    /** A language's row by its name. */
    private fun row(panel: View, name: String): LinearLayout =
        rows(panel).first { (it.children.first() as TextView).text.toString() == name }
    /** A language row's pack state, which downloads it when the pack is missing. */
    private fun state(panel: View, name: String): TextView = row(panel, name).children.toList()[1] as TextView
    /** A row's pack state's text. */
    private fun stateText(row: LinearLayout): String = (row.children.toList()[1] as TextView).text.toString()
    /** A key of the panel's own pad, which types the search; the query's line shows the same letters. */
    private fun padKey(view: View, ch: Char): TextView = views(view).filterIsInstance<TextView>().first { it.text.toString() == ch.toString() && it.isFocusable }
    /** The English names of [codes], sorted. */
    private fun namesOf(codes: Set<String>): List<String> =
        codes.map { TranslateLang(it).name(Locale.ENGLISH) }.sortedWith(Collator.getInstance(Locale.ENGLISH))
    private fun englishNames() = TranslateLanguages.all(Locale.ENGLISH).map { it.name(Locale.ENGLISH) }

    private fun network(type: Int) = shadowOf(context.getSystemService(ConnectivityManager::class.java)).apply {
        setActiveNetworkInfo(ShadowNetworkInfo.newInstance(NetworkInfo.DetailedState.CONNECTED, type, 0, true, true))
        setDefaultNetworkActive(true)
    }
    private fun mobileData() = network(ConnectivityManager.TYPE_MOBILE)
    private fun wifi() = network(ConnectivityManager.TYPE_WIFI)

    // The list of languages.

    @Test fun everyLanguageIsThereSortedByItsNameInTheInterfaceLanguage() {
        val codes = TranslateLanguage.getAllLanguages()
        assertTrue("ML Kit translates dozens of languages", codes.size >= 50)
        val english = TranslateLanguages.all(Locale.ENGLISH)
        assertEquals(codes.size, english.size)
        assertEquals(codes.toSet(), english.map { it.code }.toSet())
        assertEquals(english.map { it.name(Locale.ENGLISH) }.sortedWith(Collator.getInstance(Locale.ENGLISH)),
            english.map { it.name(Locale.ENGLISH) })
        val russian = TranslateLanguages.all(Locale("ru"))
        assertEquals(codes.size, russian.size)
        assertEquals(russian.map { it.name(Locale("ru")) }.sortedWith(Collator.getInstance(Locale("ru"))),
            russian.map { it.name(Locale("ru")) })
        // Sorted by the name, not by the code: the two languages order them differently.
        assertTrue(english.map { it.code } != russian.map { it.code })
        assertTrue(english.map { it.code } != codes.sorted())
        // The names are in the interface language, capitalized; the tag is the code's own.
        assertEquals("Japanese", TranslateLang("ja").name(Locale.ENGLISH))
        assertEquals("Японский", TranslateLang("ja").name(Locale("ru")))
        assertEquals("JA", TranslateLang("ja").tag)
        assertEquals("Japanese", TranslateLang("ja").english)
        assertNull(TranslateLanguages.of("xx"))
        assertEquals(TranslateLang.Ru, TranslateLanguages.of("ru"))
    }

    // The direction, its swap and the pairs used lately.

    @Test fun thePairIsSavedSwappedAndShownAsItsDirection() {
        val options = TranslatorOptions(context)
        options.pair = ruEn
        assertEquals("RU → EN", options.pair.label)
        assertEquals(ruEn, TranslatorOptions(context).pair)
        options.pair = options.pair.swapped()
        assertEquals(TranslatePair(TranslateLang.En, TranslateLang.Ru), TranslatorOptions(context).pair)
        assertEquals("EN → RU", options.pair.label)
        // An older save's language ML Kit no longer knows falls back to Russian → English.
        context.getSharedPreferences(TranslatorOptions.FILE, Context.MODE_PRIVATE).edit().putString("from", "xx").putString("to", "en").commit()
        assertEquals(ruEn, TranslatorOptions(context).pair)
    }

    @Test fun recentPairsKeepTheNewestFirstOnceEachAndAtMostFive() {
        val options = TranslatorOptions(context)
        val used = listOf(ruEn, pair("de", "es"), pair("fr", "it"), pair("es", "fr"), pair("it", "de"), pair("zh", "ru"))
        for (p in used) options.pair = p
        assertEquals(listOf(pair("zh", "ru"), pair("it", "de"), pair("es", "fr"), pair("fr", "it"), pair("de", "es")),
            TranslatorOptions(context).recent)
        // A pair used again moves to the front; the list stays at five.
        options.pair = pair("fr", "it")
        assertEquals(listOf(pair("fr", "it"), pair("zh", "ru"), pair("it", "de"), pair("es", "fr"), pair("de", "es")),
            TranslatorOptions(context).recent)
        assertEquals("FR → IT", options.pair.label)
    }

    // The Wi-Fi switch and the rules over mobile data.

    @Test fun packsDownloadOverWifiOnlyByDefaultAndAMobileDownloadAsksFirst() {
        assertTrue("Wi-Fi only is on until the person turns it off", TranslatorOptions(context).wifiOnly)
        TranslatorOptions(context).wifiOnly = false
        assertFalse(TranslatorOptions(context).wifiOnly)
        // A person's own request: at once over Wi-Fi or with the switch off; over mobile data only after asking.
        assertEquals(DownloadRules.Verdict.Ask, DownloadRules.asked(wifiOnly = true, onWifi = false))
        assertEquals(DownloadRules.Verdict.Start, DownloadRules.asked(wifiOnly = true, onWifi = true))
        assertEquals(DownloadRules.Verdict.Start, DownloadRules.asked(wifiOnly = false, onWifi = false))
        // The translator warming a pair on its own never downloads over mobile data with the switch on.
        assertFalse(DownloadRules.automatic(wifiOnly = true, onWifi = false))
        assertTrue(DownloadRules.automatic(wifiOnly = true, onWifi = true))
        assertTrue(DownloadRules.automatic(wifiOnly = false, onWifi = false))
        // The mode reads the switch and the network.
        TranslatorOptions(context).wifiOnly = true
        val mode = TranslatorMode(context, FakeStore()).also { modes += it }
        assertEquals(true, mode.wifiOnly)
        mobileData(); assertEquals(false, mode.onWifi())
        wifi(); assertEquals(true, mode.onWifi())
    }

    // The bar above the keys.

    @Test fun theBarShowsTheDirectionAndGooglesBadgeUnderTheResult() {
        var opened = 0; var swapped = 0; var translated = 0
        val bar = TranslatorBar(context, 0, 0, dark = false, onPair = { opened++ }, onSwap = { swapped++ },
            onTranslate = { translated++ }, onClose = {})
        bar.pair(ruEn)
        assertEquals("RU → EN", text(bar, "RU → EN").text.toString())
        assertEquals(context.getString(R.string.translator_pair, "RU → EN"), text(bar, "RU → EN").contentDescription)
        // Google's official badge stands under the chips, the last thing in the bar, and stays through a result:
        // the whole "powered by Google Translate" badge, in Google's colours on a light keyboard. No text line
        // stands in for it.
        assertEquals("Powered by Google Translate", context.getString(R.string.translator_attribution_full))
        val badge = views(bar).filterIsInstance<ImageView>().single()
        assertEquals(context.getString(R.string.translator_attribution_full), badge.contentDescription)
        assertEquals(View.VISIBLE, badge.visibility)
        assertEquals(badge, views(bar).last())
        assertEquals(R.drawable.google_translate_color_regular, imageOf(badge))
        assertFalse(texts(bar).any { it.contains("Google") })
        bar.show("Привет — translated on the phone")
        assertTrue(texts(bar).contains("Привет — translated on the phone"))
        assertEquals(badge, views(bar).last())
        // Translate is Google's for screen readers; a tap on the pair opens the languages, a hold swaps them.
        assertEquals(context.getString(R.string.translator_button_google), "Translate with Google")
        assertEquals(context.getString(R.string.translator_button_google), text(bar, context.getString(R.string.translator_translate)).contentDescription)
        text(bar, "RU → EN").performClick(); assertEquals(1, opened)
        text(bar, "RU → EN").performLongClick(); assertEquals(1, swapped)
        text(bar, context.getString(R.string.translator_translate)).performClick(); assertEquals(1, translated)
    }

    /** The bar laid out [width] dp wide. */
    private fun laidOut(bar: TranslatorBar, width: Int) {
        val w = (width * context.resources.displayMetrics.density).roundToInt()
        bar.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(bar.barHeight, View.MeasureSpec.EXACTLY))
        bar.layout(0, 0, w, bar.barHeight)
    }

    @Test fun theBadgeIsWhiteOnADarkKeyboardAndGooglesNameAloneWhereTheWholeOneDoesntFit() {
        // A dark board: the white badge; laid out wide enough, the whole one.
        val dark = TranslatorBar(context, 0, 0, dark = true, onPair = {}, onSwap = {}, onTranslate = {}, onClose = {})
        laidOut(dark, 360)
        assertEquals(R.drawable.google_translate_white_regular, imageOf(views(dark).filterIsInstance<ImageView>().single()))
        // A light board, one-handed on a small phone: too narrow for the whole badge, Google's name alone.
        val light = TranslatorBar(context, 0, 0, dark = false, onPair = {}, onSwap = {}, onTranslate = {}, onClose = {})
        laidOut(light, 160)
        assertEquals(R.drawable.google_translate_color_short, imageOf(views(light).filterIsInstance<ImageView>().single()))
        // A dark one just as narrow: the white name alone.
        laidOut(dark, 160)
        assertEquals(R.drawable.google_translate_white_short, imageOf(views(dark).filterIsInstance<ImageView>().single()))
    }

    @Test fun translateIsNamedGooglesInFullWhereTheRowHasRoomAndForScreenReadersEverywhere() {
        val full = context.getString(R.string.translator_button_google)
        val short = context.getString(R.string.translator_translate)
        val bar = TranslatorBar(context, 0, 0, dark = false, onPair = {}, onSwap = {}, onTranslate = {}, onClose = {})
        bar.pair(ruEn)
        // Robolectric measures a text by its letters' count, so the widths here are extremes: a keyboard with
        // no room for the name (one-handed on a small phone): the chip says "Translate", and Google's full
        // name is the chip's for screen readers.
        laidOut(bar, 200)
        assertEquals(short, text(bar, short).text.toString())
        assertEquals(full, text(bar, short).contentDescription)
        // A keyboard wide enough (a tablet, a landscape): the full name on the chip itself.
        laidOut(bar, 2000)
        assertEquals(full, text(bar, full).text.toString())
        assertEquals(full, text(bar, full).contentDescription)
    }

    // The panel.

    @Test fun thePanelHasAOneRowHeaderAFullWidthSearchOneListAndTheTermsAtTheFoot() {
        val shown = panel()
        val panel = shown.panel
        // The header names the panel; the direction is two pills, the side edited first highlighted; Done closes.
        assertEquals(context.getString(R.string.translator_languages_title),
            text(panel, context.getString(R.string.translator_languages_title)).text.toString())
        val from = described(panel, R.string.translator_side_from, "Russian") as TextView
        val to = described(panel, R.string.translator_side_to, "English") as TextView
        assertEquals("Russian", from.text.toString()); assertEquals("English", to.text.toString())
        assertTrue(from.isSelected); assertFalse(to.isSelected)
        // The direction is named once, by the switcher; no separate plate shows it.
        assertEquals(1, views(panel).count { it.contentDescription == context.getString(R.string.translator_direction, "RU → EN") })
        assertTrue(views(panel).filterIsInstance<TextView>().none { it.text.toString() == "RU → EN" })
        // The search is full width under the header: the panel's second child.
        val search = views(panel).filter { it.contentDescription == context.getString(R.string.translator_search) }.first()
        assertEquals(-1, search.layoutParams.width)
        assertEquals(1, (panel as ViewGroup).indexOfChild(search))
        // Every language once, in one list; each name on one line, each row 48 dp tall.
        val english = TranslateLanguages.all(Locale.ENGLISH).map { it.name(Locale.ENGLISH) }
        assertEquals(english.size, names(panel).size)
        assertEquals(english.toSet(), names(panel).toSet())
        for (row in rows(panel)) {
            val name = row.children.first() as TextView
            assertTrue(name.isSingleLine); assertEquals(1, name.maxLines)
            assertEquals(TextUtils.TruncateAt.END, name.ellipsize)
            assertEquals(dp(48), (row.layoutParams as LinearLayout.LayoutParams).height)
        }
        // Google's badge and the terms link are one line at the foot; the full disclaimer is not in the panel.
        val badge = views(panel).filterIsInstance<ImageView>().single()
        assertEquals(context.getString(R.string.translator_attribution_full), badge.contentDescription)
        assertEquals(View.VISIBLE, badge.visibility)
        assertEquals(R.drawable.google_translate_color_regular, imageOf(badge))
        val terms = text(panel, context.getString(R.string.translator_terms_link))
        assertTrue(terms.isClickable)
        assertEquals(badge.parent, terms.parent)
        assertEquals(badge.parent, (panel as ViewGroup).getChildAt(panel.childCount - 1))
        assertFalse(texts(panel).any { it.contains("THIS SERVICE MAY CONTAIN TRANSLATIONS") })
        // The link opens the terms screen.
        terms.performClick(); assertEquals(1, shown.terms)
        // Done closes the panel.
        views(panel).filterIsInstance<TextView>().first { it.text.toString() == context.getString(R.string.translator_done) }.performClick()
        assertEquals(1, shown.closed)
    }

    @Test fun theSidePillsChooseWhichSideIsEditedAndTheSwapTurnsThePair() {
        val shown = panel()
        val panel = shown.panel
        // The To pill: a language chosen goes to the target.
        described(panel, R.string.translator_side_to, "English").performClick()
        assertTrue(described(panel, R.string.translator_side_to, "English").isSelected)
        assertFalse(described(panel, R.string.translator_side_from, "Russian").isSelected)
        row(panel, "Japanese").performClick()
        assertEquals(pair("ru", "ja"), shown.mode.pair)
        assertEquals(pair("ru", "ja"), TranslatorOptions(context).pair)
        // The From pill: a language chosen goes to the source.
        described(panel, R.string.translator_side_from, "Russian").performClick()
        row(panel, "German").performClick()
        assertEquals(pair("de", "ja"), shown.mode.pair)
        // ⇄ swaps them; the side edited stays the From side.
        described(panel, R.string.translator_swap).performClick()
        assertEquals(pair("ja", "de"), shown.mode.pair)
        assertTrue(described(panel, R.string.translator_side_from, "Japanese").isSelected)
        assertFalse(described(panel, R.string.translator_side_to, "German").isSelected)
        // The direction is still named once.
        assertEquals(1, views(panel).count { it.contentDescription == context.getString(R.string.translator_direction, "JA → DE") })
        assertEquals(0, shown.closed)
        views(panel).filterIsInstance<TextView>().first { it.text.toString() == context.getString(R.string.translator_done) }.performClick()
        assertEquals(1, shown.closed)
    }

    @Test fun theListShowsTheRecentPairsThenTheDownloadedLanguagesThenTheRestAlphabetically() {
        val downloaded = setOf("ru", "en", "de", "zh")
        val shown = panel(FakeStore(there = downloaded)) {
            it.pair = pair("fr", "it"); it.pair = pair("es", "de"); it.pair = pair("it", "de"); it.pair = pair("de", "es")
        }
        val panel = shown.panel
        // The pairs used lately on top, at most three, newest first.
        val recent = listOf("IT → DE", "ES → DE", "FR → IT")
        val recentDescriptions = recent.map { l -> context.getString(R.string.translator_pick_recent, l) }
        assertEquals(recent, views(panel).filter { it.contentDescription in recentDescriptions }
            .map { (it as TextView).text.toString() }.toList())
        assertEquals(3, views(panel).count { it.contentDescription in recentDescriptions })
        // The list: the downloaded languages first, each alphabetically, then all the rest alphabetically.
        val english = TranslateLanguages.all(Locale.ENGLISH).map { it.name(Locale.ENGLISH) }
        val downloadedNames = namesOf(downloaded)
        assertEquals(downloadedNames, names(panel).take(downloadedNames.size))
        assertEquals(english.filter { it !in downloadedNames }, names(panel).drop(downloadedNames.size))
        // A recent chip takes the pair and returns the keys.
        described(panel, R.string.translator_pick_recent, "FR → IT").performClick()
        assertEquals(pair("fr", "it"), shown.mode.pair)
        assertEquals(1, shown.closed)
    }

    @Test fun theTermsLinkOpensTheScreenWithGooglesDisclaimer() {
        var opened = 0
        val shown = panel(onTerms = { opened++ })
        text(shown.panel, context.getString(R.string.translator_terms_link)).performClick()
        assertEquals(1, opened)
        // The screen's text is the credits' paragraph, verbatim.
        val credits = context.assets.open("licenses/credits.txt").bufferedReader().use { it.readText() }
        val disclaimer = TranslationTerms.disclaimer(credits)
        assertTrue(disclaimer.startsWith("THIS SERVICE MAY CONTAIN TRANSLATIONS POWERED BY GOOGLE."))
        assertTrue(disclaimer.contains("THE GOOGLE PRIVACY POLICY AND TERMS OF SERVICE APPLY."))
        assertEquals(disclaimer, TranslationTerms.disclaimer(context))
        // The intent opens Hex on the terms page.
        val intent = TranslationTerms.intent(context)
        assertEquals(MainActivity::class.java.name, intent.component?.className)
        assertEquals(MainActivity.PAGE_TRANSLATION_TERMS, intent.getStringExtra(MainActivity.EXTRA_PAGE))
    }

    @Test fun aMissingModelsHintNamesTheLanguageToDownload() {
        val shown = panel { it.pair = pair("ru", "ja") }
        // Russian's pack is on the phone, Japanese's is not: the short line names it.
        val hint = text(shown.panel, context.getString(R.string.translator_download_hint, "Japanese"))
        assertTrue(visible(hint))
        // The old "models needed" line is gone.
        assertFalse(texts(shown.panel).any { it.contains(context.getString(R.string.translator_model_missing, "Japanese")) })
    }

    @Test fun theBadgeIsWhiteOnADarkKeyboard() {
        val night = KeyPaints(context, KeyColor.Automatic, 0, false, KeyboardTheme.Night)
        val mode = TranslatorMode(context, FakeStore()).also { modes += it }
        val darkPanel = TranslatorPanel(context, mode, night) {}
        assertEquals(R.drawable.google_translate_white_regular, imageOf(views(darkPanel).filterIsInstance<ImageView>().single()))
    }

    @Test fun theSearchFindsALanguageByItsNameInEitherLanguageOrItsCode() {
        assertTrue(TranslatorSearch.matches(TranslateLang("ja"), "jap", Locale.ENGLISH))
        assertTrue(TranslatorSearch.matches(TranslateLang("ja"), "ЯПО", Locale("ru")))
        assertTrue(TranslatorSearch.matches(TranslateLang("ja"), "ja", Locale.ENGLISH))
        assertTrue(TranslatorSearch.matches(TranslateLang("ja"), "", Locale.ENGLISH))
        assertFalse(TranslatorSearch.matches(TranslateLang("ja"), "ger", Locale.ENGLISH))
        assertFalse(TranslatorSearch.matches(TranslateLang("ja"), "xq", Locale.ENGLISH))
        // The panel's search: the full-width bar opens it, its own pad types, the list narrows to what matches.
        val shown = panel()
        val panel = shown.panel
        views(panel).filter { it.contentDescription == context.getString(R.string.translator_search) }.first().performClick()
        assertTrue(visible(padKey(panel, 'j')))
        for (ch in "jap") padKey(panel, ch).performClick()
        assertEquals(listOf("Japanese"), names(panel))
        assertTrue(texts(panel).contains("jap"))
        // A tap on what was found chooses it for the side edited, and the search closes.
        row(panel, "Japanese").performClick()
        assertEquals(pair("ja", "en"), shown.mode.pair)
        assertEquals(englishNames().size, names(panel).size)
        // Nothing matches: the panel says so.
        views(panel).filter { it.contentDescription == context.getString(R.string.translator_search) }.first().performClick()
        for (ch in "zz") padKey(panel, ch).performClick()
        assertEquals(emptyList<String>(), names(panel))
        assertEquals(View.VISIBLE, text(panel, context.getString(R.string.translator_search_empty)).visibility)
        // × clears the query; the pad's Done closes the search.
        views(panel).filter { it.contentDescription == context.getString(R.string.translator_search_clear) }.first().performClick()
        assertEquals(englishNames().size, names(panel).size)
        same(panel, context.getString(R.string.translator_done)).last().performClick()
        assertEquals(englishNames().size, names(panel).size)
        assertEquals(0, shown.closed)
    }

    @Test fun aMissingPackAsksBeforeMobileDataAndStartsAtOnceOverWifi() {
        // Over mobile data with the switch on, as it is by default: the question, and nothing asked of the store.
        mobileData()
        val shown = panel()
        val panel = shown.panel
        assertEquals(true, shown.mode.wifiOnly)
        state(panel, "Japanese").performClick()
        assertEquals(emptyList<Pair<String, Boolean>>(), shown.store.asked)
        val question = text(panel, context.getString(R.string.translator_no_wifi))
        assertTrue(visible(question))
        // Cancel: nothing.
        text(panel, context.getString(R.string.translator_cancel)).performClick()
        assertTrue(shown.store.asked.isEmpty())
        assertFalse(visible(question))
        // Download anyway: over mobile data, as the person said.
        state(panel, "Japanese").performClick()
        assertTrue(visible(question))
        text(panel, context.getString(R.string.translator_download_anyway)).performClick()
        assertEquals(listOf("ja" to false), shown.store.asked)
        assertFalse(visible(question))
        // The state says it is downloading, with its percent.
        await { state(panel, "Japanese").text.toString() == context.getString(R.string.translator_downloading_compact, 50) }
        assertFalse(state(panel, "Japanese").isClickable)
        // Over Wi-Fi: at once, and Wi-Fi only.
        wifi()
        state(panel, "German").performClick()
        assertEquals(listOf("ja" to false, "de" to true), shown.store.asked)
        assertFalse(visible(question))
        // A pack already there is not asked for again: its state does nothing.
        assertEquals("✓", state(panel, "Russian").text.toString())
        assertFalse(state(panel, "Russian").isClickable)
    }

    @Test fun theSearchGivesWayToTheQuestionOverMobileData() {
        mobileData()
        val shown = panel()
        val panel = shown.panel
        views(panel).filter { it.contentDescription == context.getString(R.string.translator_search) }.first().performClick()
        for (ch in "ger") padKey(panel, ch).performClick()
        state(panel, "German").performClick()
        assertTrue(visible(text(panel, context.getString(R.string.translator_no_wifi))))
        assertTrue(shown.store.asked.isEmpty())
    }

    // The keyboard hands its place to the panel and takes it back.

    @Test fun thePanelTakesTheKeysPlaceAndDoneBringsThemBack() {
        val ime = Robolectric.buildService(HexKeyboard::class.java).get()
        val view = KeyboardView(context, ime)
        val panel = ime.translator.languagesPanel ?: throw AssertionError("the keyboard view carries no panel")
        try {
            assertEquals(View.GONE, panel.visibility)
            assertEquals(View.VISIBLE, views(view).filterIsInstance<StripView>().single().visibility)
            // The strip's tool, with the mode off, turns the mode on: the bar shows, the keys stay.
            ime.translator.toolTapped()
            assertTrue(ime.translator.on)
            assertEquals(View.VISIBLE, views(view).filterIsInstance<TranslatorBar>().single().visibility)
            assertEquals("RU → EN", text(views(view).filterIsInstance<TranslatorBar>().single(), "RU → EN").text.toString())
            // The bar's chip, or the tool again, opens the panel: the strip, the bar and the keys go.
            text(views(view).filterIsInstance<TranslatorBar>().single(), "RU → EN").performClick()
            assertEquals(View.VISIBLE, panel.visibility)
            assertFalse(visible(views(view).filterIsInstance<StripView>().single()))
            assertFalse(visible(views(view).filterIsInstance<KeyPlaneView>().single()))
            assertFalse(visible(views(view).filterIsInstance<TranslatorBar>().single()))
            assertTrue(panel.layoutParams.height > 0)
            // Done brings them all back, the bar too.
            views(panel).filterIsInstance<TextView>().first { it.text.toString() == context.getString(R.string.translator_done) }.performClick()
            assertEquals(View.GONE, panel.visibility)
            assertTrue(visible(views(view).filterIsInstance<StripView>().single()))
            assertTrue(visible(views(view).filterIsInstance<KeyPlaneView>().single()))
            assertTrue(visible(views(view).filterIsInstance<TranslatorBar>().single()))
            // The tool with the mode on opens the panel; the bar's × turns the mode off.
            ime.translator.toolTapped()
            assertEquals(View.VISIBLE, panel.visibility)
            view.closeTranslatorPanel()
            views(view).filterIsInstance<TranslatorBar>().single().let { bar ->
                views(bar).filterIsInstance<TextView>().first { it.contentDescription == context.getString(R.string.translator_off) }.performClick()
            }
            assertFalse(ime.translator.on)
            assertEquals(View.GONE, views(view).filterIsInstance<TranslatorBar>().single().visibility)
        } finally { ime.translator.close() }
    }

    /** Android hands the keyboard the system Back as a Back key, down and up; the input method's own handling of it
     * hides the keyboard. With the panel open, Hex takes the key: the panel closes and the keys return. */
    @Test fun systemBackClosesThePanelAndLeavesTheKeyboardBe() {
        val ime = Robolectric.buildService(HexKeyboard::class.java).get()
        val view = ime.onCreateInputView()
        val panel = ime.translator.languagesPanel ?: throw AssertionError("the keyboard view carries no panel")
        try {
            ime.translator.toolTapped()
            text(views(view).filterIsInstance<TranslatorBar>().single(), "RU → EN").performClick()
            assertEquals(View.VISIBLE, panel.visibility)
            val down = KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BACK)
            assertTrue(ime.onKeyDown(KeyEvent.KEYCODE_BACK, down))
            // Held: the repeats of that press are Hex's too, and the keyboard is still there.
            val repeat = KeyEvent(down.downTime, down.eventTime, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BACK, 1, 0)
            assertEquals(1, repeat.repeatCount)
            assertTrue(ime.onKeyDown(KeyEvent.KEYCODE_BACK, repeat))
            assertTrue(ime.onKeyUp(KeyEvent.KEYCODE_BACK, KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BACK)))
            assertEquals(View.GONE, panel.visibility)
            assertTrue(visible(views(view).filterIsInstance<StripView>().single()))
            assertTrue(visible(views(view).filterIsInstance<KeyPlaneView>().single()))
            assertTrue(visible(views(view).filterIsInstance<TranslatorBar>().single()))
            // With no panel open, Back is Android's own again: Hex doesn't take it, and the keyboard hides as before.
            assertFalse(ime.onKeyDown(KeyEvent.KEYCODE_BACK, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BACK)))
            assertFalse(ime.onKeyUp(KeyEvent.KEYCODE_BACK, KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BACK)))
            // Another key is never Hex's, panel or no panel.
            assertFalse(ime.onKeyDown(KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_LEFT)))
        } finally { ime.translator.close() }
    }
}
