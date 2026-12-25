@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package app.gymlog.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DateRangePicker
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDateRangePickerState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.gymlog.data.Calc
import app.gymlog.data.Dates
import app.gymlog.data.FilterState
import app.gymlog.data.HeatMap
import app.gymlog.data.HeatState
import app.gymlog.data.MapMuscle
import app.gymlog.data.RangeOption
import app.gymlog.data.TrainingData
import app.gymlog.data.fmt
import app.gymlog.data.fmt1
import app.gymlog.session.SessionController
import app.gymlog.ui.theme.Gym
import java.time.Instant
import java.time.ZoneOffset

/** Muscle picked on Body (also set from Train's under-target chips). */
object BodyState {
    var selected by mutableStateOf<MapMuscle?>(null)
    /** Body's own range: the last 7 days, as on Natro's map, while Progress and Stats look further back. */
    var range by mutableStateOf<RangeOption>(RangeOption.Weeks(1))
    var total by mutableStateOf(false)
}

@Composable
fun rememberTrainingData(): TrainingData {
    val c = SessionController
    return remember(c.state.version, c.dataVersion) { TrainingData.load(c.db, c.catalog) }
}

/** Range, set type, split and gym chips. Changes apply to Body, Progress and Stats alike, but for the range, which Body keeps its own. */
@Composable
fun FilterBar(
    data: TrainingData,
    sets: Boolean = true,
    split: Boolean = true,
    gym: Boolean = true,
    range: RangeOption = FilterState.filters.range,
    onRange: (RangeOption) -> Unit = { FilterState.filters = FilterState.filters.copy(range = it) },
) {
    val f = FilterState.filters
    var customOpen by remember { mutableStateOf(false) }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        MenuChip(
            range.label,
            listOf<Pair<RangeOption?, String>>(
                RangeOption.Weeks(1) to "Last 7 days", RangeOption.Weeks(2) to "Last 2 weeks", RangeOption.Weeks(4) to "Last 4 weeks",
                RangeOption.Weeks(8) to "Last 8 weeks", RangeOption.Weeks(12) to "Last 12 weeks",
                RangeOption.All to "All time", null to "Custom range…",
            ),
            { r -> if (r == null) customOpen = true else onRange(r) },
        )
        if (sets) MenuChip(
            if (f.hardOnly) "Hard sets" else "All working sets",
            listOf(true to "Hard sets (RIR 0–2)", false to "All working sets"),
            { FilterState.filters = f.copy(hardOnly = it) },
            selected = false,
        )
        if (split) MenuChip(
            f.split ?: "All days",
            listOf<Pair<String?, String>>(null to "All days") + data.splits.map { it to it },
            { FilterState.filters = f.copy(split = it) },
            selected = f.split != null,
        )
        if (gym && data.gyms.isNotEmpty()) MenuChip(
            f.gym ?: "All gyms",
            listOf<Pair<String?, String>>(null to "All gyms") + data.gyms.map { it to it },
            { FilterState.filters = f.copy(gym = it) },
            selected = f.gym != null,
        )
    }
    if (customOpen) {
        val state = rememberDateRangePickerState()
        DatePickerDialog(
            onDismissRequest = { customOpen = false },
            confirmButton = {
                TextButton(onClick = {
                    val a = state.selectedStartDateMillis
                    val b = state.selectedEndDateMillis ?: a
                    if (a != null && b != null) {
                        val from = Instant.ofEpochMilli(a).atZone(ZoneOffset.UTC).toLocalDate()
                        val to = Instant.ofEpochMilli(b).atZone(ZoneOffset.UTC).toLocalDate()
                        onRange(RangeOption.Custom(minOf(from, to), maxOf(from, to)))
                    }
                    customOpen = false
                }) { Text("Apply") }
            },
            dismissButton = { TextButton(onClick = { customOpen = false }) { Text("Cancel") } },
        ) {
            DateRangePicker(state = state, modifier = Modifier.height(480.dp), title = { Text("Date range", Modifier.padding(16.dp)) })
        }
    }
}

