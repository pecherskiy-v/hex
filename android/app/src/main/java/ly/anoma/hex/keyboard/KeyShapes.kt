package ly.anoma.hex.keyboard

import android.content.Context
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.graphics.drawable.StateListDrawable
import kotlin.math.abs
import ly.anoma.hex.R
import ly.anoma.hex.words.Json
import ly.anoma.hex.words.StrictJson

/** Settings › Оформление › Key constructor: the shape a key's keycap is drawn as. A shape is only what
 * is drawn — a tap still lands anywhere in the key's rectangle, as it always did (KeyRowLayout's
 * targets), never mind the shape's edges — and every shape holds its label whole inside it:
 * [letterScale] shrinks the label the closer the figure's edges close in, so none of it spills out
 * onto the board behind. */
internal enum class KeyShape(val key: String, val label: Int, internal val letterScale: Float) {
    /** The keycap as the keyboard always drew it, at Оформление's own corner. */
    Plain("plain", R.string.key_shape_plain, 1f),
    Circle("circle", R.string.key_shape_circle, 1f),
    /** A square whose corners round well in. */
    Square("square", R.string.key_shape_square, 0.92f),
    Cloud("cloud", R.string.key_shape_cloud, 0.85f),
    Heart("heart", R.string.key_shape_heart, 0.78f),
    Star("star", R.string.key_shape_star, 0.78f),
    Drop("drop", R.string.key_shape_drop, 0.8f);

    companion object { fun of(key: String?) = entries.firstOrNull { it.key == key } }
}

/** The Key constructor's groups, set together: the letters, the digits (the number row and the pads'
 * keys), the service keys — shift, delete, ?123, comma, period, the language key, the emoji key — the
 * space bar and Enter. Any one key can step out of its group with a choice of its own. */
internal enum class KeyGroup(val key: String, val label: Int) {
    Letters("letters", R.string.key_group_letters),
    Digits("digits", R.string.key_group_digits),
    Service("service", R.string.key_group_service),
    Space("space", R.string.key_group_space),
    Enter("enter", R.string.key_group_enter);

    companion object { fun of(key: String?) = entries.firstOrNull { it.key == key } }
}

/** One choice of the Key constructor: the shape, the fill, the fill's transparency in whole percents
 * (so the board, or a photo on it, shows through) and the label's ink. Each null keeps what the
 * keyboard would draw anyway; the ink null takes the one that reads ([Contrast.inkOn]) against what
 * the translucent fill lands on. */
internal data class KeyChoice(val shape: KeyShape? = null, val fill: Int? = null, val alpha: Int? = null, val ink: Int? = null) {
    /** Nothing chosen: the key as the keyboard always drew it. */
    val none get() = shape == null && fill == null && alpha == null && ink == null
}

/** A key's own look, resolved for drawing: its shape; its fill carrying its own transparency, so what
 * sits under it shows through; the fill pressed; and the ink its label takes. */
internal class DrawnKey(val shape: KeyShape, val fill: Int, val pressed: Int, val ink: Int)

/** Settings › Оформление › Key constructor's own choices, kept as JSON in the typing preferences —
 * {"groups":{"letters":{"shape":"circle","fill":"#DC2626"}},"keys":{"а":{"shape":"heart"}}} — a
 * group's choice under "groups" by its name, a single key's own under "keys", written here and read
 * strictly, as the words file is ([StrictJson]), the shaping pure for tests. */
internal class KeyDesigns(context: Context) {
    private val prefs = context.getSharedPreferences("typing", Context.MODE_PRIVATE)

    /** The choice a key of [group] named [id] draws: its own first, each field it leaves open
     * falling back to its group's, else the keyboard's own. */
    fun choice(group: KeyGroup, id: String?): KeyChoice {
        val (groups, keys) = read()
        val g = groups[group] ?: KeyChoice()
        val k = id?.let { keys[it] } ?: KeyChoice()
        return KeyChoice(k.shape ?: g.shape, k.fill ?: g.fill, k.alpha ?: g.alpha, k.ink ?: g.ink)
    }

    /** The choice as kept for [group] itself, or the key [id] itself, its group's not standing under
     * it — what the constructor's editor shows for that one scope. */
    fun kept(group: KeyGroup, id: String?): KeyChoice {
        val (groups, keys) = read()
        return if (id != null) keys[id] ?: KeyChoice() else groups[group] ?: KeyChoice()
    }

    /** The [choice] as kept for [group] itself, or the key [id] itself. */
    fun put(group: KeyGroup, id: String?, choice: KeyChoice) {
        if (id != null) putKey(id, choice) else putGroup(group, choice)
    }

