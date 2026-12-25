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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asComposePath
import androidx.compose.ui.graphics.drawscope.DrawScope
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
import app.gymlog.data.HeatState
import app.gymlog.data.MapMuscle
import app.gymlog.ui.theme.Barlow
import app.gymlog.ui.theme.Gym
import app.gymlog.ui.theme.HeatColors
import org.json.JSONArray
import org.json.JSONObject

/**
 * Front and back muscle figures for the heat map, the same ones Natro's Gym panel draws.
 *
 * assets/body/body_paths.json is the data of Natro's desktop/src/body.ts: MuscleMap's male figures (MIT licence,
 * see assets/body/LICENSE.txt), each muscle path keyed by one of the 20 [MapMuscle]s. The chest is one shape a
 * side there, cut into upper and lower by each part's clip rectangle.
 */
object BodyMap {

    class Part(val muscle: MapMuscle, val path: Path)

    class Figure(val label: String, val bounds: RectF, val body: List<Path>, val parts: List<Part>) {
        private val regions: List<Pair<MapMuscle, Region>> by lazy {
            val clip = Region(bounds.left.toInt(), bounds.top.toInt(), bounds.right.toInt(), bounds.bottom.toInt())
            // Last drawn is on top, so it's the first to be hit.
            parts.asReversed().map { p -> p.muscle to Region().apply { setPath(p.path, clip) } }
        }

        /** Muscle under a point (figure units), with slack so thin parts are still easy to tap. */
        fun hit(x: Float, y: Float): MapMuscle? {
            for (r in listOf(0f, 10f, 20f, 32f)) {
                val pts = if (r == 0f) listOf(x to y) else listOf(x - r to y, x + r to y, x to y - r, x to y + r)
                for ((px, py) in pts) regions.firstOrNull { it.second.contains(px.toInt(), py.toInt()) }?.let { return it.first }
            }
            return null
        }
    }

    @Volatile private var loaded: List<Figure>? = null

    /** Front, then back. */
    fun figures(ctx: Context): List<Figure> = loaded ?: synchronized(this) {
        loaded ?: load(ctx).also { loaded = it }
    }

    private fun load(ctx: Context): List<Figure> {
        val json = JSONObject(ctx.assets.open("body/body_paths.json").bufferedReader().use { it.readText() })
        val box = json.getJSONArray("viewBox").floats()
        val bounds = RectF(box[0], box[1], box[0] + box[2], box[1] + box[3])
        fun build(view: String, label: String): Figure {
            val o = json.getJSONObject(view)
            val body = o.getJSONArray("body").let { a -> List(a.length()) { PathParser.createPathFromPathData(a.getString(it)) } }
            val muscles = o.getJSONArray("muscles")
            val parts = List(muscles.length()) { i ->
                val m = muscles.getJSONObject(i)
                val path = PathParser.createPathFromPathData(m.getString("d"))
                m.optJSONArray("clip")?.floats()?.let { (x, y, w, h) ->
                    path.op(Path().apply { addRect(x, y, x + w, y + h, Path.Direction.CW) }, Path.Op.INTERSECT)
                }
                Part(requireNotNull(MapMuscle.of(m.getString("key"))) { "Unknown muscle on the map: ${m.getString("key")}" }, path)
            }
            return Figure(label, bounds, body, parts)
        }
        return listOf(build("front", "Front"), build("back", "Back"))
    }

    private fun JSONArray.floats() = List(length()) { getDouble(it).toFloat() }
}

/** Front and back figures side by side; reports the tapped muscle (or null). */
@Composable
fun BodyFigures(
    states: Map<MapMuscle, HeatState>,
    selected: MapMuscle?,
    onTap: (MapMuscle?) -> Unit,
    modifier: Modifier = Modifier,
    description: String = "Body map",
) {
    val g = Gym.colors
    val ctx = LocalContext.current
    val figures = remember { BodyMap.figures(ctx.applicationContext) }
    val tap by rememberUpdatedState(onTap)
    val labelH = 70f
    val totalW = figures.sumOf { it.bounds.width().toDouble() }.toFloat()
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
                    var hit: MapMuscle? = null
                    for (f in figures) {
                        val fx = pos.x / s - x0
                        if (fx in 0f..f.bounds.width()) { hit = f.hit(fx + f.bounds.left, pos.y / s + f.bounds.top); break }
                        x0 += f.bounds.width()
                    }
                    tap(hit)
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
                drawFigure(f, states, selected, g.heatMap, g.iron)
            }
            val m = measurer.measure(f.label, labelStyle)
            drawText(m, topLeft = Offset((x0 + f.bounds.width() / 2) * s - m.size.width / 2f, (f.bounds.height() + 8f) * s))
            x0 += f.bounds.width()
        }
    }
}

private fun DrawScope.drawFigure(
    f: BodyMap.Figure,
    states: Map<MapMuscle, HeatState>,
    selected: MapMuscle?,
    colors: HeatColors,
    picked: Color,
) {
    for (p in f.body) drawPath(p.asComposePath(), colors.body)
    for (p in f.parts) {
        val path = p.path.asComposePath()
        drawPath(path, colors.of(states[p.muscle] ?: HeatState.NONE))
        drawPath(path, colors.edge, style = Stroke(3f, join = StrokeJoin.Miter))
    }
    for (p in f.parts) if (p.muscle == selected) {
        drawPath(p.path.asComposePath(), picked, style = Stroke(7f, join = StrokeJoin.Round))
    }
}
