package app.gymlog.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.gymlog.data.Target
import app.gymlog.data.fmt
import app.gymlog.ui.theme.Barlow
import app.gymlog.ui.theme.Gym
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

data class ChartPoint(val x: Float, val y: Float, val highlight: Boolean = false)

/** "Nice" axis bounds and 3 ticks. */
private fun niceRange(lo: Float, hi: Float): Triple<Float, Float, List<Float>> {
    var a = lo; var b = hi
    if (b - a < 1e-3f) { a -= 1f; b += 1f }
    val pad = (b - a) * 0.12f
    a -= pad; b += pad
    val raw = (b - a) / 3f
    val mag = Math.pow(10.0, floor(Math.log10(raw.toDouble()))).toFloat()
    val step = listOf(1f, 2f, 2.5f, 5f, 10f).map { it * mag }.first { it >= raw }
    val start = floor(a / step) * step
    val end = ceil(b / step) * step
    val ticks = generateSequence(start) { it + step }.takeWhile { it <= end + step / 2 }.toList()
    return Triple(start, end, ticks)
}

/**
 * Line chart with optional target band, marked highlights (PRs), tap-to-select and drag-to-zoom.
 * x values are usually epoch days. [zoom] holds the visible x-range (null = everything).
 */
@Composable
fun LineChart(
    points: List<ChartPoint>,
    modifier: Modifier = Modifier,
    height: Dp = 200.dp,
    band: ((Float) -> Pair<Float, Float>)? = null,
    selected: Int? = null,
    onSelect: (Int?) -> Unit = {},
    zoom: ClosedFloatingPointRange<Float>? = null,
    onZoom: ((ClosedFloatingPointRange<Float>?) -> Unit)? = null,
    xLabel: (Float) -> String = { it.toInt().toString() },
    yLabel: (Float) -> String = { fmt(it.toDouble()) },
    description: String = "Line chart",
    fillArea: Boolean = true,
) {
    val g = Gym.colors
    val measurer = rememberTextMeasurer()
    val axisStyle = TextStyle(fontFamily = Barlow, fontSize = 11.sp, color = g.dust)
    var dragFrom by remember { mutableStateOf<Float?>(null) }
    var dragTo by remember { mutableStateOf<Float?>(null) }

    val visible = if (zoom == null) points else points.filter { it.x in zoom }
    val xs = if (visible.isEmpty()) listOf(0f, 1f) else visible.map { it.x }
    val x0 = zoom?.start ?: xs.min()
    val x1 = (zoom?.endInclusive ?: xs.max()).let { if (it - x0 < 1f) x0 + 1f else it }
    val ys = visible.map { it.y } + (band?.let { b -> listOf(b(x0).first, b(x0).second, b(x1).first, b(x1).second) } ?: emptyList())
    val (y0, y1, ticks) = niceRange(ys.minOrNull() ?: 0f, ys.maxOrNull() ?: 1f)
    val leftPad = 34f
    val bottomPad = 20f

    Canvas(
        modifier.fillMaxWidth().height(height)
            .semantics { contentDescription = description }
            .pointerInput(points, zoom) {
                detectTapGestures(
                    onTap = { pos ->
                        val w = size.width - leftPad.dp.toPx()
                        val px = { x: Float -> leftPad.dp.toPx() + (x - x0) / (x1 - x0) * w }
                        val near = visible.minByOrNull { abs(px(it.x) - pos.x) }
                        onSelect(near?.let { points.indexOf(it) })
                    },
                    onDoubleTap = { onZoom?.invoke(null) },
                )
            }
            .pointerInput(points, zoom, onZoom != null) {
                if (onZoom == null) return@pointerInput
                detectHorizontalDragGestures(
                    onDragStart = { dragFrom = it.x; dragTo = it.x },
                    onHorizontalDrag = { ch, _ -> dragTo = ch.position.x },
                    onDragEnd = {
                        val a = dragFrom; val b = dragTo
                        dragFrom = null; dragTo = null
                        if (a != null && b != null && abs(b - a) > 24.dp.toPx()) {
                            val w = size.width - leftPad.dp.toPx()
                            val toX = { p: Float -> x0 + (p - leftPad.dp.toPx()) / w * (x1 - x0) }
                            val lo = toX(min(a, b)); val hi = toX(max(a, b))
                            if (points.count { it.x in lo..hi } >= 2) onZoom(lo..hi)
                        }
                    },
                    onDragCancel = { dragFrom = null; dragTo = null },
                )
            }
    ) {
        val lp = leftPad.dp.toPx()
        val bp = bottomPad.dp.toPx()
        val w = size.width - lp
        val h = size.height - bp
        fun px(x: Float) = lp + (x - x0) / (x1 - x0) * w
        fun py(y: Float) = h - (y - y0) / (y1 - y0) * h

        for (t in ticks) {
            if (t < y0 - 1e-3 || t > y1 + 1e-3) continue
            drawLine(g.line, Offset(lp, py(t)), Offset(size.width, py(t)), 1f)
            val m = measurer.measure(yLabel(t), axisStyle)
            drawText(m, topLeft = Offset(0f, py(t) - m.size.height / 2f))
        }
        band?.let { b ->
            val path = Path()
            val steps = 24
            for (i in 0..steps) {
                val x = x0 + (x1 - x0) * i / steps
                val (lo, _) = b(x)
                if (i == 0) path.moveTo(px(x), py(lo)) else path.lineTo(px(x), py(lo))
            }
            for (i in steps downTo 0) {
                val x = x0 + (x1 - x0) * i / steps
                path.lineTo(px(x), py(b(x).second))
            }
            path.close()
            drawPath(path, g.plateWash)
        }
        if (visible.isNotEmpty()) {
            val line = Path()
            visible.forEachIndexed { i, p -> if (i == 0) line.moveTo(px(p.x), py(p.y)) else line.lineTo(px(p.x), py(p.y)) }
            if (fillArea && visible.size > 1) {
                val area = Path().apply {
                    addPath(line)
                    lineTo(px(visible.last().x), h); lineTo(px(visible.first().x), h); close()
                }
                drawPath(area, g.plateWash)
            }
            drawPath(line, g.plate, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
            visible.forEach { p ->
                val r = if (p.highlight) 5.dp.toPx() else 3.5.dp.toPx()
                drawCircle(g.surface, r + 1.5.dp.toPx(), Offset(px(p.x), py(p.y)))
                drawCircle(if (p.highlight) g.good else g.plate, r, Offset(px(p.x), py(p.y)))
            }
        }
        selected?.let { points.getOrNull(it) }?.takeIf { it in visible }?.let { p ->
            drawLine(g.iron2, Offset(px(p.x), 0f), Offset(px(p.x), h), 1.5f)
            drawCircle(g.iron, 6.dp.toPx(), Offset(px(p.x), py(p.y)), style = Stroke(2.dp.toPx()))
        }
        val a = dragFrom; val b = dragTo
        if (a != null && b != null) drawRect(g.plateWash, Offset(min(a, b), 0f), Size(abs(b - a), h))
        val l0 = measurer.measure(xLabel(x0), axisStyle)
        drawText(l0, topLeft = Offset(lp, h + 4f))
        val l1 = measurer.measure(xLabel(x1), axisStyle)
        drawText(l1, topLeft = Offset(size.width - l1.size.width, h + 4f))
    }
}

/** Vertical bars per week with an optional target band. */
@Composable
fun WeeklyBars(
    values: List<Pair<String, Double>>,
    modifier: Modifier = Modifier,
    height: Dp = 150.dp,
    band: Target? = null,
    selected: Int? = null,
    onTap: (Int) -> Unit = {},
    description: String = "Weekly bars",
) {
    val g = Gym.colors
    val measurer = rememberTextMeasurer()
    val axis = TextStyle(fontFamily = Barlow, fontSize = 10.sp, color = g.dust)
    val maxV = max(values.maxOfOrNull { it.second } ?: 0.0, band?.high ?: 0.0).coerceAtLeast(1.0).toFloat() * 1.1f
    Canvas(
        modifier.fillMaxWidth().height(height)
            .semantics { contentDescription = description }
            .pointerInput(values) {
                detectTapGestures { pos ->
                    if (values.isEmpty()) return@detectTapGestures
                    val i = (pos.x / (size.width / values.size)).toInt().coerceIn(0, values.size - 1)
                    onTap(i)
                }
            }
    ) {
        val bp = 16.dp.toPx()
        val h = size.height - bp
        fun py(v: Float) = h - v / maxV * h
        band?.let { drawRect(g.plateWash, Offset(0f, py(it.high.toFloat())), Size(size.width, py(it.low.toFloat()) - py(it.high.toFloat()))) }
        if (values.isEmpty()) return@Canvas
        val slot = size.width / values.size
        val bw = min(slot * 0.62f, 28.dp.toPx())
        values.forEachIndexed { i, (label, v) ->
            val x = slot * i + (slot - bw) / 2
            val top = py(v.toFloat())
            val col = if (selected == i) g.iron else g.plate
            if (v > 0) drawRoundRect(col, Offset(x, top), Size(bw, h - top), androidx.compose.ui.geometry.CornerRadius(3.dp.toPx()))
            if (values.size <= 14 || i % 2 == 0) {
                val m = measurer.measure(label, axis)
                drawText(m, topLeft = Offset(slot * i + slot / 2 - m.size.width / 2f, h + 2f))
            }
        }
        drawLine(g.line, Offset(0f, h), Offset(size.width, h), 1f)
    }
}

/** One horizontal bar with target band, as in the Stats mockup. */
@Composable
fun BandBar(label: String, value: Double, scaleMax: Double, target: Target?, valueText: String, onClick: (() -> Unit)? = null) {
    val g = Gym.colors
    var m = Modifier.fillMaxWidth().height(34.dp)
    if (onClick != null) m = m.clickable(onClick = onClick)
    Row(m, verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = MaterialTheme.typography.bodySmall, modifier = Modifier.width(92.dp), maxLines = 1)
        BoxWithConstraints(Modifier.weight(1f).height(14.dp)) {
            val w = maxWidth
            val sm = scaleMax.coerceAtLeast(1.0)
            target?.let {
                Box(
                    Modifier.offset(x = w * (it.low / sm).toFloat().coerceIn(0f, 1f))
                        .width(w * ((it.high - it.low) / sm).toFloat().coerceIn(0f, 1f))
                        .fillMaxHeight().clip(RoundedCornerShape(2.dp)).background(g.plateWash)
                )
            }
            val under = target != null && value < target.low
            Box(
                Modifier.padding(vertical = 3.dp).width(w * (value / sm).toFloat().coerceIn(0f, 1f)).fillMaxHeight()
                    .clip(RoundedCornerShape(topEnd = 3.dp, bottomEnd = 3.dp))
                    .background(if (under) g.plate.copy(alpha = 0.55f) else g.plate)
            )
        }
        Text(valueText, style = MaterialTheme.typography.bodySmall, color = g.iron2, modifier = Modifier.width(44.dp).padding(start = 6.dp), fontWeight = FontWeight.Medium)
    }
}

/** Stacked bar (effort mix). Each segment is tappable. */
@Composable
fun StackBar(segments: List<Triple<String, Int, Color>>, onTap: (Int) -> Unit) {
    val total = segments.sumOf { it.second }.coerceAtLeast(1)
    val g = Gym.colors
    Row(Modifier.fillMaxWidth().height(34.dp).clip(RoundedCornerShape(8.dp))) {
        segments.forEachIndexed { i, (label, n, col) ->
            if (n > 0) Box(
                Modifier.weight(n.toFloat() / total).fillMaxHeight().background(col).clickable { onTap(i) }.padding(start = 6.dp),
                contentAlignment = Alignment.CenterStart,
            ) {
                val light = col.luminance() < 0.45f
                Text(label, style = MaterialTheme.typography.labelMedium, color = if (light) Color.White else g.iron, maxLines = 1)
            }
        }
    }
}

private fun Color.luminance(): Float = 0.2126f * red + 0.7152f * green + 0.0722f * blue
