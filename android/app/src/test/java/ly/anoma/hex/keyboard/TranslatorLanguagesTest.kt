package ly.anoma.hex.keyboard

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkInfo
import android.os.Looper
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.view.children
import com.google.mlkit.nl.translate.TranslateLanguage
import ly.anoma.hex.R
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

    private class Shown(val panel: TranslatorPanel, val mode: TranslatorMode, val store: FakeStore) { var closed = 0 }

    private fun pair(from: String, to: String) = TranslatePair(TranslateLang(from), TranslateLang(to))

    /** A panel over a mode with the fake store, opened, its first states heard. [setup] runs before it opens. */
    private fun panel(store: FakeStore = FakeStore(), setup: (TranslatorMode) -> Unit = {}): Shown {
        val mode = TranslatorMode(context, store).also { modes += it; setup(it) }
        val paints = KeyPaints(context, KeyColor.Automatic, 0, false)
        lateinit var shown: Shown
        val panel = TranslatorPanel(context, mode, paints) { shown.closed++ }
        shown = Shown(panel, mode, store)
        panel.opened()
        // Both columns' Russian and English rows say their pack is there.
        await { texts(panel).count { it == context.getString(R.string.translator_downloaded) } >= 4 }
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
    /** The panel's language rows, in order: the "From" column's, then the "To" column's, then the search's. */
    private fun rows(view: View): List<LinearLayout> =
        views(view).filterIsInstance<LinearLayout>().filter { it.isFocusable && it.childCount == 2 }.toList()
    private fun names(view: View): List<String> = rows(view).map { (it.children.first() as TextView).text.toString() }
    /** The names of the rows shown now: one column's while it is searched, both lists' otherwise. */
    private fun shownNames(view: View): List<String> = rows(view).filter { visible(it) }.map { (it.children.first() as TextView).text.toString() }
    /** A key of the panel's own pad, which types the search; the query's line shows the same letters. */
    private fun padKey(view: View, ch: Char): TextView = views(view).filterIsInstance<TextView>().first { it.text.toString() == ch.toString() && it.isFocusable }
    /** A language row's pack state, which downloads it when the pack is missing. */
    private fun state(view: View, name: String, column: Int = 0): TextView = (same(view, name)[column].parent as ViewGroup).children.toList()[1] as TextView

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

    @Test fun thePanelShowsBothColumnsWithEveryLanguageTheRecentsTheModelsAndTheDirection() {
        val shown = panel { it.pair = pair("de", "es"); it.pair = pair("fr", "it") }
        val panel = shown.panel
        val shownTexts = texts(panel)
        // The header names the direction; Google's official badge stands under it; Done closes.
        assertEquals(context.getString(R.string.translator_pair, "FR → IT"), described(panel, R.string.translator_pair, "FR → IT").contentDescription)
        assertTrue(shownTexts.contains(context.getString(R.string.translator_languages_title)))
        val badge = views(panel).filterIsInstance<ImageView>().single()
        assertEquals(context.getString(R.string.translator_attribution_full), badge.contentDescription)
        assertEquals("Powered by Google Translate", badge.contentDescription)
        assertEquals(View.VISIBLE, badge.visibility)
        // The panel has room for the whole badge: in Google's colours, the System theme being light here.
        assertEquals(R.drawable.google_translate_color_regular, imageOf(badge))
        // Under the header, over the lists: the panel's second child.
        assertEquals(1, (badge.parent as ViewGroup).indexOfChild(badge))
        // A dark board shows the white badge instead.
        val night = KeyPaints(context, KeyColor.Automatic, 0, false, KeyboardTheme.Night)
        val darkPanel = TranslatorPanel(context, shown.mode, night) {}
        assertEquals(R.drawable.google_translate_white_regular, imageOf(views(darkPanel).filterIsInstance<ImageView>().single()))
        // Google's disclaimer stands small at the foot of the lists, under the columns: the last thing over the keys.
        val disclaimer = text(panel, context.getString(R.string.translator_disclaimer))
        assertTrue(visible(disclaimer))
        assertEquals("THIS SERVICE MAY CONTAIN TRANSLATIONS POWERED BY GOOGLE. GOOGLE DISCLAIMS ALL WARRANTIES RELATED TO THE TRANSLATIONS, EXPRESS OR IMPLIED, INCLUDING ANY WARRANTIES OF ACCURACY, RELIABILITY, AND ANY IMPLIED WARRANTIES OF MERCHANTABILITY, FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT.",
            disclaimer.text.toString())
        val lists = disclaimer.parent as ViewGroup
        assertEquals(disclaimer, lists.getChildAt(lists.childCount - 1))
        assertTrue(texts(panel).contains(context.getString(R.string.translator_to)))
        // The two columns, by name, each with every language in the interface language's order.
        assertTrue(shownTexts.contains(context.getString(R.string.translator_from)))
        assertTrue(shownTexts.contains(context.getString(R.string.translator_to)))
        val english = TranslateLanguages.all(Locale.ENGLISH).map { it.name(Locale.ENGLISH) }
        assertEquals(english + english, names(panel))
        assertEquals(english.size * 2, rows(panel).size)
        // The pair's packs, one line, per language: both there.
        assertTrue(shownTexts.any { it == context.getString(R.string.translator_needed_models,
            context.getString(R.string.translator_model_missing, "French") + ", " + context.getString(R.string.translator_model_missing, "Italian")) })
        // The pairs used lately on top, newest first; a tap takes the pair and returns the keys.
        val recents = listOf("FR → IT", "DE → ES")
        assertEquals(recents, views(panel).filter { it.contentDescription in recents.map { l -> context.getString(R.string.translator_pick_recent, l) } }
            .map { (it as TextView).text.toString() }.toList())
        described(panel, R.string.translator_pick_recent, "DE → ES").performClick()
        assertEquals(pair("de", "es"), shown.mode.pair)
        assertEquals(1, shown.closed)
        // The downloaded say so, the missing offer their ~30 MB.
        assertEquals(context.getString(R.string.translator_downloaded), state(panel, "Russian").text.toString())
        assertEquals(context.getString(R.string.translator_download_size), state(panel, "Japanese").text.toString())
        assertTrue(state(panel, "Japanese").isClickable)
        assertEquals("Download · ~30 MB", context.getString(R.string.translator_download_size))
    }

    /** The row of [name] in [column] (0: "From", 1: "To"). */
    private fun row(panel: TranslatorPanel, name: String, column: Int): LinearLayout {
        val english = TranslateLanguages.all(Locale.ENGLISH).map { it.name(Locale.ENGLISH) }
        return rows(panel)[english.size * column + english.indexOf(name)]
    }

    @Test fun choosingALanguageSetsTheDirectionAndTheSwapTurnsIt() {
        val shown = panel()
        val panel = shown.panel
        // The "To" column's Japanese: the target becomes Japanese, and the header says so.
        row(panel, "Japanese", 1).performClick()
        assertEquals(pair("ru", "ja"), shown.mode.pair)
        assertEquals(pair("ru", "ja"), TranslatorOptions(context).pair)
        assertEquals(context.getString(R.string.translator_pair, "RU → JA"), views(panel).first { it.contentDescription == context.getString(R.string.translator_pair, "RU → JA") }.contentDescription)
        assertTrue(texts(panel).any { it.contains(context.getString(R.string.translator_model_missing, "Japanese")) })
        // The "From" column's Japanese, the same as the target: they trade places rather than meet.
        row(panel, "Japanese", 0).performClick()
        assertEquals(pair("ja", "ru"), shown.mode.pair)
        // The "From" column's English: the source becomes it, the target stays.
        row(panel, "English", 0).performClick()
        assertEquals(pair("en", "ru"), shown.mode.pair)
        // ⇄ swaps the two.
        described(panel, R.string.translator_swap).performClick()
        assertEquals(pair("ru", "en"), shown.mode.pair)
        assertEquals("RU → EN", text(panel, "RU → EN").text.toString())
        assertEquals(0, shown.closed)
        // Done brings the keys back.
        views(panel).filterIsInstance<TextView>().first { it.text.toString() == context.getString(R.string.translator_done) }.performClick()
        assertEquals(1, shown.closed)
    }

    @Test fun theSearchFindsALanguageByItsNameInEitherLanguageOrItsCode() {
        assertTrue(TranslatorSearch.matches(TranslateLang("ja"), "jap", Locale.ENGLISH))
        assertTrue(TranslatorSearch.matches(TranslateLang("ja"), "ЯПО", Locale("ru")))
        assertTrue(TranslatorSearch.matches(TranslateLang("ja"), "ja", Locale.ENGLISH))
        assertTrue(TranslatorSearch.matches(TranslateLang("ja"), "", Locale.ENGLISH))
        assertFalse(TranslatorSearch.matches(TranslateLang("ja"), "ger", Locale.ENGLISH))
        assertFalse(TranslatorSearch.matches(TranslateLang("ja"), "xq", Locale.ENGLISH))
        // The panel's search: its own pad types, the list narrows to what matches.
        val shown = panel()
        val panel = shown.panel
        views(panel).filter { it.contentDescription == context.getString(R.string.translator_search) }.first().performClick()
        assertFalse(visible(row(panel, "Japanese", 0)))
        assertTrue(same(panel, context.getString(R.string.translator_from)).any { visible(it) })
        for (ch in "jap") padKey(panel, ch).performClick()
        assertEquals(listOf("Japanese"), shownNames(panel))
        // A tap on what was found chooses it for the column searched, and the lists come back.
        rows(panel).last { visible(it) && (it.children.first() as TextView).text.toString() == "Japanese" }.performClick()
        assertEquals(pair("ja", "en"), shown.mode.pair)
        assertTrue(visible(row(panel, "Japanese", 0)))
        // Nothing matches: the panel says so.
        views(panel).filter { it.contentDescription == context.getString(R.string.translator_search) }.last().performClick()
        for (ch in "zz") padKey(panel, ch).performClick()
        assertEquals(emptyList<String>(), shownNames(panel))
        assertEquals(View.VISIBLE, text(panel, context.getString(R.string.translator_search_empty)).visibility)
        // Done on the pad returns to both lists; × clears the query.
        same(panel, context.getString(R.string.translator_done)).last().performClick()
        assertEquals(englishNames() + englishNames(), shownNames(panel))
        assertEquals(0, shown.closed)
    }

    private fun englishNames() = TranslateLanguages.all(Locale.ENGLISH).map { it.name(Locale.ENGLISH) }

    @Test fun aMissingPackAsksBeforeMobileDataAndStartsAtOnceOverWifi() {
        // Over mobile data with the switch on, as it is by default: the question, and nothing asked of the store.
        mobileData()
        val shown = panel()
        val panel = shown.panel
        assertEquals(true, shown.mode.wifiOnly)
        state(panel, "Japanese", 1).performClick()
        assertEquals(emptyList<Pair<String, Boolean>>(), shown.store.asked)
        val question = text(panel, context.getString(R.string.translator_no_wifi))
        assertTrue(visible(question))
        // Cancel: nothing.
        text(panel, context.getString(R.string.translator_cancel)).performClick()
        assertTrue(shown.store.asked.isEmpty())
        assertFalse(visible(question))
        // Download anyway: over mobile data, as the person said.
        state(panel, "Japanese", 1).performClick()
        assertTrue(visible(question))
        text(panel, context.getString(R.string.translator_download_anyway)).performClick()
        assertEquals(listOf("ja" to false), shown.store.asked)
        assertFalse(visible(question))
        // The state says it is downloading, with its percent.
        await { texts(panel).any { it == context.getString(R.string.translator_downloading, 50) } }
        assertFalse(state(panel, "Japanese", 1).isClickable)
        // Over Wi-Fi: at once, and Wi-Fi only.
        wifi()
        state(panel, "German", 0).performClick()
        assertEquals(listOf("ja" to false, "de" to true), shown.store.asked)
        assertFalse(visible(question))
        // A pack already there is not asked for again: its state does nothing.
        assertEquals(context.getString(R.string.translator_downloaded), state(panel, "Russian").text.toString())
        assertFalse(state(panel, "Russian").isClickable)
    }

    @Test fun theSearchGivesWayToTheQuestionOverMobileData() {
        mobileData()
        val shown = panel()
        val panel = shown.panel
        views(panel).filter { it.contentDescription == context.getString(R.string.translator_search) }.first().performClick()
        for (ch in "ger") padKey(panel, ch).performClick()
        rows(panel).last { visible(it) && (it.children.first() as TextView).text.toString() == "German" }.let { (it.children.toList()[1] as TextView).performClick() }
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