    /** [group]'s choice as given; an empty one takes the group back to the keyboard's own keys. */
    fun putGroup(group: KeyGroup, choice: KeyChoice) {
        val (groups, keys) = read()
        prefs.edit().putString(KEY, join(shaped(groups, group, choice), keys)).apply()
    }

    /** The key [id]'s own choice as given; an empty one returns it to its group's. */
    fun putKey(id: String, choice: KeyChoice) {
        val (groups, keys) = read()
        prefs.edit().putString(KEY, join(groups, shaped(keys, id, choice))).apply()
    }

    /** Everything back to the keys as the keyboard always drew them. */
    fun clear() { prefs.edit().remove(KEY).apply() }

    /** The JSON exactly as kept, or null while nothing is chosen. */
    fun text(): String? = prefs.getString(KEY, null)

    private fun read(): Pair<Map<KeyGroup, KeyChoice>, Map<String, KeyChoice>> = parse(prefs.getString(KEY, null))

    companion object {
        /** The typing preferences' own name for the JSON. */
        const val KEY = "keyDesigns"
        /** The palette the constructor offers: black and white first, then eight colours a label reads on
         * ([Contrast.inkOn] proves). «По умолчанию» — no colour of one's own — stands ahead of them all,
         * but only in the palette itself, never among its colours. */
        val palette = intArrayOf(0x000000, 0xFFFFFF, 0xDC2626, 0xEA580C, 0xD97706, 0x16A34A, 0x0D9488, 0x2563EB, 0x7C3AED, 0xDB2777)

        /** The JSON as kept: a group's choice under "groups" by its name, a single key's under "keys"
         * by its own. Anything else the file says is left out, so a hand-edited mess never breaks the
         * keys; a choice nothing valid names is dropped with it. */
        fun parse(json: String?): Pair<Map<KeyGroup, KeyChoice>, Map<String, KeyChoice>> {
            if (json.isNullOrEmpty()) return emptyMap<KeyGroup, KeyChoice>() to emptyMap()
            val obj = runCatching { StrictJson.parse(json) as? Json.Obj }.getOrNull()
                ?: return emptyMap<KeyGroup, KeyChoice>() to emptyMap()
            val groups = LinkedHashMap<KeyGroup, KeyChoice>()
            val keys = LinkedHashMap<String, KeyChoice>()
            obj.members.forEach { (name, value) ->
                when (name) {
                    "groups" -> (value as? Json.Obj)?.members?.forEach { (group, choice) ->
                        KeyGroup.of(group)?.let { parsed(choice)?.let { c -> groups[it] = c } }
                    }
                    "keys" -> (value as? Json.Obj)?.members?.forEach { (key, choice) ->
                        // A key's own name: one character of the rows, or one of the service keys' short names.
                        if (key.length in 1..8) parsed(choice)?.let { keys[key] = it }
                    }
                }
            }
            return groups to keys
        }

        private fun parsed(value: Json): KeyChoice? {
            val obj = value as? Json.Obj ?: return null
            var shape: KeyShape? = null; var fill: Int? = null; var alpha: Int? = null; var ink: Int? = null
            obj.members.forEach { (name, v) ->
                when (name) {
                    "shape" -> shape = (v as? Json.Str)?.value?.let(KeyShape::of)
                    "fill" -> fill = (v as? Json.Str)?.value?.let(::color)
                    "alpha" -> alpha = (v as? Json.Num)?.text?.toDoubleOrNull()?.toInt()?.coerceIn(0, 100)
                    "ink" -> ink = (v as? Json.Str)?.value?.let(::color)
                }
            }
            return KeyChoice(shape, fill, alpha, ink).takeIf { !it.none }
        }

        /** A colour as the JSON writes it — "#RRGGBB", or with its alpha first — or null. */
        fun color(text: String): Int? {
            val hex = text.removePrefix("#")
            if (hex.length != 6 && hex.length != 8) return null
            val value = hex.toLongOrNull(16) ?: return null
            return if (hex.length == 6) 0xFF000000.toInt() or value.toInt() else value.toInt()
        }

        /** The choices as their JSON: two objects, empty choices dropped, a group by its own key. */
        fun join(groups: Map<KeyGroup, KeyChoice>, keys: Map<String, KeyChoice>): String {
            fun fields(c: KeyChoice) = listOfNotNull(
                c.shape?.let { "\"shape\":\"${it.key}\"" },
                c.fill?.let { "\"fill\":\"#%06X\"".format(it and 0xFFFFFF) },
                c.alpha?.let { "\"alpha\":$it" },
                c.ink?.let { "\"ink\":\"#%06X\"".format(it and 0xFFFFFF) }).joinToString(",", "{", "}")
            val groupObj = groups.entries.filter { !it.value.none }
                .joinToString(",", "{", "}") { (group, choice) -> "\"${group.key}\":" + fields(choice) }
            val keyObj = keys.entries.filter { !it.value.none }
                .joinToString(",", "{", "}") { (id, choice) -> "\"$id\":" + fields(choice) }
            return "{\"groups\":" + groupObj + ",\"keys\":" + keyObj + "}"
        }

        /** [choice] for [name] among [all], an empty one taking it away. */
        private fun <K> shaped(all: Map<K, KeyChoice>, name: K, choice: KeyChoice): Map<K, KeyChoice> =
            if (choice.none) all - name else LinkedHashMap(all).apply { put(name, choice) }
    }
}