@Composable
fun BodyScreen(nav: Nav) {
    val g = Gym.colors
    val data = rememberTrainingData()
    val f = FilterState.filters.copy(range = BodyState.range)
    val span = remember(data, f) { data.span(f.range) }
    val sets = remember(data, f) { data.setsIn(f, span) }
    val totals = remember(data, f) { Calc.mapTotals(data, sets) }
    val perWeek = totals.mapValues { Calc.weekly(it.value, span) }
    val states = perWeek.mapValues { (m, v) -> HeatMap.state(v, data.mapTargets[m]!!) }
    val sel = BodyState.selected

    LazyColumn(Modifier.fillMaxSize().then(ScreenPad), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            ScreenHeader("Body") {
                Segmented(listOf(false to "Week", true to "Total"), BodyState.total, { BodyState.total = it }, Modifier.width(140.dp))
            }
        }
        item { FilterBar(data, range = BodyState.range, onRange = { BodyState.range = it }) }
        item {
            BodyFigures(
                states = states,
                selected = sel,
                onTap = { m -> BodyState.selected = m },
                description = "Body map: ${if (f.hardOnly) "hard" else "working"} sets per week against each muscle's target, ${f.range.label}",
            )
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp, Alignment.CenterHorizontally), modifier = Modifier.fillMaxWidth()) {
                val h = g.heatMap
                LegendItem("None", h.none)
                LegendItem("Under", h.underLow, h.underHigh)
                LegendItem("In range", h.inRange)
                LegendItem("Over", h.over)
            }
        }
        item {
            Panel {
                Label("${if (f.hardOnly) "Hard sets" else "Working sets"} ${if (BodyState.total) "in total" else "per week"} · tap for details")
                val rows = MapMuscle.entries.sortedByDescending { totals[it] }
                rows.chunked(2).forEach { pair ->
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        pair.forEach { m ->
                            val v = if (BodyState.total) totals[m]!! else perWeek[m]!!
                            val t = data.mapTargets[m]!!
                            val under = perWeek[m]!! < t.low
                            Row(
                                Modifier.weight(1f).clip(RoundedCornerShape(10.dp)).background(if (m == sel) g.plateWash else g.chalk)
                                    .clickable { BodyState.selected = m }.padding(horizontal = 10.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Box(Modifier.width(10.dp).height(10.dp).clip(RoundedCornerShape(3.dp)).background(g.heatMap.of(states[m] ?: HeatState.NONE)))
                                Spacer(Modifier.width(8.dp))
                                Text(m.label, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f), maxLines = 1)
                                Text(fmt1(v), style = MaterialTheme.typography.labelLarge, color = if (under && !BodyState.total) g.warn else g.iron)
                            }
                        }
                        if (pair.size == 1) Spacer(Modifier.weight(1f))
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
        }
    }

    if (sel != null) MuscleSheet(nav, data, sel, onDismiss = { BodyState.selected = null })
}

/** A colour of the map and what it means; two colours share one swatch, half each. */
@Composable
private fun LegendItem(text: String, color: Color, second: Color = color) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.width(10.dp).height(10.dp).clip(RoundedCornerShape(3.dp))) {
            Box(Modifier.weight(1f).fillMaxHeight().background(color))
            Box(Modifier.weight(1f).fillMaxHeight().background(second))
        }
        Spacer(Modifier.width(5.dp))
        Label(text)
    }
}

@Composable
private fun MuscleSheet(nav: Nav, data: TrainingData, m: MapMuscle, onDismiss: () -> Unit) {
    val g = Gym.colors
    val f = FilterState.filters.copy(range = BodyState.range)
    val span = data.span(f.range)
    val sets = data.setsIn(f, span)
    val total = Calc.mapTotals(data, sets)[m]!!
    val perWeek = Calc.weekly(total, span)
    val t = data.mapTargets[m]!!
    // Trend: at least the last 8 weeks so there is a line to read.
    val trendSpan = if (span.days < 56) data.span(RangeOption.Weeks(8)) else span
    val trendSets = data.setsIn(f.copy(range = RangeOption.Custom(trendSpan.from, trendSpan.to)), trendSpan)
    val weekly = Calc.weeklySeries(data, trendSets, trendSpan, m)
    val shares = Calc.exercisesFor(data, m, sets)
    var picked by remember { mutableStateOf<Int?>(null) }
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = false)

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = state, containerColor = g.surface) {
        Column(Modifier.padding(horizontal = 16.dp).padding(bottom = 24.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.Bottom) {
                Text(m.label, style = MaterialTheme.typography.headlineMedium, modifier = Modifier.weight(1f))
                BigNumber(fmt1(perWeek), "/ week", size = 32)
            }
            val status = when {
                perWeek < t.low -> "below target"
                perWeek > t.high -> "above target"
                else -> "in the target band"
            }
            Text(
                "Target ${fmt(t.low)}–${fmt(t.high)} ${if (f.hardOnly) "hard" else "working"} sets a week · $status · ${fmt1(total)} sets in ${f.range.label.lowercase()}",
                style = MaterialTheme.typography.bodySmall, color = g.iron2,
            )
            Label("Weekly trend (shaded band = target)")
            WeeklyBars(
                weekly.map { (d, v) -> Dates.short(d).substringBefore(' ') + "/" + d.monthValue to v },
                band = t, selected = picked, onTap = { picked = it },
                description = "${m.label} sets per week",
            )
            picked?.let { i -> weekly.getOrNull(i)?.let { (d, v) -> Label("Week of ${Dates.short(d)}: ${fmt1(v)} sets") } }
            Label("Exercises that train it")
            if (shares.isEmpty()) EmptyNote("Nothing in this range trains ${m.label.lowercase()}.")
            shares.forEachIndexed { i, s ->
                RowItem(
                    title = data.name(s.exerciseId),
                    subtitle = "${s.sets} sets × ${fmt(s.credit)} = ${fmt1(s.total)} · ${fmt1(Calc.weekly(s.total, span))} / week",
                    divider = i > 0,
                    onClick = {
                        val ids = sets.filter { it.exerciseId == s.exerciseId }.map { it.id }
                        onDismiss(); nav.go(Route.Sets("${data.name(s.exerciseId)} · ${f.range.label}", ids))
                    },
                ) { Icon(Ico.RIGHT, size = 16.dp) }
            }
            if (shares.isNotEmpty()) SecondaryButton("See all ${fmt1(total)} sets", {
                val ids = sets.filter { (data.mapCredit(it.exerciseId)[m] ?: 0.0) > 0 }.map { it.id }
                onDismiss(); nav.go(Route.Sets("${m.label} · ${f.range.label}", ids))
            })
            TextButton(onClick = { onDismiss(); nav.go(Route.Data) }) { Text("Change which exercises count for ${m.parent.label.lowercase()}") }
        }
    }
}
