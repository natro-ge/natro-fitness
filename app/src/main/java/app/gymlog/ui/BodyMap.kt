package app.gymlog.ui

import android.content.Context
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Region
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asComposePath
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.sp
import androidx.core.graphics.PathParser
import app.gymlog.data.Muscle
import app.gymlog.ui.theme.Barlow
import app.gymlog.ui.theme.Gym
import org.json.JSONObject

/**
 * Front and back muscle figures for the heatmap.
 *
 * The shapes are the illustrated muscle paths from react-native-body-highlighter (MIT licence,
 * see assets/body/LICENSE.txt), converted to assets/body/body_paths.json. Each path is mapped to one
 * of the 16 tracked muscles; the shoulder is split so side delts get their own colour (outer part),
 * the front view's inner part is front delts and the back view's is rear delts. A continuous body
 * outline comes from drawing every part with a wide stroke underneath, like an anatomy chart.
 */
object BodyMap {

    enum class View(val label: String) { FRONT("Front"), BACK("Back") }

    /** What a non-muscle part is filled with. */
    enum class Kind { MUSCLE, SKIN, HAIR, NEUTRAL }

    class Part(val muscle: Muscle?, val kind: Kind, val path: Path)

    class Figure(val view: View, val bounds: RectF, val parts: List<Part>) {
        /** All parts in one path, stroked wide to draw the body silhouette. */
        val union: Path = Path().apply { parts.forEach { addPath(it.path) } }

        private val regions: List<Pair<Muscle, Region>> by lazy {
            val clip = Region(bounds.left.toInt() - 50, bounds.top.toInt() - 50, bounds.right.toInt() + 50, bounds.bottom.toInt() + 50)
            parts.filter { it.muscle != null }.map { p -> p.muscle!! to Region().apply { setPath(p.path, clip) } }
        }

        /** Muscle under a point (figure units), with slack so thin parts are still easy to tap. */
        fun hit(x: Float, y: Float): Muscle? {
            for (r in listOf(0f, 10f, 20f, 32f)) {
                val pts = if (r == 0f) listOf(x to y) else listOf(x - r to y, x + r to y, x to y - r, x to y + r)
                for ((px, py) in pts) regions.firstOrNull { it.second.contains(px.toInt(), py.toInt()) }?.let { return it.first }
            }
            return null
        }
    }

    @Volatile private var loaded: Pair<Figure, Figure>? = null

    fun figures(ctx: Context): Pair<Figure, Figure> = loaded ?: synchronized(this) {
        loaded ?: load(ctx).also { loaded = it }
    }

    /** Stroke width (figure units) of the silhouette drawn behind the muscles. */
    const val OUTLINE = 15f

    private fun load(ctx: Context): Pair<Figure, Figure> {
        val json = JSONObject(ctx.assets.open("body/body_paths.json").bufferedReader().use { it.readText() })
        fun build(view: View): Figure {
            val arr = json.getJSONArray(view.name.lowercase())
            val parts = ArrayList<Part>()
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val b = o.getJSONArray("box")
                val box = RectF(b.getInt(0).toFloat(), b.getInt(1).toFloat(), b.getInt(2).toFloat(), b.getInt(3).toFloat())
                val path = PathParser.createPathFromPathData(o.getString("d"))
                parts += assign(view, o.getString("slug"), o.getString("side"), box, path)
            }
            val bounds = RectF()
            val tmp = RectF()
            parts.forEachIndexed { i, p -> p.path.computeBounds(tmp, true); if (i == 0) bounds.set(tmp) else bounds.union(tmp) }
            bounds.inset(-OUTLINE - 6f, -OUTLINE - 6f)
            return Figure(view, bounds, parts)
        }
        return build(View.FRONT) to build(View.BACK)
    }

    private fun assign(view: View, slug: String, side: String, box: RectF, path: Path): List<Part> {
        fun m(mu: Muscle) = listOf(Part(mu, Kind.MUSCLE, path))
        fun k(kind: Kind) = listOf(Part(null, kind, path))
        return when (slug) {
            "chest" -> m(Muscle.CHEST)
            "abs", "obliques" -> m(Muscle.ABS)
            "biceps" -> m(Muscle.BICEPS)
            "triceps" -> m(Muscle.TRICEPS)
            "forearm" -> m(Muscle.FOREARMS)
            "quadriceps" -> m(Muscle.QUADS)
            "adductors" -> m(Muscle.ADDUCTORS)
            "hamstring" -> m(Muscle.HAMSTRINGS)
            "gluteal" -> m(Muscle.GLUTES)
            "calves" -> m(Muscle.CALVES)
            "trapezius" -> m(Muscle.UPPER_BACK)
            "upper-back" -> when {
                box.height() > 120 -> m(Muscle.LATS) // the big lat sweep
                box.top > 350 -> m(Muscle.LATS)     // teres major, under the shoulder blade
                else -> m(Muscle.UPPER_BACK)        // infraspinatus on the shoulder blade
            }
            "lower-back" -> if (box.width() < 40) m(Muscle.ABS) else m(Muscle.LOWER_BACK) // outer sliver = obliques
            "deltoids" -> splitDelt(view, side, box, path)
            "head", "hands", "feet", "ankles", "knees" -> k(Kind.SKIN)
            "hair" -> k(Kind.HAIR)
            else -> k(Kind.NEUTRAL) // neck, tibialis
        }
    }

    /** Outer part of each shoulder = side delts; the rest = front (front view) or rear (back view) delts. */
    private fun splitDelt(view: View, side: String, box: RectF, path: Path): List<Part> {
        val outerIsLeft = side == "left" // the picture's left shoulder has its outside on the left
        val cut = if (outerIsLeft) box.left + box.width() * 0.42f else box.right - box.width() * 0.42f
        val outerRect = Path().apply {
            if (outerIsLeft) addRect(box.left - 5, box.top - 5, cut, box.bottom + 5, Path.Direction.CW)
            else addRect(cut, box.top - 5, box.right + 5, box.bottom + 5, Path.Direction.CW)
        }
        val outer = Path().apply { op(path, outerRect, Path.Op.INTERSECT) }
        val inner = Path().apply { op(path, outerRect, Path.Op.DIFFERENCE) }
        val main = if (view == View.FRONT) Muscle.FRONT_DELTS else Muscle.REAR_DELTS
        return listOf(Part(main, Kind.MUSCLE, inner), Part(Muscle.SIDE_DELTS, Kind.MUSCLE, outer))
    }
}

