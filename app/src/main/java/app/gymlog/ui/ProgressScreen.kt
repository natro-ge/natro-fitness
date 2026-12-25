package app.gymlog.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import app.gymlog.data.BodyEntry
import app.gymlog.data.Calc
import app.gymlog.data.Dates
import app.gymlog.data.FilterState
import app.gymlog.data.Muscle
import app.gymlog.data.MuscleCredit
import app.gymlog.data.TrainingData
import app.gymlog.data.fmt
import app.gymlog.data.fmt1
import app.gymlog.session.SessionController
import app.gymlog.ui.theme.Gym
import java.time.LocalDate
import kotlin.math.roundToInt

object ProgressState {
    var growth by mutableStateOf(false)
    var byMuscle by mutableStateOf(false)
    var exerciseId by mutableStateOf<String?>(null)
    var muscle by mutableStateOf(Muscle.CHEST)
    var measure by mutableStateOf(Calc.Measure.E1RM)
    var fixedKg by mutableStateOf<Double?>(null)
    var zoom by mutableStateOf<ClosedFloatingPointRange<Float>?>(null)
    var selected by mutableStateOf<Int?>(null)
    var growthTraining by mutableStateOf(false)
    var bodyMeasure by mutableStateOf("weight")
}

private fun epochDay(d: LocalDate) = d.toEpochDay().toFloat()
private fun dayLabel(x: Float) = Dates.short(LocalDate.ofEpochDay(x.roundToInt().toLong()))

@Composable
fun ProgressScreen(nav: Nav) {
    val data = rememberTrainingData()
    val s = ProgressState
    LazyColumn(Modifier.fillMaxSize().then(ScreenPad), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { ScreenHeader("Progress") }
        item { Segmented(listOf(false to "Strength", true to "Growth"), s.growth, { s.growth = it }) }
        if (!s.growth) strength(nav, data) else growth(nav, data)
        item { Spacer(Modifier.height(12.dp)) }
    }
}

// ------------------------------------------------------------------ strength

