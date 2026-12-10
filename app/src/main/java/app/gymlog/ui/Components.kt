@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package app.gymlog.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asComposePath
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.PathParser
import app.gymlog.ui.theme.Gym
import app.gymlog.ui.theme.NumberStyle

// ------------------------------------------------------------------ icons (line icons from the proposal)

enum class Ico(val d: String) {
    TRAIN("M3 9v6M6 6v12M18 6v12M21 9v6M6 12h12"),
    BODY("M12 2.3a2.2 2.2 0 1 0 0.01 0M5 9h14M12 9v6M9 21l3-6 3 6"),
    PROGRESS("M3 18l6-6 4 3 8-8M15 7h6v6"),
    STATS("M5 20V11M12 20V5M19 20v-7M3 20h18"),
    GEAR("M12 9a3 3 0 1 0 0.01 0M12 2v3M12 19v3M4.2 4.2l2.1 2.1M17.7 17.7l2.1 2.1M2 12h3M19 12h3M4.2 19.8l2.1-2.1M17.7 6.3l2.1-2.1"),
    BACK("M15 5l-7 7 7 7"),
    REDO("M20 11a8 8 0 1 0-2.3 5.7M20 4v7h-7"),
    DOWN("M6 9l6 6 6-6"),
    UP("M6 15l6-6 6 6"),
    RIGHT("M9 5l7 7-7 7"),
    SPARK("M12 3l1.8 5.2L19 10l-5.2 1.8L12 17l-1.8-5.2L5 10l5.2-1.8z"),
    PLAY("M7 5l12 7-12 7z"),
    PLUS("M12 5v14M5 12h14"),
    CLOSE("M6 6l12 12M18 6L6 18"),
    EDIT("M4 20h4L19 9l-4-4L4 16zM14 6l4 4"),
    EYE_OFF("M3 3l18 18M10.6 6.1A10 10 0 0 1 12 6c5 0 9 6 9 6a17 17 0 0 1-2.6 3.2M6.5 7.6C4.3 9.2 3 12 3 12s4 6 9 6a9 9 0 0 0 3.4-.7"),
    LAYOUT("M4 6h16M4 12h16M4 18h10"),
}