/** Heat bin for a weekly figure (0, <3, <6, <10, <15, 15+). */
fun heatBin(perWeek: Double): Int = when {
    perWeek <= 0.0 -> 0
    perWeek < 3 -> 1
    perWeek < 6 -> 2
    perWeek < 10 -> 3
    perWeek < 15 -> 4
    else -> 5
}

/** Front and back figures side by side; reports the tapped muscle (or null). */
@Composable
fun BodyFigures(
    perWeek: Map<Muscle, Double>,
    selected: Muscle?,
    onTap: (Muscle?) -> Unit,
    modifier: Modifier = Modifier,
    description: String = "Body map",
) {
    val g = Gym.colors
    val ctx = LocalContext.current
    val (front, back) = remember { BodyMap.figures(ctx.applicationContext) }
    val figures = listOf(front, back)
    val gap = 40f
    val labelH = 56f
    val totalW = figures.sumOf { it.bounds.width().toDouble() }.toFloat() + gap
    val totalH = figures.maxOf { it.bounds.height() } + labelH
    val measurer = rememberTextMeasurer()
    val labelStyle = TextStyle(fontFamily = Barlow, fontSize = 13.sp, color = g.dust)

    Canvas(
        modifier.fillMaxWidth().aspectRatio(totalW / totalH)
            .semantics { contentDescription = description }
            .pointerInput(Unit) {
                detectTapGestures { pos ->
                    val s = size.width / totalW
                    var x0 = 0f
                    var hit: Muscle? = null
                    for (f in figures) {
                        val fx = pos.x / s - x0
                        if (fx in 0f..f.bounds.width()) { hit = f.hit(fx + f.bounds.left, pos.y / s + f.bounds.top); break }
                        x0 += f.bounds.width() + gap
                    }
                    onTap(hit)
                }
            }
    ) {
        val s = size.width / totalW
        var x0 = 0f
        for (f in figures) {
            withTransform({
                translate(x0 * s, 0f)
                scale(s, s, Offset.Zero)
                translate(-f.bounds.left, -f.bounds.top)
            }) {
                drawFigure(f, perWeek, selected, g.heat, g.skin, g.body, g.line, g.outline, g.iron)
            }
            val m = measurer.measure(f.view.label, labelStyle)
            drawText(m, topLeft = Offset((x0 + f.bounds.width() / 2) * s - m.size.width / 2f, (f.bounds.height() + 8f) * s))
            x0 += f.bounds.width() + gap
        }
    }
}

private fun DrawScope.drawFigure(
    f: BodyMap.Figure,
    perWeek: Map<Muscle, Double>,
    selected: Muscle?,
    heat: List<Color>,
    skin: Color,
    neutral: Color,
    hair: Color,
    outline: Color,
    iron: Color,
) {
    // Silhouette: every part stroked wide in the outline colour, then a little narrower in skin colour.
    val union = f.union.asComposePath()
    drawPath(union, outline, style = Stroke(BodyMap.OUTLINE * 2 + 6f, cap = StrokeCap.Round, join = StrokeJoin.Round))
    drawPath(union, skin, style = Stroke(BodyMap.OUTLINE * 2, cap = StrokeCap.Round, join = StrokeJoin.Round))
    drawPath(union, skin, style = Fill)
    for (p in f.parts) {
        val col = when (p.kind) {
            BodyMap.Kind.MUSCLE -> heat[heatBin(perWeek[p.muscle] ?: 0.0)]
            BodyMap.Kind.SKIN -> skin
            BodyMap.Kind.HAIR -> hair
            BodyMap.Kind.NEUTRAL -> neutral
        }
        val cp = p.path.asComposePath()
        drawPath(cp, col, style = Fill)
        drawPath(cp, outline.copy(alpha = 0.6f), style = Stroke(2f, join = StrokeJoin.Round))
    }
    if (selected != null) for (p in f.parts) if (p.muscle == selected) {
        drawPath(p.path.asComposePath(), iron, style = Stroke(5f, join = StrokeJoin.Round))
    }
}