/** A colour as its own text, "#RRGGBB" — what [KeyDesigns.color] reads, what the pickers' fields write. */
internal fun hexOf(color: Int): String = "#%06X".format(color and 0xFFFFFF)

/** A hue–saturation–value colour as its ARGB, every channel clipped and the alpha whole — the pickers'
 * own arithmetic, pure code so the tests hold it to the round trip. [hue] runs 0 red, 120 green, 240
 * blue and back to red at 360; [sat] 0 grey, 1 the hue itself; [value] 0 black, 1 the colour whole. */
internal fun hsvToColor(hue: Float, sat: Float, value: Float): Int {
    val h = (((hue % 360f) + 360f) % 360f) / 60f
    val s = sat.coerceIn(0f, 1f)
    val v = value.coerceIn(0f, 1f)
    val chroma = v * s
    val mid = chroma * (1f - abs(h % 2f - 1f))
    val (r, g, b) = when (h.toInt().coerceIn(0, 5)) {
        0 -> Triple(chroma, mid, 0f); 1 -> Triple(mid, chroma, 0f); 2 -> Triple(0f, chroma, mid)
        3 -> Triple(0f, mid, chroma); 4 -> Triple(mid, 0f, chroma); else -> Triple(chroma, 0f, mid)
    }
    val lift = v - chroma
    fun channel(c: Float) = ((c + lift) * 255f + 0.5f).toInt().coerceIn(0, 255)
    return 0xFF000000.toInt() or (channel(r) shl 16) or (channel(g) shl 8) or channel(b)
}

/** A colour's own hue, saturation and value, as [hsvToColor] writes them: hue 0..360, the rest 0..1. */
internal fun colorToHsv(color: Int): FloatArray {
    val r = (color ushr 16 and 0xFF) / 255f
    val g = (color ushr 8 and 0xFF) / 255f
    val b = (color and 0xFF) / 255f
    val top = maxOf(r, g, b)
    val low = minOf(r, g, b)
    val span = top - low
    val hue = when {
        span == 0f -> 0f
        top == r -> 60f * (((g - b) / span) % 6f)
        top == g -> 60f * ((b - r) / span + 2f)
        else -> 60f * ((r - g) / span + 4f)
    }
    return floatArrayOf((hue + 360f) % 360f, if (top <= 0f) 0f else span / top, top)
}

/** The colours of one's own the colour pickers remember: the last [MOST] chosen, newest first, kept as
 * a JSON array of "#RRGGBB" in the typing preferences — read strictly, as [KeyDesigns] is, so a
 * hand-edited mess never breaks the palette. The same list stands under every picker: a colour mixed
 * for a key is offered for a label and the board too. */
internal class OwnColors(context: Context) {
    private val prefs = context.getSharedPreferences("typing", Context.MODE_PRIVATE)

    /** The colours remembered, newest first. */
    fun kept(): List<Int> = parse(prefs.getString(KEY, null))

    /** [color] among the remembered, newest first. */
    fun keep(color: Int) {
        prefs.edit().putString(KEY, join(keptWith(color, kept()))).apply()
    }

    companion object {
        /** The typing preferences' own name for the list. */
        const val KEY = "ownColors"
        /** How many of one's own colours stay remembered. */
        const val MOST = 8

        /** The list as a new colour lands among [kept]: the colour whole, newest first, itself not
         * twice, [MOST] at most. */
        fun keptWith(color: Int, kept: List<Int>): List<Int> {
            val whole = 0xFF000000.toInt() or (color and 0xFFFFFF)
            return (listOf(whole) + kept.filter { it and 0xFFFFFF != color and 0xFFFFFF }).take(MOST)
        }

        /** The list as its JSON — an array of "#RRGGBB" — or nothing while none is kept. */
        fun join(colors: List<Int>): String =
            "[" + colors.take(MOST).distinctBy { it and 0xFFFFFF }
                .joinToString(",") { "\"${hexOf(it)}\"" } + "]"

        /** The JSON as kept, anything it says that is not a colour left out; null is nothing kept. */
        fun parse(json: String?): List<Int> {
            if (json.isNullOrEmpty()) return emptyList()
            val array = runCatching { StrictJson.parse(json) as? Json.Arr }.getOrNull() ?: return emptyList()
            return array.items.mapNotNull { (it as? Json.Str)?.value?.let(KeyDesigns::color) }
                .distinctBy { it and 0xFFFFFF }.take(MOST)
        }
    }
}