@Composable
fun Icon(ico: Ico, modifier: Modifier = Modifier, tint: Color = Gym.colors.iron2, size: Dp = 20.dp, stroke: Float = 1.8f) {
    val path = remember(ico) { PathParser.createPathFromPathData(ico.d).asComposePath() }
    Canvas(modifier.size(size)) {
        val s = this.size.minDimension / 24f
        scale(s, pivot = androidx.compose.ui.geometry.Offset.Zero) {
            drawPath(path, tint, style = Stroke(width = stroke, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
    }
}

// ------------------------------------------------------------------ layout pieces

@Composable
fun ScreenHeader(
    title: String,
    onBack: (() -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {},
) {
    Row(
        Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 4.dp).defaultMinSize(minHeight = 48.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (onBack != null) {
            IconButton(Ico.BACK, "Back", onBack)
            Spacer(Modifier.width(4.dp))
        }
        Text(title, style = MaterialTheme.typography.headlineMedium, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        actions()
    }
}

@Composable
fun IconButton(ico: Ico, description: String, onClick: () -> Unit, tint: Color = Gym.colors.iron2) {
    Box(
        Modifier.size(48.dp).clip(RoundedCornerShape(24.dp)).clickable(onClickLabel = description, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Icon(ico, tint = tint, size = 22.dp) }
}

/** Surface card with a hairline border, as in the mockups. */
@Composable
fun Panel(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    padding: Dp = 14.dp,
    content: @Composable ColumnScope.() -> Unit,
) {
    val c = Gym.colors
    val shape = RoundedCornerShape(16.dp)
    var m = modifier.fillMaxWidth().clip(shape).background(c.surface).border(1.dp, c.line, shape)
    if (onClick != null) m = m.clickable(onClick = onClick)
    Column(m.padding(padding), verticalArrangement = Arrangement.spacedBy(8.dp), content = content)
}

@Composable
fun Label(text: String, modifier: Modifier = Modifier, color: Color = Gym.colors.dust) {
    Text(text, style = MaterialTheme.typography.labelMedium, color = color, modifier = modifier)
}

@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier, trailing: @Composable RowScope.() -> Unit = {}) {
    Row(modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(text, style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
        trailing()
    }
}

@Composable
fun BigNumber(value: String, unit: String? = null, size: Int = 30, color: Color = Gym.colors.iron) {
    Row(verticalAlignment = Alignment.Bottom) {
        Text(value, style = NumberStyle.copy(fontSize = size.sp, lineHeight = (size * 1.0).sp), color = color)
        if (unit != null) {
            Spacer(Modifier.width(4.dp))
            Text(unit, style = MaterialTheme.typography.bodyMedium, color = Gym.colors.dust, modifier = Modifier.padding(bottom = (size / 8).dp))
        }
    }
}

@Composable
fun PrimaryButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, icon: Ico? = null, enabled: Boolean = true, height: Dp = 52.dp) {
    val c = Gym.colors
    Button(
        onClick = onClick, enabled = enabled,
        modifier = modifier.fillMaxWidth().height(height),
        shape = RoundedCornerShape(14.dp),
        colors = ButtonDefaults.buttonColors(containerColor = c.plate, contentColor = c.onPlate),
    ) {
        if (icon != null) { Icon(icon, tint = c.onPlate, size = 18.dp); Spacer(Modifier.width(8.dp)) }
        Text(text, style = MaterialTheme.typography.labelLarge.copy(fontSize = 16.sp))
    }
}

@Composable
fun SecondaryButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, icon: Ico? = null, enabled: Boolean = true, height: Dp = 52.dp) {
    val c = Gym.colors
    OutlinedButton(
        onClick = onClick, enabled = enabled,
        modifier = modifier.fillMaxWidth().height(height),
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, c.line),
        colors = ButtonDefaults.outlinedButtonColors(containerColor = c.surface, contentColor = c.iron),
    ) {
        if (icon != null) { Icon(icon, tint = c.iron2, size = 18.dp); Spacer(Modifier.width(8.dp)) }
        Text(text, style = MaterialTheme.typography.labelLarge.copy(fontSize = 15.sp))
    }
}

@Composable
fun Chip(
    text: String,
    selected: Boolean = false,
    onClick: (() -> Unit)? = null,
    trailing: Ico? = null,
    modifier: Modifier = Modifier,
) {
    val c = Gym.colors
    val shape = RoundedCornerShape(999.dp)
    var m = modifier.defaultMinSize(minHeight = 36.dp).clip(shape)
        .background(if (selected) c.plateWash else c.surface)
        .border(1.dp, if (selected) Color.Transparent else c.line, shape)
    if (onClick != null) m = m.clickable(onClick = onClick)
    Row(m.padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(
            text, style = MaterialTheme.typography.labelMedium.copy(fontSize = 13.sp),
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium, color = c.iron, maxLines = 1,
        )
        if (trailing != null) { Spacer(Modifier.width(4.dp)); Icon(trailing, size = 14.dp) }
    }
}

/** A chip that opens a menu of options. */
@Composable
fun <T> MenuChip(label: String, options: List<Pair<T, String>>, onSelect: (T) -> Unit, selected: Boolean = true) {
    var open by remember { mutableStateOf(false) }
    Box {
        Chip(label, selected = selected, onClick = { open = true }, trailing = Ico.DOWN)
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            options.forEach { (v, text) ->
                DropdownMenuItem(text = { Text(text) }, onClick = { open = false; onSelect(v) })
            }
        }
    }
}

/** Segmented control: iron fill on the chosen option. */
@Composable
fun <T> Segmented(options: List<Pair<T, String>>, selected: T, onSelect: (T) -> Unit, modifier: Modifier = Modifier, height: Dp = 40.dp) {
    val c = Gym.colors
    val shape = RoundedCornerShape(12.dp)
    Row(modifier.fillMaxWidth().height(height).clip(shape).background(c.surface).border(1.dp, c.line, shape).padding(3.dp)) {
        options.forEach { (v, text) ->
            val on = v == selected
            Box(
                Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(9.dp))
                    .background(if (on) c.iron else Color.Transparent)
                    .clickable { onSelect(v) }
                    .padding(horizontal = 4.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text, color = if (on) c.chalk else c.iron2, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.labelMedium.copy(fontSize = 13.sp),
                    fontWeight = if (on) FontWeight.SemiBold else FontWeight.Medium, textAlign = TextAlign.Center,
                )
            }
        }
    }
}

@Composable
fun Tile(value: String, label: String, modifier: Modifier = Modifier, suffix: String? = null, onClick: (() -> Unit)? = null) {
    val c = Gym.colors
    val shape = RoundedCornerShape(12.dp)
    var m = modifier.clip(shape).background(c.surface).border(1.dp, c.line, shape)
    if (onClick != null) m = m.clickable(onClick = onClick)
    Column(m.padding(horizontal = 12.dp, vertical = 10.dp)) {
        Row(verticalAlignment = Alignment.Bottom) {
            Text(value, style = NumberStyle.copy(fontSize = 28.sp, lineHeight = 30.sp), color = c.iron)
            if (suffix != null) Text(" $suffix", style = MaterialTheme.typography.bodyMedium, color = c.dust, modifier = Modifier.padding(bottom = 3.dp))
        }
        Text(label, style = MaterialTheme.typography.labelSmall, color = c.dust)
    }
}

/** A settings-style row: title, optional subtitle, trailing content. Big touch target. */
@Composable
fun RowItem(
    title: String,
    subtitle: String? = null,
    onClick: (() -> Unit)? = null,
    divider: Boolean = true,
    trailing: @Composable RowScope.() -> Unit = {},
) {
    Column {
        if (divider) HorizontalDivider(color = Gym.colors.line)
        var m = Modifier.fillMaxWidth().defaultMinSize(minHeight = 52.dp)
        if (onClick != null) m = m.clickable(onClick = onClick)
        Row(m.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
                if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodySmall, color = Gym.colors.dust)
            }
            trailing()
        }
    }
}

