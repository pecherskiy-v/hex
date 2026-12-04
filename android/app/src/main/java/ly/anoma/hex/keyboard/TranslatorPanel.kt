package ly.anoma.hex.keyboard

import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import ly.anoma.hex.R
import ly.anoma.hex.useInter
import java.util.Locale
import kotlin.math.roundToInt

/** Translator mode's language panel: in the keyboard's own place while open, with every language ML Kit
 * translates in two columns — the one the person writes in and the one that goes into the field — each
 * searched by its name in the keyboard's language, a ⇄ that swaps them, the pairs used lately on top, each
 * language's pack state (one pack per language, never per pair), and Done, which brings the keys back.
 * Google's official badge stands under the header: the phone's translation is Google's. */
internal class TranslatorPanel(context: Context, private val mode: TranslatorMode, private val paints: KeyPaints,
                               private val done: () -> Unit) : LinearLayout(context) {
    private val density = resources.displayMetrics.density
    private fun dp(v: Int) = (v * density).roundToInt()
    private fun s(id: Int, vararg args: Any) = context.getString(id, *args)
    private val locale: Locale get() = resources.configuration.locales.let { if (it.size() > 0) it.get(0) else Locale.getDefault() }

    private enum class Side { From, To }

    private var languages = TranslateLanguages.all(locale)
    private var states: Map<String, ModelStatus> = emptyMap()
    /** The column being searched, or null while both lists show. */
    private var search: Side? = null
    private var query = ""
    /** The language whose pack waits for the person's answer over mobile data. */
    private var asking: String? = null
    private val stateViews = mutableListOf<Pair<String, TextView>>()

    private fun text(value: String, size: Float, color: Int, weight: Int = 450) = TextView(context).apply {
        text = value; setTextColor(color); setTextSize(TypedValue.COMPLEX_UNIT_DIP, size); useInter(weight)
        includeFontPadding = false
    }
    private fun chip(value: String, color: Int, click: (() -> Unit)? = null) = TextView(context).apply {
        text = value; gravity = Gravity.CENTER; setTextColor(paints.ink); setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14f)
        useInter(500); setPadding(dp(12), 0, dp(12), 0); isFocusable = true
        background = GradientDrawable().apply { cornerRadius = dp(8).toFloat(); setColor(color) }
        click?.let { setOnClickListener { it() } }
    }
    private fun add(view: View, params: LayoutParams) {
        (view.parent as? ViewGroup)?.removeView(view)
        addView(view, params)
    }
    private fun place(parent: ViewGroup, view: View, params: LayoutParams) {
        (view.parent as? ViewGroup)?.removeView(view)
        parent.addView(view, params)
    }

    // The header: the panel's name, the direction always visible, and Done.
    private val direction = TextView(context).apply {
        setTextColor(paints.ink); setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14f); useInter(600)
        gravity = Gravity.CENTER; setPadding(dp(10), 0, dp(10), 0); isFocusable = false
        background = GradientDrawable().apply { cornerRadius = dp(8).toFloat(); setColor(paints.key) }
    }
    private val header = LinearLayout(context).apply { orientation = HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dp(12), dp(6), dp(8), dp(2)) }
    /** Google's attribution on the panel: the official "powered by Google Translate" badge, whole, at its own
     * size (176 × 16 dp) — white on a dark board, in Google's colours on a light one — never tinted nor drawn over. */
    private val badge = ImageView(context).apply {
        contentDescription = s(R.string.translator_attribution_full)
        scaleType = ImageView.ScaleType.FIT_START; adjustViewBounds = true
        setImageResource(if (paints.dark) R.drawable.google_translate_white_regular else R.drawable.google_translate_color_regular)
    }
    private val recentChips = LinearLayout(context).apply { orientation = HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dp(12), dp(2), dp(12), dp(2)) }
    private val recentRow = HorizontalScrollView(context).apply { isHorizontalScrollBarEnabled = false; isFillViewport = false }
    private val modelsLine = TextView(context).apply {
        setTextColor(paints.boardQuiet); setTextSize(TypedValue.COMPLEX_UNIT_DIP, 12f); useInter(450)
        maxLines = 2; ellipsize = TextUtils.TruncateAt.END; setPadding(dp(12), dp(2), dp(12), dp(2))
        includeFontPadding = false
    }
    /** The question a person's download asks over mobile data, and its two answers. */
    private val confirmRow = LinearLayout(context).apply {
        orientation = HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dp(12), dp(2), dp(8), dp(2)); visibility = GONE
    }
    private val confirmText = TextView(context).apply {
        text = s(R.string.translator_no_wifi)
        setTextColor(paints.boardInk); setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13f); useInter(450); maxLines = 2
        includeFontPadding = false
    }

    // The two columns, each a name, a search field and the languages.
    private val fromSearch = searchField(Side.From)
    private val toSearch = searchField(Side.To)
    private val fromList = LinearLayout(context).apply { orientation = VERTICAL }
    private val toList = LinearLayout(context).apply { orientation = VERTICAL }
    private val columns = LinearLayout(context).apply { orientation = HORIZONTAL; setPadding(dp(6), 0, dp(6), 0) }

    // Searching one column: its list takes the panel and the pad below types the name.
    private val searchTitle = TextView(context).apply {
        setTextColor(paints.boardQuiet); setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13f); useInter(600); gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(12), dp(4), dp(4), dp(2)); includeFontPadding = false
    }
    private val queryText = TextView(context).apply {
        setTextColor(paints.boardInk); setTextSize(TypedValue.COMPLEX_UNIT_DIP, 15f); useInter(500); gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(10), 0, dp(10), 0); maxLines = 1; ellipsize = TextUtils.TruncateAt.END
        background = GradientDrawable().apply { cornerRadius = dp(8).toFloat(); setColor(paints.popup) }
    }
    private val searchList = LinearLayout(context).apply { orientation = VERTICAL }
    private val searchScroll = ScrollView(context).apply { isVerticalScrollBarEnabled = false }
    private val searchEmpty = TextView(context).apply {
        setTextColor(paints.boardQuiet); setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13f); useInter(450)
        gravity = Gravity.CENTER; setPadding(dp(12), dp(16), dp(12), dp(16)); visibility = GONE; includeFontPadding = false
    }
    private val pad = LinearLayout(context).apply { orientation = VERTICAL; setPadding(dp(4), dp(2), dp(4), dp(4)) }
    private val choose = LinearLayout(context).apply { orientation = VERTICAL }
    private val searching = LinearLayout(context).apply { orientation = VERTICAL }
    /** Google's disclaimer under the lists, verbatim and in capitals as Google asks, small: it stands at the
     * foot of the panel, under the two columns. */
    private val disclaimer = text(s(R.string.translator_disclaimer), 8.5f, paints.boardQuiet, 450).apply {
        setPadding(dp(12), dp(3), dp(12), dp(4))
    }

    init {
        orientation = VERTICAL
        place(header, text(s(R.string.translator_languages_title), 17f, paints.boardInk, 600), LayoutParams(0, -2, 1f))
        place(header, direction, LayoutParams(-2, dp(34)).apply { marginEnd = dp(6) })
        place(header, chip(s(R.string.translator_done), paints.key) { done() }, LayoutParams(-2, dp(36)))
        add(header, LayoutParams(-1, -2))
        add(badge, LayoutParams(-2, dp(16)).apply { gravity = Gravity.START; marginStart = dp(12); marginEnd = dp(12) })
        (recentChips.parent as? ViewGroup)?.removeView(recentChips)
        recentRow.addView(recentChips)
        place(confirmRow, confirmText, LayoutParams(0, -2, 1f))
        place(confirmRow, chip(s(R.string.translator_download_anyway), paints.key) { answer(true) },
            LayoutParams(-2, dp(34)).apply { marginStart = dp(6) })
        place(confirmRow, chip(s(R.string.translator_cancel), paints.key) { answer(false) },
            LayoutParams(-2, dp(34)).apply { marginStart = dp(6) })
        place(columns, column(Side.From, fromSearch, fromList), LayoutParams(0, -1, 1f))
        val swap = chip("⇄", paints.key) { swap() }.apply {
            contentDescription = s(R.string.translator_swap)
        }
        place(columns, swap, LayoutParams(dp(40), dp(40)).apply { gravity = Gravity.CENTER_VERTICAL; marginStart = dp(4); marginEnd = dp(4) })
        place(columns, column(Side.To, toSearch, toList), LayoutParams(0, -1, 1f))
        place(choose, recentRow, LayoutParams(-1, -2))
        place(choose, modelsLine, LayoutParams(-1, -2))
        place(choose, confirmRow, LayoutParams(-1, -2))
        place(choose, columns, LayoutParams(-1, 0, 1f))
        place(choose, disclaimer, LayoutParams(-1, -2))
        add(choose, LayoutParams(-1, 0, 1f))
        // The search view: back to both lists, the query, and the list under it.
        val searchHead = LinearLayout(context).apply { orientation = HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dp(6), dp(4), dp(8), dp(2)) }
        place(searchHead, chip("‹", paints.key) { search = null; query = ""; render() }.apply {
            contentDescription = s(R.string.translator_search_back)
        }, LayoutParams(dp(36), dp(36)))
        place(searchHead, searchTitle, LayoutParams(-2, -2))
        place(searchHead, queryText, LayoutParams(0, dp(34), 1f).apply { marginStart = dp(6) })
        place(searchHead, chip("×", paints.key) { query = ""; render() }.apply {
            contentDescription = s(R.string.translator_search_clear)
        }, LayoutParams(dp(36), dp(36)).apply { marginStart = dp(6) })
        place(searching, searchHead, LayoutParams(-1, -2))
        val searchPage = LinearLayout(context).apply { orientation = VERTICAL }
        place(searchPage, searchList, LayoutParams(-1, -2))
        place(searchPage, searchEmpty, LayoutParams(-1, -2))
        place(searchScroll, searchPage, LayoutParams(-1, -2))
        place(searching, searchScroll, LayoutParams(-1, 0, 1f))
        buildPad()
        place(searching, pad, LayoutParams(-1, -2))
        add(searching, LayoutParams(-1, 0, 1f))
        render()
    }

    /** A column's search field: its tap starts searching that column. */
    private fun searchField(side: Side) = TextView(context).apply {
        text = s(R.string.translator_search)
        gravity = Gravity.CENTER_VERTICAL; setPadding(dp(10), 0, dp(10), 0)
        setTextColor(paints.boardQuiet); setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13f); useInter(450)
        maxLines = 1; ellipsize = TextUtils.TruncateAt.END; isFocusable = true
        contentDescription = s(R.string.translator_search)
        background = GradientDrawable().apply { cornerRadius = dp(8).toFloat(); setColor(paints.popup) }
        setOnClickListener { search = side; query = ""; asking = null; render() }
    }

    /** One of the two columns: its name, its search field, and its languages in a scroll. */
    private fun column(side: Side, search: TextView, list: LinearLayout): LinearLayout = LinearLayout(context).apply {
        orientation = VERTICAL
        place(this, text(s(if (side == Side.From) R.string.translator_from else R.string.translator_to), 12f, paints.boardQuiet, 600)
            .apply { setPadding(dp(8), dp(4), dp(8), dp(2)); includeFontPadding = false }, LayoutParams(-1, -2))
        place(this, search, LayoutParams(-1, dp(32)).apply { topMargin = dp(2) })
        val scroll = ScrollView(context).apply { isVerticalScrollBarEnabled = false }
        place(scroll, list, LayoutParams(-1, -2))
        place(this, scroll, LayoutParams(-1, 0, 1f))
    }

    /** The panel opens: it gets the packs' state now and every change while it is shown. */
    fun opened() {
        mode.watch { fresh -> states = fresh; updateStates() }
        render()
    }

    /** The panel closed: it stops listening. */
    fun closed() = mode.unwatch()

    override fun onDetachedFromWindow() { closed(); super.onDetachedFromWindow() }

    private fun swap() { mode.pair = mode.pair.swapped(); asking = null; render() }

    /** A language chosen for [side]: the other side gives way when it would be the same language, and the
     * search, if the language was found in it, ends with both lists back. */
    private fun choose(side: Side, lang: TranslateLang) {
        val p = mode.pair
        mode.pair = when (side) {
            Side.From -> if (lang == p.to) TranslatePair(lang, p.from) else TranslatePair(lang, p.to)
            Side.To -> if (lang == p.from) TranslatePair(p.to, lang) else TranslatePair(p.from, lang)
        }
        search = null; query = ""; asking = null
        render()
    }

    /** A person asked for a pack: at once, or over mobile data after the panel's question. */
    private fun ask(lang: TranslateLang) {
        when (DownloadRules.asked(mode.wifiOnly, mode.onWifi())) {
            DownloadRules.Verdict.Start -> mode.download(lang.code)
            // The question stands over the two columns, so the search gives way to them.
            DownloadRules.Verdict.Ask -> { search = null; query = ""; asking = lang.code; render() }
        }
    }

    private fun answer(yes: Boolean) {
        val code = asking ?: return
        asking = null
        if (yes) mode.download(code, overMobileData = true)
        render()
    }

    /** The whole panel again: both columns and what stands over them, or the one being searched. */
    private fun render() {
        stateViews.clear()
        val side = search
        choose.visibility = if (side == null) VISIBLE else GONE
        searching.visibility = if (side == null) GONE else VISIBLE
        confirmRow.visibility = if (asking != null && side == null) VISIBLE else GONE
        direction.text = mode.pair.label
        direction.contentDescription = s(R.string.translator_pair, mode.pair.label)
        if (side != null) renderSearch(side) else {
            renderRecent()
            renderModels()
            fromSearch.text = s(R.string.translator_search)
            toSearch.text = s(R.string.translator_search)
            fill(fromList, Side.From, languages)
            fill(toList, Side.To, languages)
        }
    }

    /** The pairs used lately, as chips: a tap takes the pair and returns the keys. */
    private fun renderRecent() {
        recentChips.removeAllViews()
        val pairs = mode.recent.ifEmpty { listOf(mode.pair) }.take(TranslatorOptions.MOST)
        recentRow.visibility = if (pairs.isEmpty()) GONE else VISIBLE
        for (pair in pairs) {
            val chip = chip(pair.label, paints.key) { mode.pair = pair; done() }
            chip.contentDescription = s(R.string.translator_pick_recent, pair.label)
            (chip.parent as? ViewGroup)?.removeView(chip)
            recentChips.addView(chip, LayoutParams(-2, dp(32)).apply { marginEnd = dp(6) })
        }
    }

    /** One line saying what the pair needs, pack by pack: one per language, never per pair. */
    private fun renderModels() {
        val pair = mode.pair
        modelsLine.text = s(R.string.translator_needed_models,
            listOf(pair.from, pair.to).distinct().joinToString(", ") { modelText(it) })
    }

    private fun modelText(lang: TranslateLang): String = when (val status = states[lang.code]) {
        ModelStatus.Downloaded -> s(R.string.translator_model_ok, lang.name(locale))
        is ModelStatus.Downloading -> s(R.string.translator_model_downloading, lang.name(locale), status.percent)
        else -> s(R.string.translator_model_missing, lang.name(locale))
    }

    /** The one column being searched: its name, the query, and the names that match. */
    private fun renderSearch(side: Side) {
        stateViews.clear()
        searchTitle.text = s(if (side == Side.From) R.string.translator_from else R.string.translator_to)
        queryText.text = query.ifEmpty { s(R.string.translator_search) }
        queryText.setTextColor(if (query.isEmpty()) paints.boardQuiet else paints.boardInk)
        val wanted = query.trim().lowercase(locale)
        val shown = languages.filter { TranslatorSearch.matches(it, wanted, locale) }
        fill(searchList, side, shown)
        searchEmpty.visibility = if (shown.isEmpty()) VISIBLE else GONE
        searchEmpty.text = s(R.string.translator_search_empty)
    }

    private fun fill(list: LinearLayout, side: Side, shown: List<TranslateLang>) {
        list.removeAllViews()
        for (lang in shown) {
            val row = row(lang, side)
            (row.parent as? ViewGroup)?.removeView(row)
            list.addView(row, LayoutParams(-1, -2))
        }
    }

    /** A language's row: its name (a tap chooses it) and its pack's state (a tap downloads it). */
    private fun row(lang: TranslateLang, side: Side): View {
        val line = LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL; minimumHeight = dp(38); isFocusable = true; setPadding(dp(8), 0, dp(8), 0)
        }
        val chosen = if (side == Side.From) mode.pair.from == lang else mode.pair.to == lang
        val name = text(lang.name(locale), 15f, if (chosen) paints.ink else paints.boardInk, if (chosen) 600 else 450)
        val state = TextView(context).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_DIP, 12f); useInter(500); gravity = Gravity.CENTER
            maxLines = 1; setPadding(dp(8), dp(2), dp(8), dp(2)); includeFontPadding = false
        }
        stateViews.add(lang.code to state)
        bindState(state, lang)
        place(line, name, LayoutParams(0, -2, 1f))
        place(line, state, LayoutParams(-2, -2).apply { marginStart = dp(6) })
        line.setOnClickListener { choose(side, lang) }
        line.contentDescription = s(R.string.translator_language_row, lang.name(locale), stateText(lang))
        return line
    }

    /** What a language's state says, and what a tap on it does. */
    private fun bindState(view: TextView, lang: TranslateLang) {
        view.background = null
        when (val status = states[lang.code] ?: ModelStatus.Missing) {
            ModelStatus.Downloaded -> {
                view.text = s(R.string.translator_downloaded); view.setTextColor(paints.boardQuiet)
                view.setOnClickListener(null); view.isClickable = false
            }
            is ModelStatus.Downloading -> {
                view.text = s(R.string.translator_downloading, status.percent); view.setTextColor(paints.boardInk)
                view.setOnClickListener(null); view.isClickable = false
            }
            ModelStatus.Missing -> {
                view.text = s(R.string.translator_download_size); view.setTextColor(paints.ink)
                view.background = GradientDrawable().apply { cornerRadius = dp(8).toFloat(); setColor(paints.key) }
                view.isClickable = true
                view.setOnClickListener { ask(lang) }
            }
        }
    }

    private fun stateText(lang: TranslateLang): String = when (val status = states[lang.code] ?: ModelStatus.Missing) {
        ModelStatus.Downloaded -> s(R.string.translator_downloaded)
        is ModelStatus.Downloading -> s(R.string.translator_downloading, status.percent)
        ModelStatus.Missing -> s(R.string.translator_download_size)
    }

    /** The states changed under the panel: each row's own words again, and the line above the lists. */
    private fun updateStates() {
        for ((code, view) in stateViews) TranslateLanguages.of(code)?.let { lang ->
            bindState(view, lang)
            (view.parent as? View)?.contentDescription = s(R.string.translator_language_row, lang.name(locale), stateText(lang))
        }
        if (search == null) renderModels()
    }

    /** The pad that types the search: the keyboard's own letters, a backspace and Done. */
    private fun buildPad() {
        pad.removeAllViews()
        val rows = KeyboardLetters.rows(if (locale.language == "ru") "ru" else "en")
        rows.forEachIndexed { index, letters ->
            val line = LinearLayout(context).apply { orientation = HORIZONTAL; gravity = Gravity.CENTER }
            line.setPadding(dp(4) * index, 0, dp(4) * index, 0)
            for (ch in letters) {
                val key = padKey(ch.toString()) { query += ch.toString(); renderSearch(search!!) }
                (key.parent as? ViewGroup)?.removeView(key)
                line.addView(key, LayoutParams(0, dp(32), 1f).apply { marginStart = dp(2); marginEnd = dp(2) })
            }
            (line.parent as? ViewGroup)?.removeView(line)
            pad.addView(line, LayoutParams(-1, -2).apply { topMargin = dp(3) })
        }
        val tools = LinearLayout(context).apply { orientation = HORIZONTAL; gravity = Gravity.CENTER }
        val back = padKey("⌫") { if (query.isNotEmpty()) { query = query.dropLast(1); renderSearch(search!!) } }
        (back.parent as? ViewGroup)?.removeView(back)
        tools.addView(back, LayoutParams(0, dp(32), 1f).apply { marginStart = dp(2); marginEnd = dp(2) })
        val finish = padKey(s(R.string.translator_done)) { search = null; query = ""; render() }
        (finish.parent as? ViewGroup)?.removeView(finish)
        tools.addView(finish, LayoutParams(0, dp(32), 2f).apply { marginStart = dp(2); marginEnd = dp(2) })
        (tools.parent as? ViewGroup)?.removeView(tools)
        pad.addView(tools, LayoutParams(-1, -2).apply { topMargin = dp(3) })
    }

    private fun padKey(label: String, click: () -> Unit) = TextView(context).apply {
        text = label; gravity = Gravity.CENTER; setTextColor(paints.boardInk)
        setTextSize(TypedValue.COMPLEX_UNIT_DIP, 16f); useInter(500); isFocusable = true
        background = GradientDrawable().apply { cornerRadius = dp(6).toFloat(); setColor(paints.key) }
        setOnClickListener { click() }
    }
}

/** Whether a language is found by what was typed in the panel's search: a part of its name in the keyboard's
 * language, of its English name, or of its code at the start. An empty query finds everything. */
internal object TranslatorSearch {
    fun matches(lang: TranslateLang, query: String, locale: Locale): Boolean {
        val wanted = query.trim().lowercase(locale)
        if (wanted.isEmpty()) return true
        return lang.name(locale).lowercase(locale).contains(wanted) ||
            lang.english.lowercase(Locale.ROOT).contains(wanted) ||
            lang.code.lowercase(Locale.ROOT).startsWith(wanted) ||
            lang.tag.lowercase(Locale.ROOT).startsWith(wanted)
    }
}