/** A key drawn as one of the shapes, filled one colour — a translucent one lets the board show
 * through, the colour's own alpha kept. */
internal class ShapeDrawable(private val shape: KeyShape, color: Int) : Drawable() {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color }
    private val path = Path()

    override fun onBoundsChange(bounds: android.graphics.Rect) {
        path.set(shapePath(shape, bounds.width().toFloat(), bounds.height().toFloat()))
    }

    override fun draw(canvas: Canvas) = canvas.drawPath(path, paint)
    override fun setAlpha(alpha: Int) { paint.alpha = alpha }
    override fun setColorFilter(colorFilter: ColorFilter?) { paint.colorFilter = colorFilter }
    override fun getOpacity() = PixelFormat.TRANSLUCENT
}

/** The shape's own path filling a w × h bounds — the face a keycap's shape paints, whatever draws it
 * (the key itself, or the constructor's live preview). */
internal fun shapePath(shape: KeyShape, w: Float, h: Float): Path = Path().apply {
    val rect = RectF()
    when (shape) {
        KeyShape.Plain -> addRect(0f, 0f, w, h, Path.Direction.CW)
        KeyShape.Circle -> addCircle(w / 2, h / 2, minOf(w, h) / 2, Path.Direction.CW)
        KeyShape.Square -> {
            rect.set(0f, 0f, w, h)
            val r = minOf(w, h) * 0.35f
            addRoundRect(rect, r, r, Path.Direction.CW)
        }
        KeyShape.Cloud -> {
            moveTo(.26f * w, .84f * h)
            cubicTo(.04f * w, .84f * h, .04f * w, .50f * h, .24f * w, .48f * h)
            cubicTo(.26f * w, .18f * h, .62f * w, .16f * h, .68f * w, .44f * h)
            cubicTo(.96f * w, .42f * h, .98f * w, .84f * h, .72f * w, .84f * h)
            close()
        }
        KeyShape.Star -> {
            val points = starPoints(minOf(w, h) / 2 * 0.98f)
            moveTo(w / 2 + points[0], h / 2 - points[1])
            for (i in 1 until 10) lineTo(w / 2 + points[i * 2], h / 2 - points[i * 2 + 1])
            close()
        }
        KeyShape.Heart -> {
            moveTo(.5f * w, .92f * h)
            cubicTo(.02f * w, .60f * h, .10f * w, .10f * h, .5f * w, .32f * h)
            cubicTo(.90f * w, .10f * h, .98f * w, .60f * h, .5f * w, .92f * h)
            close()
        }
        KeyShape.Drop -> {
            moveTo(.5f * w, .06f * h)
            cubicTo(.88f * w, .34f * h, .86f * w, .94f * h, .5f * w, .94f * h)
            cubicTo(.14f * w, .94f * h, .12f * w, .34f * h, .5f * w, .06f * h)
            close()
        }
    }
}

/** A pressed shape's colour: its own, in shadow, its transparency kept. */
internal fun shaded(color: Int): Int = (color and 0xFF000000.toInt()) or
    (((color ushr 16 and 0xFF) * 78 / 100) shl 16) or (((color ushr 8 and 0xFF) * 78 / 100) shl 8) or ((color and 0xFF) * 78 / 100)

/** A five-point star's ten points as x, y pairs, centred at (0, 0) with [outer] its reach: a tip first
 * (straight up), an inner radius about 0.55 of it between the tips — plump, or a letter drawn over the
 * star spills out between its arms. */
internal fun starPoints(outer: Float): FloatArray {
    val inner = outer * 0.55f
    return FloatArray(20) { i ->
        val point = i / 2
        val reach = if (point % 2 == 0) outer else inner
        val angle = Math.PI / 2 + point * Math.PI / 5
        if (i % 2 == 0) (reach * kotlin.math.cos(angle)).toFloat() else (reach * kotlin.math.sin(angle)).toFloat()
    }
}

/** A keycap's own shape look: the shape in its fill, and its own colour in shadow while pressed. */
internal fun shapeFace(drawn: DrawnKey): StateListDrawable = StateListDrawable().apply {
    addState(intArrayOf(android.R.attr.state_pressed), ShapeDrawable(drawn.shape, drawn.pressed))
    addState(intArrayOf(), ShapeDrawable(drawn.shape, drawn.fill))
}