@Composable
fun ToggleRow(title: String, checked: Boolean, onChange: (Boolean) -> Unit, subtitle: String? = null, divider: Boolean = true) {
    RowItem(title, subtitle, onClick = { onChange(!checked) }, divider = divider) {
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
fun ConfirmDialog(title: String, text: String, confirm: String, onConfirm: () -> Unit, onDismiss: () -> Unit, danger: Boolean = false) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(text) },
        confirmButton = {
            Button(
                onClick = { onDismiss(); onConfirm() },
                colors = if (danger) ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error) else ButtonDefaults.buttonColors(),
            ) { Text(confirm) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
fun EmptyNote(text: String) {
    Text(text, style = MaterialTheme.typography.bodyMedium, color = Gym.colors.dust, modifier = Modifier.padding(vertical = 8.dp))
}

/** Plate-loading picture for a barbell: bar on the left, one side's plates, collar. */
@Composable
fun PlateDiagram(perSide: List<Double>, modifier: Modifier = Modifier) {
    val c = Gym.colors
    Canvas(modifier.width(104.dp).height(34.dp)) {
        val h = size.height
        val u = h / 30f
        val barY = h / 2
        drawRoundRect(c.dust, topLeft = androidx.compose.ui.geometry.Offset(0f, barY - 2 * u), size = androidx.compose.ui.geometry.Size(54 * u, 4 * u))
        drawRoundRect(c.iron2, topLeft = androidx.compose.ui.geometry.Offset(52 * u, barY - 5 * u), size = androidx.compose.ui.geometry.Size(5 * u, 10 * u))
        var x = 59 * u
        for (p in perSide) {
            val (col, ph, pw) = when {
                p >= 25 -> Triple(c.p25, 28f, 10f)
                p >= 20 -> Triple(c.p20, 28f, 9f)
                p >= 15 -> Triple(c.p15, 26f, 8f)
                p >= 10 -> Triple(c.p10, 24f, 7f)
                p >= 5 -> Triple(c.p5, 18f, 5f)
                else -> Triple(c.p25, 13f, 4f)
            }
            drawRoundRect(
                col, topLeft = androidx.compose.ui.geometry.Offset(x, barY - ph / 2 * u),
                size = androidx.compose.ui.geometry.Size(pw * u, ph * u),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(1.5f * u),
            )
            if (p in 4.9..5.1) drawRoundRect(
                c.iron2, topLeft = androidx.compose.ui.geometry.Offset(x, barY - ph / 2 * u),
                size = androidx.compose.ui.geometry.Size(pw * u, ph * u),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(1.5f * u), style = Stroke(0.8f),
            )
            x += (pw + 1.5f) * u
        }
        drawRoundRect(c.dust, topLeft = androidx.compose.ui.geometry.Offset(x, barY - 2 * u), size = androidx.compose.ui.geometry.Size(15 * u, 4 * u))
    }
}

/** Plates per side for a barbell load in kg on a 20 kg bar, heaviest first. Null if it can't be loaded exactly. */
fun platesPerSide(totalKg: Double, barKg: Double = 20.0): List<Double>? {
    var side = (totalKg - barKg) / 2
    if (side < -0.01) return null
    val out = ArrayList<Double>()
    for (p in listOf(25.0, 20.0, 15.0, 10.0, 5.0, 2.5, 1.25)) {
        while (side >= p - 0.01) { out += p; side -= p }
    }
    return if (side > 0.05) null else out
}

@Composable
fun FlowChips(content: @Composable () -> Unit) {
    androidx.compose.foundation.layout.FlowRow(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) { content() }
}