private fun androidx.compose.foundation.lazy.LazyListScope.strength(nav: Nav, data: TrainingData) {
    val s = ProgressState
    item { FilterBar(data, sets = false) }
    item { Segmented(listOf(false to "One exercise", true to "One muscle"), s.byMuscle, { s.byMuscle = it; s.selected = null; s.zoom = null }) }

    val f = FilterState.filters
    val inRange = data.sessionsIn(f).map { it.id }.toHashSet()
    val usage = data.sets.filter { !it.warmup }.groupBy { it.exerciseId }.mapValues { it.value.size }
    val exercises = usage.keys.sortedByDescending { usage[it] }

    if (!s.byMuscle) {
        val id = s.exerciseId?.takeIf { it in usage } ?: exercises.firstOrNull()
        if (id == null) {
            item { EmptyNote("Log a few sessions (or import your history in Settings) to see progress here.") }
            return
        }
        item {
            SelectBox(data.name(id), exercises.map { it to data.name(it) }) { s.exerciseId = it; s.selected = null; s.zoom = null; s.fixedKg = null }
        }
        val assisted = data.isAssisted(id)
        item {
            val opts = Calc.Measure.entries.filter { !(assisted && it == Calc.Measure.E1RM) }
            val m = if (assisted && s.measure == Calc.Measure.E1RM) Calc.Measure.TOP else s.measure
            Segmented(opts.map { it to it.label }, m, { s.measure = it; s.selected = null })
        }
        val measure = if (assisted && s.measure == Calc.Measure.E1RM) Calc.Measure.TOP else s.measure
        if (measure == Calc.Measure.REPS) item {
            val weights = Calc.weightsUsed(data, id)
            if (s.fixedKg == null || weights.none { it.first == s.fixedKg }) s.fixedKg = weights.firstOrNull()?.first
            FlowChips { weights.take(8).forEach { (kg, label) -> Chip(label, selected = kg == s.fixedKg, onClick = { s.fixedKg = kg; s.selected = null }) } }
        }
        val pts = Calc.strengthSeries(data, id, measure, s.fixedKg).filter { it.sessionId in inRange }
        item { StrengthCard(nav, data, pts, measure, assisted) }
        item { BaselineCard(data, id) }
        item {
            Panel {
                Label("Other exercises · change in est. 1RM over the range")
                val rows = exercises.filter { it != id && !data.isAssisted(it) }.mapNotNull { other ->
                    val p = Calc.strengthSeries(data, other, Calc.Measure.E1RM).filter { it.sessionId in inRange }
                    if (p.size < 2) null else Triple(other, (p.last().value / p.first().value - 1) * 100, p.size)
                }
                if (rows.isEmpty()) EmptyNote("Not enough sessions yet for other lifts.")
                rows.forEachIndexed { i, (other, pct, n) ->
                    RowItem(data.name(other), "$n sessions", onClick = { s.exerciseId = other; s.selected = null; s.zoom = null }, divider = i > 0) {
                        val g = Gym.colors
                        Text(
                            if (kotlin.math.abs(pct) < 1) "flat" else (if (pct > 0) "+" else "") + "${pct.roundToInt()}%",
                            color = if (pct >= 1) g.good else if (pct <= -1) g.warn else g.dust, fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
            }
        }
    } else {
        item {
            SelectBox(s.muscle.label, Muscle.entries.map { it to it.label }) { s.muscle = it; s.selected = null; s.zoom = null }
        }
        val ids = exercises.filter { MuscleCredit.main(data.credit(it)) == s.muscle || (data.credit(it)[s.muscle] ?: 0.0) >= 1.0 }
        val idx = Calc.strengthIndex(data, ids).filter { (d, _) -> FilterState.filters.let { ff -> data.span(ff.range).contains(Dates.startMs(d)) } }
        item {
            Panel {
                Label("Strength index for ${s.muscle.label.lowercase()} (first session of each lift = 100)")
                if (idx.size < 2) EmptyNote("Needs at least two sessions of a lift that mainly trains ${s.muscle.label.lowercase()}.")
                else {
                    val last = idx.last().second
                    BigNumber(fmt1(last), null, size = 30)
                    LineChart(
                        idx.map { ChartPoint(epochDay(it.first), it.second.toFloat()) },
                        selected = s.selected, onSelect = { s.selected = it },
                        zoom = s.zoom, onZoom = { s.zoom = it }, xLabel = ::dayLabel,
                        description = "Strength index for ${s.muscle.label}",
                    )
                    s.selected?.let { i -> idx.getOrNull(i)?.let { (d, v) -> Label("${Dates.withDow(d)}: index ${fmt1(v)}") } }
                    if (s.zoom != null) Chip("Reset zoom", onClick = { s.zoom = null })
                }
            }
        }
        item {
            Panel {
                Label("Lifts for ${s.muscle.label.lowercase()}")
                if (ids.isEmpty()) EmptyNote("No logged exercise mainly trains this muscle.")
                ids.forEachIndexed { i, id ->
                    val p = Calc.strengthSeries(data, id, Calc.Measure.E1RM).filter { it.sessionId in inRange }
                    val pct = if (p.size >= 2) (p.last().value / p.first().value - 1) * 100 else null
                    RowItem(data.name(id), "${p.size} sessions", onClick = {
                        s.byMuscle = false; s.exerciseId = id; s.selected = null; s.zoom = null
                    }, divider = i > 0) {
                        Text(pct?.let { (if (it >= 0) "+" else "") + "${it.roundToInt()}%" } ?: "–", color = Gym.colors.iron2)
                    }
                }
            }
        }
    }
}

@Composable
private fun StrengthCard(nav: Nav, data: TrainingData, pts: List<Calc.Point>, measure: Calc.Measure, assisted: Boolean) {
    val s = ProgressState
    val g = Gym.colors
    Panel {
        if (pts.isEmpty()) {
            EmptyNote(if (measure == Calc.Measure.REPS) "Pick a weight above." else "No sets in this range.")
            return@Panel
        }
        val unit = when (measure) { Calc.Measure.REPS -> "reps"; else -> "kg" }
        val last = pts.last()
        Row(verticalAlignment = Alignment.CenterVertically) {
            BigNumber(fmt1(last.value), unit, size = 32)
            Spacer(Modifier.weight(1f))
            if (pts.any { it.pr }) Label("● best", color = g.good)
        }
        if (pts.size >= 2) {
            val d = last.value - pts.first().value
            val weeks = ((last.day.toEpochDay() - pts.first().day.toEpochDay()) / 7.0).coerceAtLeast(1.0 / 7)
            val better = if (assisted && measure == Calc.Measure.TOP) d < 0 else d > 0
            Label(
                "${if (d >= 0) "+" else ""}${fmt1(d)} $unit in ${if (weeks < 1) "${(weeks * 7).roundToInt()} days" else "${fmt1(weeks)} weeks"}",
                color = if (kotlin.math.abs(d) < 0.05) g.dust else if (better) g.good else g.warn,
            )
        }
        if (assisted) Label("Counterweight: less weight is harder, so est. 1RM isn't shown and a lower top set is better.")
        LineChart(
            pts.map { ChartPoint(epochDay(it.day), it.value.toFloat(), it.pr) },
            selected = s.selected, onSelect = { s.selected = it },
            zoom = s.zoom, onZoom = { s.zoom = it },
            xLabel = ::dayLabel,
            description = "${measure.label} over time",
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            Label("Tap a point for that day · drag to zoom", Modifier.weight(1f))
            if (s.zoom != null) Chip("Reset zoom", onClick = { s.zoom = null })
        }
        s.selected?.let { pts.getOrNull(it) }?.let { p ->
            Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(g.plateWash).padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text("${Dates.withDow(p.day)} · ${p.label}" + if (p.pr) " · new best" else "", fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodyMedium)
                p.sets.forEach { st -> Text(st.short(), style = MaterialTheme.typography.bodySmall, color = g.iron2) }
                TextButton(onClick = { nav.go(Route.SessionDetail(p.sessionId)) }, modifier = Modifier.heightIn(min = 40.dp)) { Text("Open session") }
            }
        }
    }
}

/** Where this exercise's strength starts counting, for when he fixed his form or changed machine (see Baselines). */
@Composable
private fun BaselineCard(data: TrainingData, exerciseId: String) {
    val c = SessionController
    val from = data.baselines[exerciseId]
    var open by remember(exerciseId) { mutableStateOf(false) }
    // The days he did it, newest first: strength can count from any of them.
    val days = remember(data, exerciseId) {
        data.sets.filter { it.exerciseId == exerciseId && !it.warmup }.groupBy { Dates.day(it.loggedAt) }.toList().sortedByDescending { it.first }
    }
    Panel {
        if (from == null) Label("Fixed your form or changed machine? Count strength from that day on.")
        else {
            val left = days.count { Dates.startMs(it.first) < from }
            Text("Strength counts from ${Dates.withDow(from)}", fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodyMedium)
            if (left > 0) Label("$left earlier session${if (left == 1) " is" else "s are"} left out of strength, bests and plans. Volume and recovery still count them.")
        }
        TextButton(onClick = { open = true }, modifier = Modifier.heightIn(min = 40.dp)) { Text(if (from == null) "Reset strength baseline" else "Change baseline") }
    }
    if (open) BaselineDialog(data.name(exerciseId), days, from, onDismiss = { open = false }) { ms ->
        c.db.setBaseline(exerciseId, ms)
        ProgressState.selected = null
        ProgressState.zoom = null
        c.dataChanged()
        open = false
    }
}

@Composable
private fun BaselineDialog(name: String, days: List<Pair<LocalDate, List<app.gymlog.data.SetEntry>>>, from: Long?, onDismiss: () -> Unit, onSave: (Long?) -> Unit) {
    // Null = every session counts. A reset starts on the latest day: usually the first one done right.
    var picked by remember { mutableStateOf(if (from != null) Dates.day(from) else days.firstOrNull()?.first) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Count $name from") },
        text = {
            Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                days.forEach { (day, sets) -> BaselineOption(Dates.withDow(day), sets.joinToString(", ") { it.short() }, picked == day) { picked = day } }
                BaselineOption("All sessions", "No baseline: every session counts", picked == null) { picked = null }
            }
        },
        confirmButton = { Button(onClick = { onSave(picked?.let { Dates.startMs(it) }) }) { Text("Save") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun BaselineOption(title: String, subtitle: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 52.dp).selectable(selected = selected, role = Role.RadioButton, onClick = onClick).padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        RadioButton(selected = selected, onClick = null)
        Column(Modifier.weight(1f)) {
            Text(title, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodyMedium)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = Gym.colors.iron2)
        }
    }
}

@Composable
fun <T> SelectBox(label: String, options: List<Pair<T, String>>, onSelect: (T) -> Unit) {
    val g = Gym.colors
    var open by remember { mutableStateOf(false) }
    Box {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 52.dp).clip(RoundedCornerShape(12.dp)).background(g.surface)
                .border(1.dp, g.line, RoundedCornerShape(12.dp)).clickable { open = true }.padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(label, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            Icon(Ico.DOWN, size = 18.dp)
        }
        androidx.compose.material3.DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            options.forEach { (v, t) -> androidx.compose.material3.DropdownMenuItem(text = { Text(t) }, onClick = { open = false; onSelect(v) }) }
        }
    }
}

