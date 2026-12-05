package ly.anoma.hex.keyboard

import android.content.Context
import android.graphics.Paint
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

/** Translator mode's language panel: in the keyboard's own place while open, one full-width list of every
 * language ML Kit translates — the pairs used lately on top as chips, the downloaded languages before the rest,
 * each row its name in the keyboard's language (one line) and its pack's state. The header names the panel and
 * carries the direction as two pills, the side being edited highlighted, with a ⇄ between them; under it a
 * search over the whole list, typed on the keyboard's own pad. Google's official badge stands at the foot with a
 * link to the terms, where Google's disclaimer lives in full. */
internal class TranslatorPanel(context: Context, private val mode: TranslatorMode, private val paints: KeyPaints,
                               private val onTerms: () -> Unit = {}, private val done: () -> Unit) : LinearLayout(context) {
    private val density = resources.displayMetrics.density
    private fun dp(v: Int) = (v * density).roundToInt()
    private fun s(id: Int, vararg args: Any) = context.getString(id, *args)
    private val locale: Locale get() = resources.configuration.locales.let { if (it.size() > 0) it.get(0) else Locale.getDefault() }

    private enum class Side { From, To }

    /** The side a tap on a language edits; its pill in the header is the highlighted one. */
    private var side: Side = Side.From
    private var languages = TranslateLanguages.all(locale)
    private var states: Map<String, ModelStatus> = emptyMap()
    /** Whether the search is open: the list narrows and the pad types the query. */
    private var search = false
    private var query = ""
    /** The language whose pack waits for the person's answer over mobile data. */
    private var asking: String? = null
    private val stateViews = mutableListOf<Pair<String, TextView>>()
    /** The downloaded languages the list was laid out around: a change reorders it. */
    private var shownDownloaded: Set<String> = emptySet()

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
    /** A direction pill: a language's name, one line, the edited side filled. */
    private fun pill() = TextView(context).apply {
        gravity = Gravity.CENTER; setTextSize(TypedValue.COMPLEX_UNIT_DIP, 12f); setPadding(dp(8), 0, dp(8), 0)
        isSingleLine = true; maxLines = 1; ellipsize = TextUtils.TruncateAt.END
        minHeight = dp(32); isFocusable = true; includeFontPadding = false
    }
    private fun bindPill(view: TextView, active: Boolean) {
        view.setTextColor(if (active) paints.ink else paints.boardInk)
        view.useInter(if (active) 600 else 500)
        view.background = if (active) GradientDrawable().apply { cornerRadius = dp(16).toFloat(); setColor(paints.key) } else null
        view.isSelected = active
    }

    /** Adds [view] to this panel, taking it from any parent it still has. */
    private fun add(view: View, params: LayoutParams) {
        (view.parent as? ViewGroup)?.removeView(view)
        addView(view, params)
    }
    /** Adds [view] to [parent], taking it from any parent it still has. */
    private fun place(parent: ViewGroup, view: View, params: LayoutParams) {
        (view.parent as? ViewGroup)?.removeView(view)
        parent.addView(view, params)
    }

    // The header: the panel's name, the direction as two pills with a ⇄, and Done.
    private val title = text(s(R.string.translator_languages_title), 13.5f, paints.boardInk, 600).apply {
        maxLines = 1; ellipsize = TextUtils.TruncateAt.END; gravity = Gravity.CENTER_VERTICAL
    }
    private val fromPill = pill()
    private val toPill = pill()
    private val switcher = LinearLayout(context).apply { orientation = HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
    private val header = LinearLayout(context).apply {
        orientation = HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dp(8), dp(6), dp(8), dp(2))
    }

    // The search over the whole list: a back arrow, the query, and a clear.
    private val searchBack = TextView(context).apply {
        text = "‹"; gravity = Gravity.CENTER; setTextColor(paints.boardInk); setTextSize(TypedValue.COMPLEX_UNIT_DIP, 20f)
        useInter(500); isFocusable = true; visibility = GONE; contentDescription = s(R.string.translator_search_back)
        background = GradientDrawable().apply { cornerRadius = dp(8).toFloat(); setColor(paints.key) }
        setOnClickListener { search = false; query = ""; render() }
    }
    private val searchText = TextView(context).apply {
        gravity = Gravity.CENTER_VERTICAL; setPadding(dp(10), 0, dp(10), 0)
        setTextColor(paints.boardQuiet); setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14f); useInter(450)
        maxLines = 1; ellipsize = TextUtils.TruncateAt.END
    }
    private val searchClear = TextView(context).apply {
        text = "×"; gravity = Gravity.CENTER; setTextColor(paints.boardInk); setTextSize(TypedValue.COMPLEX_UNIT_DIP, 18f)
        useInter(500); isFocusable = true; visibility = GONE; contentDescription = s(R.string.translator_search_clear)
        background = GradientDrawable().apply { cornerRadius = dp(8).toFloat(); setColor(paints.key) }
        setOnClickListener { query = ""; render() }
    }
    private val searchBar = LinearLayout(context).apply {
        orientation = HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
        background = GradientDrawable().apply { cornerRadius = dp(10).toFloat(); setColor(paints.popup) }
        setPadding(dp(2), 0, dp(2), 0); isFocusable = true; contentDescription = s(R.string.translator_search)
        setOnClickListener { if (!search) { search = true; render() } }
    }

    /** The short line under the header when the pair needs a pack the phone hasn't got. */
    private val hint = text("", 12f, paints.boardQuiet, 500).apply {
        setPadding(dp(12), dp(2), dp(12), dp(2)); maxLines = 2; ellipsize = TextUtils.TruncateAt.END; visibility = GONE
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

    // The pairs used lately, as chips over the list.
    private val recentChips = LinearLayout(context).apply {
        orientation = HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dp(12), dp(2), dp(12), dp(2))
    }
    private val recentRow = HorizontalScrollView(context).apply { isHorizontalScrollBarEnabled = false; isFillViewport = false; visibility = GONE }

    // The list, one full-width column.
    private val list = LinearLayout(context).apply { orientation = VERTICAL }
    private val searchEmpty = TextView(context).apply {
        text = s(R.string.translator_search_empty)
        setTextColor(paints.boardQuiet); setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13f); useInter(450)
        gravity = Gravity.CENTER; setPadding(dp(12), dp(16), dp(12), dp(16)); visibility = GONE; includeFontPadding = false
    }
    private val listPage = LinearLayout(context).apply { orientation = VERTICAL }
    private val listScroll = ScrollView(context).apply { isVerticalScrollBarEnabled = false }
    private val main = LinearLayout(context).apply { orientation = VERTICAL }

    // The pad that types the search: the keyboard's own letters, a backspace and Done.
    private val pad = LinearLayout(context).apply {
        orientation = VERTICAL; setPadding(dp(4), dp(2), dp(4), dp(2)); visibility = GONE
    }

    /** Google's attribution at the foot of the panel: the official "powered by Google Translate" badge, whole,
     * at its own size (176 × 16 dp) — white on a dark board, in Google's colours on a light one — never tinted
     * nor drawn over, with the terms beside it. */
    private val badge = ImageView(context).apply {
        contentDescription = s(R.string.translator_attribution_full)
        scaleType = ImageView.ScaleType.FIT_START; adjustViewBounds = true
        setImageResource(if (paints.dark) R.drawable.google_translate_white_regular else R.drawable.google_translate_color_regular)
    }
    private val terms = text(s(R.string.translator_terms_link), 12f, paints.boardInk, 500).apply {
        isFocusable = true; paintFlags = paintFlags or Paint.UNDERLINE_TEXT_FLAG
        setOnClickListener { onTerms() }
    }
    private val footer = LinearLayout(context).apply {
        orientation = HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dp(12), dp(2), dp(12), dp(4))
    }

    init {
        orientation = VERTICAL
        // The header: the panel's name on the left, the direction in the middle, Done on the right. The two
        // outer columns share the width equally, so the switcher stays in the middle; the name gives way with an
        // ellipsis where a narrow phone has no room for it.
        place(header, title, LayoutParams(0, -2, 1f))
        place(switcher, fromPill, LayoutParams(-2, dp(32)).apply { marginEnd = dp(2) })
        val swap = chip("⇄", paints.key) { swap() }.apply {
            contentDescription = s(R.string.translator_swap)
            setPadding(0, 0, 0, 0); setTextSize(TypedValue.COMPLEX_UNIT_DIP, 16f)
        }
        place(switcher, swap, LayoutParams(dp(30), dp(30)))
        place(switcher, toPill, LayoutParams(-2, dp(32)).apply { marginStart = dp(2) })
        place(header, switcher, LayoutParams(-2, -2))
        val right = LinearLayout(context).apply { orientation = HORIZONTAL; gravity = Gravity.END or Gravity.CENTER_VERTICAL }
        place(right, chip(s(R.string.translator_done), paints.key) { done() }, LayoutParams(-2, dp(34)))
        place(header, right, LayoutParams(0, -2, 1f))
        add(header, LayoutParams(-1, -2))
        fromPill.setOnClickListener { side = Side.From; render() }
        toPill.setOnClickListener { side = Side.To; render() }

        // The search, full width under the header.
        place(searchBar, searchBack, LayoutParams(dp(32), dp(32)))
        place(searchBar, searchText, LayoutParams(0, dp(36), 1f))
        place(searchBar, searchClear, LayoutParams(dp(32), dp(32)))
        add(searchBar, LayoutParams(-1, dp(40)).apply { topMargin = dp(2); marginStart = dp(12); marginEnd = dp(12) })
        add(hint, LayoutParams(-1, -2))

        // The mobile-data question, over the list.
        place(confirmRow, confirmText, LayoutParams(0, -2, 1f))
        place(confirmRow, chip(s(R.string.translator_download_anyway), paints.key) { answer(true) },
            LayoutParams(-2, dp(34)).apply { marginStart = dp(6) })
        place(confirmRow, chip(s(R.string.translator_cancel), paints.key) { answer(false) },
            LayoutParams(-2, dp(34)).apply { marginStart = dp(6) })
        add(confirmRow, LayoutParams(-1, -2))

        // The list page: the recent pairs, then every language in one scroll.
        place(recentRow, recentChips, LayoutParams(-2, -2))
        place(listPage, list, LayoutParams(-1, -2))
        place(listPage, searchEmpty, LayoutParams(-1, -2))
        place(listScroll, listPage, LayoutParams(-1, -2))
        place(main, recentRow, LayoutParams(-1, -2))
        place(main, listScroll, LayoutParams(-1, 0, 1f))
        add(main, LayoutParams(-1, 0, 1f))

        // The pad that types the search, above the attribution.
        buildPad()
        add(pad, LayoutParams(-1, -2))

        // Google's badge and the terms, one line at the foot.
        place(footer, badge, LayoutParams(-2, dp(16)))
        place(footer, terms, LayoutParams(-2, -2).apply { marginStart = dp(8) })
        add(footer, LayoutParams(-1, -2))
        render()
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

    /** A language chosen for the side being edited: the other side gives way when it would be the same language,
     * the search ends, and a missing pack is asked for. */
    private fun choose(lang: TranslateLang) {
        val p = mode.pair
        mode.pair = when (side) {
            Side.From -> if (lang == p.to) TranslatePair(lang, p.from) else TranslatePair(lang, p.to)
            Side.To -> if (lang == p.from) TranslatePair(p.to, lang) else TranslatePair(p.from, lang)
        }
        search = false; query = ""
        render()
        if (states[lang.code] == ModelStatus.Missing) ask(lang)
    }

    /** A person asked for a pack: at once, or over mobile data after the panel's question. */
    private fun ask(lang: TranslateLang) {
        when (DownloadRules.asked(mode.wifiOnly, mode.onWifi())) {
            DownloadRules.Verdict.Start -> mode.download(lang.code)
            DownloadRules.Verdict.Ask -> { asking = lang.code; render() }
        }
    }

    private fun answer(yes: Boolean) {
        val code = asking ?: return
        asking = null
        if (yes) mode.download(code, overMobileData = true)
        render()
    }

    /** The whole panel again: the header, the search, the hint, the list and the pad. */
    private fun render() {
        renderHeader()
        renderSearchBar()
        renderHint()
        confirmRow.visibility = if (asking != null) VISIBLE else GONE
        renderRecent()
        renderList()
        pad.visibility = if (search) VISIBLE else GONE
        recentRow.visibility = if (!search && recentChips.childCount > 0) VISIBLE else GONE
    }

    private fun renderHeader() {
        fromPill.text = mode.pair.from.name(locale)
        toPill.text = mode.pair.to.name(locale)
        fromPill.contentDescription = s(R.string.translator_side_from, mode.pair.from.name(locale))
        toPill.contentDescription = s(R.string.translator_side_to, mode.pair.to.name(locale))
        bindPill(fromPill, side == Side.From)
        bindPill(toPill, side == Side.To)
        switcher.contentDescription = s(R.string.translator_direction, mode.pair.label)
    }

    private fun renderSearchBar() {
        searchBack.visibility = if (search) VISIBLE else GONE
        searchClear.visibility = if (search && query.isNotEmpty()) VISIBLE else GONE
        val typed = search && query.isNotEmpty()
        searchText.text = if (typed) query else s(R.string.translator_search)
        searchText.setTextColor(if (typed) paints.boardInk else paints.boardQuiet)
    }

    /** The pairs used lately as chips, at most [RECENT_SHOWN], the current pair left out (the header already
     * names it): a tap takes the pair and returns the keys. */
    private fun renderRecent() {
        recentChips.removeAllViews()
        for (pair in mode.recent.filter { it != mode.pair }.take(RECENT_SHOWN)) {
            val chip = chip(pair.label, paints.key) { mode.pair = pair; done() }
            chip.contentDescription = s(R.string.translator_pick_recent, pair.label)
            place(recentChips, chip, LayoutParams(-2, dp(32)).apply { marginEnd = dp(6) })
        }
    }

    /** The list in its order: the downloaded languages first, then the rest, each alphabetically; while the
     * search is open, only what matches. */
    private fun renderList() {
        stateViews.clear()
        val shown = if (search) ordered().filter { TranslatorSearch.matches(it, query, locale) } else ordered()
        fill(shown)
        searchEmpty.visibility = if (search && shown.isEmpty()) VISIBLE else GONE
        shownDownloaded = states.filterValues { it == ModelStatus.Downloaded }.keys
    }

    /** Downloaded languages before the rest, each already sorted by its name in the keyboard's language. */
    private fun ordered(): List<TranslateLang> {
        val downloaded = languages.filter { states[it.code] == ModelStatus.Downloaded }
        val rest = languages.filter { states[it.code] != ModelStatus.Downloaded }
        return downloaded + rest
    }

    private fun fill(shown: List<TranslateLang>) {
        list.removeAllViews()
        for (lang in shown) {
            val row = row(lang)
            place(list, row, LayoutParams(-1, dp(48)))
        }
    }

    /** A language's row: its name on one line, and its pack's state compactly on the right — a tap chooses the
     * language for the side being edited (and asks for a missing pack), the state's own tap asks for it alone. */
    private fun row(lang: TranslateLang): View {
        val chosen = if (side == Side.From) mode.pair.from == lang else mode.pair.to == lang
        val line = LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL; minimumHeight = dp(48); isFocusable = true
            setPadding(dp(12), 0, dp(8), 0); isSelected = chosen
            if (chosen) background = GradientDrawable().apply { cornerRadius = dp(10).toFloat(); setColor(paints.key) }
        }
        val name = text(lang.name(locale), 15f, if (chosen) paints.ink else paints.boardInk, if (chosen) 600 else 450).apply {
            isSingleLine = true; maxLines = 1; ellipsize = TextUtils.TruncateAt.END
        }
        val state = TextView(context).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_DIP, 12f); useInter(500); gravity = Gravity.CENTER
            maxLines = 1; setPadding(dp(8), dp(2), dp(8), dp(2)); includeFontPadding = false
        }
        stateViews.add(lang.code to state)
        bindState(state, lang)
        place(line, name, LayoutParams(0, -2, 1f))
        place(line, state, LayoutParams(-2, -2).apply { marginStart = dp(8) })
        line.setOnClickListener { choose(lang) }
        line.contentDescription = s(R.string.translator_language_row, lang.name(locale), stateText(lang))
        return line
    }

    /** What a language's state says, and what a tap on it does. */
    private fun bindState(view: TextView, lang: TranslateLang) {
        view.background = null
        view.setOnClickListener(null); view.isClickable = false
        when (val status = states[lang.code] ?: ModelStatus.Missing) {
            ModelStatus.Downloaded -> {
                view.text = "✓"; view.setTextColor(paints.boardQuiet)
            }
            is ModelStatus.Downloading -> {
                view.text = s(R.string.translator_downloading_compact, status.percent); view.setTextColor(paints.boardInk)
            }
            ModelStatus.Missing -> {
                view.text = s(R.string.translator_download_compact); view.setTextColor(paints.ink)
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

    /** The states changed under the panel: each row's own state again, the hint, and the list's order when a
     * pack arrived. */
    private fun updateStates() {
        for ((code, view) in stateViews) TranslateLanguages.of(code)?.let { lang ->
            bindState(view, lang)
            (view.parent as? View)?.contentDescription = s(R.string.translator_language_row, lang.name(locale), stateText(lang))
        }
        renderHint()
        val now = states.filterValues { it == ModelStatus.Downloaded }.keys
        if (now != shownDownloaded) renderList()
    }

    /** The short line under the header when a side's pack is missing: "Download: Italian". */
    private fun renderHint() {
        val missing = listOf(mode.pair.from, mode.pair.to).distinct().filter { states[it.code] == ModelStatus.Missing }
        hint.visibility = if (missing.isEmpty()) GONE else VISIBLE
        if (missing.isNotEmpty()) hint.text = s(R.string.translator_download_hint, missing.joinToString(", ") { it.name(locale) })
    }

    /** The pad that types the search: the keyboard's own letters, a backspace and Done. */
    private fun buildPad() {
        pad.removeAllViews()
        val rows = KeyboardLetters.rows(if (locale.language == "ru") "ru" else "en")
        rows.forEachIndexed { index, letters ->
            val line = LinearLayout(context).apply { orientation = HORIZONTAL; gravity = Gravity.CENTER }
            line.setPadding(dp(4) * index, 0, dp(4) * index, 0)
            for (ch in letters) {
                val key = padKey(ch.toString()) { query += ch.toString(); render() }
                place(line, key, LayoutParams(0, dp(32), 1f).apply { marginStart = dp(2); marginEnd = dp(2) })
            }
            place(pad, line, LayoutParams(-1, -2).apply { topMargin = dp(3) })
        }
        val tools = LinearLayout(context).apply { orientation = HORIZONTAL; gravity = Gravity.CENTER }
        val back = padKey("⌫") { if (query.isNotEmpty()) { query = query.dropLast(1); render() } }
        place(tools, back, LayoutParams(0, dp(32), 1f).apply { marginStart = dp(2); marginEnd = dp(2) })
        val finish = padKey(s(R.string.translator_done)) { search = false; query = ""; render() }
        place(tools, finish, LayoutParams(0, dp(32), 2f).apply { marginStart = dp(2); marginEnd = dp(2) })
        place(pad, tools, LayoutParams(-1, -2).apply { topMargin = dp(3) })
    }

    private fun padKey(label: String, click: () -> Unit) = TextView(context).apply {
        text = label; gravity = Gravity.CENTER; setTextColor(paints.boardInk)
        setTextSize(TypedValue.COMPLEX_UNIT_DIP, 16f); useInter(500); isFocusable = true
        background = GradientDrawable().apply { cornerRadius = dp(6).toFloat(); setColor(paints.key) }
        setOnClickListener { click() }
    }

    private companion object {
        /** The pairs the panel shows on top: the newest three. */
        const val RECENT_SHOWN = 3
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