// ------------------------------------------------------------------ growth

private fun androidx.compose.foundation.lazy.LazyListScope.growth(nav: Nav, data: TrainingData) {
    val s = ProgressState
    item { Segmented(listOf(false to "Body", true to "Training"), s.growthTraining, { s.growthTraining = it; s.selected = null; s.zoom = null }) }
    if (!s.growthTraining) bodyGrowth() else trainingGrowth(nav, data)
}

private fun androidx.compose.foundation.lazy.LazyListScope.bodyGrowth() {
    item { BodyGrowth() }
}

@Composable
private fun BodyGrowth() {
    val c = SessionController
    val g = Gym.colors
    val s = ProgressState
    var version by remember { mutableStateOf(0) }
    val entries = remember(version, c.dataVersion) { c.db.bodyweights() }
    var logOpen by remember { mutableStateOf(false) }
    var delete by remember { mutableStateOf<BodyEntry?>(null) }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        PrimaryButton("Log bodyweight", { logOpen = true }, icon = Ico.PLUS)
        val measures = listOf("weight" to "Weight", "waist" to "Waist", "chest" to "Chest", "arm" to "Arm", "thigh" to "Thigh")
        FlowChips { measures.forEach { (k, l) -> Chip(l, selected = s.bodyMeasure == k, onClick = { s.bodyMeasure = k; s.selected = null }) } }
        val series: List<Pair<BodyEntry, Double>> = entries.mapNotNull { e ->
            val v = when (s.bodyMeasure) { "waist" -> e.waistCm; "chest" -> e.chestCm; "arm" -> e.armCm; "thigh" -> e.thighCm; else -> e.kg }
            v?.let { e to it }
        }
        Panel {
            if (series.isEmpty()) {
                EmptyNote(if (s.bodyMeasure == "weight") "Log your bodyweight once or twice a week, at the same time of day. Target: +0.3–0.7 kg a month." else "No ${s.bodyMeasure} measurements yet. Add them when you log bodyweight.")
                return@Panel
            }
            val unit = if (s.bodyMeasure == "weight") "kg" else "cm"
            val first = series.first()
            val last = series.last()
            BigNumber(fmt1(last.second), unit, size = 32)
            if (series.size >= 2) {
                val months = ((last.first.at - first.first.at) / 86_400_000.0 / 30.44).coerceAtLeast(1.0 / 30)
                val rate = (last.second - first.second) / months
                val status = if (s.bodyMeasure != "weight") "" else when {
                    rate < 0.3 -> " · below the +0.3–0.7 band"
                    rate > 0.7 -> " · above the band (more fat gain likely)"
                    else -> " · in the target band"
                }
                Label("${if (rate >= 0) "+" else ""}${fmt1(rate)} $unit a month$status", color = if (status.contains("in the target")) g.good else g.iron2)
            }
            val x0 = first.first.at
            LineChart(
                series.map { ChartPoint(epochDay(Dates.day(it.first.at)), it.second.toFloat()) },
                band = if (s.bodyMeasure == "weight") { x: Float ->
                    val months = ((x - epochDay(Dates.day(x0))) / 30.44f).coerceAtLeast(0f)
                    (first.second + 0.3 * months).toFloat() to (first.second + 0.7 * months).toFloat()
                } else null,
                selected = s.selected, onSelect = { s.selected = it },
                zoom = s.zoom, onZoom = { s.zoom = it },
                xLabel = ::dayLabel, fillArea = false,
                description = "Bodyweight over time with target band",
            )
            if (s.bodyMeasure == "weight") Label("Shaded: +0.3 to +0.7 kg a month from your first entry")
            s.selected?.let { series.getOrNull(it) }?.let { (e, v) -> Label("${Dates.withDow(e.at)}: ${fmt1(v)} $unit" + (e.note?.let { " · $it" } ?: "")) }
            if (s.zoom != null) Chip("Reset zoom", onClick = { s.zoom = null })
        }
        if (entries.isNotEmpty()) Panel {
            Label("Entries")
            entries.reversed().take(12).forEachIndexed { i, e ->
                RowItem(
                    "${fmt1(e.kg)} kg",
                    Dates.withDow(e.at) + listOfNotNull(
                        e.waistCm?.let { "waist ${fmt1(it)}" }, e.chestCm?.let { "chest ${fmt1(it)}" },
                        e.armCm?.let { "arm ${fmt1(it)}" }, e.thighCm?.let { "thigh ${fmt1(it)}" },
                    ).joinToString("") { " · $it" },
                    divider = i > 0,
                ) { IconButton(Ico.CLOSE, "Delete entry", { delete = e }) }
            }
        }
    }

    if (logOpen) BodyweightDialog(c.prefs.bodyweightKg, onDismiss = { logOpen = false }) { e ->
        c.db.insertBodyweight(e)
        c.prefs.bodyweightKg = e.kg
        version++
        logOpen = false
    }
    delete?.let { e ->
        ConfirmDialog("Delete entry?", "${fmt1(e.kg)} kg on ${Dates.withDow(e.at)}.", "Delete", {
            c.db.deleteBodyweight(e.id); version++
        }, { delete = null }, danger = true)
    }
}

@Composable
private fun BodyweightDialog(last: Double, onDismiss: () -> Unit, onSave: (BodyEntry) -> Unit) {
    var kg by remember { mutableStateOf(fmt1(last)) }
    var waist by remember { mutableStateOf("") }
    var chest by remember { mutableStateOf("") }
    var arm by remember { mutableStateOf("") }
    var thigh by remember { mutableStateOf("") }
    fun num(t: String) = t.replace(',', '.').toDoubleOrNull()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Log bodyweight") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(kg, { kg = it }, label = { Text("Bodyweight, kg") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
                Label("Optional measurements, cm")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(waist, { waist = it }, label = { Text("Waist") }, singleLine = true, modifier = Modifier.weight(1f),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
                    OutlinedTextField(chest, { chest = it }, label = { Text("Chest") }, singleLine = true, modifier = Modifier.weight(1f),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(arm, { arm = it }, label = { Text("Arm") }, singleLine = true, modifier = Modifier.weight(1f),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
                    OutlinedTextField(thigh, { thigh = it }, label = { Text("Thigh") }, singleLine = true, modifier = Modifier.weight(1f),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
                }
            }
        },
        confirmButton = {
            Button(enabled = num(kg) != null, onClick = {
                onSave(BodyEntry(0, System.currentTimeMillis(), num(kg)!!, num(waist), num(chest), num(arm), num(thigh)))
            }) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

private fun androidx.compose.foundation.lazy.LazyListScope.trainingGrowth(nav: Nav, data: TrainingData) {
    item { FilterBar(data) }
    item {
        val f = FilterState.filters
        val span = data.span(f.range)
        val sets = data.setsIn(f, span)
        val weekly = Calc.weeklySeries(data, sets, span, null)
        Panel {
            Label("${if (f.hardOnly) "Hard" else "Working"} sets per week")
            WeeklyBars(weekly.map { (d, v) -> "${d.dayOfMonth}/${d.monthValue}" to v }, onTap = { i ->
                val wk = weekly[i].first
                val ids = sets.filter { Dates.weekStart(Dates.day(it.loggedAt)) == wk }.map { it.id }
                nav.go(Route.Sets("Week of ${Dates.short(wk)}", ids))
            }, description = "Sets per week")
        }
    }
    item {
        val f = FilterState.filters
        val span = data.span(f.range)
        val sets = data.setsIn(f.copy(hardOnly = false), span)
        val weeks = generateSequence(Dates.weekStart(span.from)) { it.plusWeeks(1) }.takeWhile { !it.isAfter(span.to) }.toList()
        val vol = weeks.map { w -> w to sets.filter { Dates.weekStart(Dates.day(it.loggedAt)) == w }.sumOf { it.volumeKg } / 1000.0 }
        Panel {
            Label("Volume per week, tonnes (working sets)")
            WeeklyBars(vol.map { (d, v) -> "${d.dayOfMonth}/${d.monthValue}" to v }, description = "Volume per week")
        }
    }
    item {
        val ids = data.sets.map { it.exerciseId }.distinct()
        val f = FilterState.filters
        val span = data.span(f.range)
        val idx = Calc.strengthIndex(data, ids).filter { span.contains(Dates.startMs(it.first)) }
        Panel {
            Label("Strength index, all lifts (each lift's first session = 100)")
            if (idx.size < 2) EmptyNote("Needs two or more sessions.")
            else {
                BigNumber(fmt1(idx.last().second), null, size = 28)
                LineChart(idx.map { ChartPoint(epochDay(it.first), it.second.toFloat()) }, xLabel = ::dayLabel, height = 160.dp, description = "Strength index")
            }
        }
    }
}
