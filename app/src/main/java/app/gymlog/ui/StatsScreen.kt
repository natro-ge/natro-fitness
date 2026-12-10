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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.gymlog.data.Calc
import app.gymlog.data.Dates
import app.gymlog.data.FilterState
import app.gymlog.data.Muscle
import app.gymlog.data.Splits
import app.gymlog.data.TrainingData
import app.gymlog.data.fmt
import app.gymlog.data.fmt1
import app.gymlog.session.SessionController
import app.gymlog.ui.theme.Gym
import app.gymlog.ui.theme.NumberStyle
import kotlin.math.roundToInt

private val STATS_CARDS = listOf(
    "tiles" to "Summary tiles", "targets" to "Hard sets vs target", "effort" to "Effort mix",
    "calendar" to "Rotation calendar", "prs" to "Personal bests",
)

object StatsState {
    var groupBy by mutableStateOf("muscle")
}

@Composable
fun StatsScreen(nav: Nav) {
    val c = SessionController
    val data = rememberTrainingData()
    val f = FilterState.filters
    val span = remember(data, f) { data.span(f.range) }
    val sessions = remember(data, f) { data.sessionsIn(f, span) }
    val working = remember(data, f) { data.setsIn(f.copy(hardOnly = false), span) }
    val counted = remember(data, f) { data.setsIn(f, span) }
    var order by remember { mutableStateOf(c.prefs.cardOrder("stats", STATS_CARDS.map { it.first })) }
    var hidden by remember { mutableStateOf(c.prefs.hiddenCards("stats")) }
    var layoutOpen by remember { mutableStateOf(false) }

    fun open(title: String, sets: List<app.gymlog.data.SetEntry>) = nav.go(Route.Sets(title, sets.map { it.id }))

    LazyColumn(Modifier.fillMaxSize().then(ScreenPad), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { ScreenHeader("Stats") { IconButton(Ico.LAYOUT, "Rearrange or hide cards", { layoutOpen = true }) } }
        item { FilterBar(data) }
        order.filter { it !in hidden }.forEach { key ->
            when (key) {
                "tiles" -> item(key) {
                    val finished = sessions.filter { it.endedAt != null }
                    val mins = finished.map { s -> Calc.minutes(s, data.sets) }.takeIf { it.isNotEmpty() }?.average()
                    val mix = Calc.rirMix(working)
                    val hardLabel = if (f.hardOnly) "hard sets" else "sets"
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Tile(fmt1(sessions.size * 7.0 / span.days), "sessions / week", Modifier.weight(1f)) { open("All sets · ${f.range.label}", working) }
                            Tile("${counted.size}", "$hardLabel that counted", Modifier.weight(1f), suffix = "/ ${working.size}") { open("Counted sets · ${f.range.label}", counted) }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Tile(if (mix.rated == 0) "–" else "${(mix.r0.size * 100.0 / mix.rated).roundToInt()}%", "sets to failure", Modifier.weight(1f)) { open("Sets to failure", mix.r0) }
                            Tile(mins?.let { "${it.roundToInt()}" } ?: "–", "min per session", Modifier.weight(1f)) { open("All sets · ${f.range.label}", working) }
                        }
                    }
                }
                "targets" -> item(key) { TargetsCard(nav, data, counted, span) }
                "effort" -> item(key) {
                    val mix = Calc.rirMix(working)
                    val g = Gym.colors
                    Panel {
                        Label("Effort: reps left in the tank (working sets)")
                        val segs = listOf(
                            Triple("0", mix.r0, g.heat[5]), Triple("1", mix.r1, g.heat[4]),
                            Triple("2", mix.r2, g.heat[3]), Triple("3+", mix.r3, g.heat[0]),
                        )
                        if (mix.rated == 0) EmptyNote("No rated sets in this range.")
                        else {
                            StackBar(segs.map { Triple(it.first, it.second.size, it.third) }) { i -> open("RIR ${segs[i].first} sets", segs[i].second) }
                            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                segs.forEach { (l, ss, _) ->
                                    Text("$l: ${(ss.size * 100.0 / mix.rated).roundToInt()}%", style = MaterialTheme.typography.bodySmall, color = g.iron2,
                                        modifier = Modifier.clickable { open("RIR $l sets", ss) }.padding(vertical = 6.dp))
                                }
                            }
                            if (mix.unknown.isNotEmpty()) Label("${mix.unknown.size} sets without a rating")
                            Label("Hard sets are RIR 0–2. 3+ means three or more left, so they don't count as hard.")
                        }
                    }
                }
                "calendar" -> item(key) { CalendarCard(nav, data) }
                "prs" -> item(key) {
                    val prs = remember(data) { Calc.prs(data) }.filter { span.contains(it.set.loggedAt) }
                    Panel {
                        Label("Personal bests (est. 1RM) · ${f.range.label.lowercase()}")
                        if (prs.isEmpty()) EmptyNote("No new bests in this range.")
                        prs.take(15).forEachIndexed { i, pr ->
                            RowItem(
                                data.name(pr.set.exerciseId),
                                "${Dates.withDow(pr.set.loggedAt)} · ${pr.set.short()} · est. ${fmt1(pr.e1rm)} kg" +
                                    (pr.previous?.let { " (+${fmt1(pr.e1rm - it)})" } ?: ""),
                                onClick = { nav.go(Route.SessionDetail(pr.set.sessionId)) }, divider = i > 0,
                            ) { Icon(Ico.RIGHT, size = 16.dp) }
                        }
                    }
                }
            }
        }
        item { Spacer(Modifier.height(16.dp)) }
    }

    if (layoutOpen) LayoutDialog(STATS_CARDS, order, hidden, onDismiss = { layoutOpen = false }) { o, h ->
        order = o; hidden = h
        c.prefs.setCardOrder("stats", o); c.prefs.setHiddenCards("stats", h)
    }
}

@Composable
private fun TargetsCard(nav: Nav, data: TrainingData, counted: List<app.gymlog.data.SetEntry>, span: app.gymlog.data.Span) {
    val f = FilterState.filters
    val by = StatsState.groupBy
    Panel {
        Label("${if (f.hardOnly) "Hard" else "Working"} sets per week" + if (by == "muscle") " vs target" else "")
        Segmented(listOf("muscle" to "Muscle", "day" to "Day", "exercise" to "Exercise", "week" to "Week"), by, { StatsState.groupBy = it })
        val rows: List<Calc.Row> = when (by) {
            "muscle" -> {
                val totals = Calc.muscleTotals(data, counted)
                Muscle.entries.map { m ->
                    Calc.Row(m.label, Calc.weekly(totals[m]!!, span), data.targets[m], counted.filter { (data.credit(it.exerciseId)[m] ?: 0.0) > 0 })
                }.sortedByDescending { it.value }
            }
            "day" -> counted.groupBy { data.sessionById[it.sessionId]?.split ?: "?" }
                .map { (split, ss) -> Calc.Row(split, Calc.weekly(ss.size.toDouble(), span), null, ss) }
                .sortedBy { Splits.rotation.indexOf(it.label).let { i -> if (i < 0) 9 else i } }
            "exercise" -> counted.groupBy { it.exerciseId }
                .map { (id, ss) -> Calc.Row(data.name(id), Calc.weekly(ss.size.toDouble(), span), null, ss) }
                .sortedByDescending { it.value }
            else -> Calc.weeklySeries(data, counted, span, null).map { (wk, v) ->
                Calc.Row("Wk ${Dates.short(wk)}", v, null, counted.filter { Dates.weekStart(Dates.day(it.loggedAt)) == wk }, suffix = "sets")
            }
        }
        val scale = maxOf(rows.maxOfOrNull { maxOf(it.value, it.target?.high ?: 0.0) } ?: 1.0, 1.0)
        if (rows.isEmpty() || rows.all { it.value == 0.0 }) EmptyNote("No sets in this range.")
        rows.forEach { r ->
            BandBar(r.label, r.value, scale, r.target, fmt1(r.value)) { nav.go(Route.Sets("${r.label} · ${f.range.label}", r.sets.map { it.id })) }
        }
        if (by == "muscle") Label("Bars: sets per week (main muscle 1, helpers 0.5). Shaded: your target.")
        if (by == "week") Label("Total for each week (not averaged).")
    }
}

@Composable
private fun CalendarCard(nav: Nav, data: TrainingData) {
    val g = Gym.colors
    val c = SessionController
    val today = Dates.today()
    val start = Dates.weekStart(today).minusWeeks(5)
    val byDay = data.sessions.groupBy { Dates.day(it.startedAt) }
    fun colorOf(split: String) = when (split) {
        "Push" -> g.heat[4]; "Pull" -> g.heat[3]; "Legs" -> g.heat[5]; else -> g.heat[1]
    }
    Panel {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Label("Rotation, last 6 weeks", Modifier.weight(1f))
            Label("Next: ${c.suggestedSplit()}", color = g.plate)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Spacer(Modifier.width(40.dp))
            "MTWTFSS".forEach { Text(it.toString(), Modifier.weight(1f), style = MaterialTheme.typography.labelSmall, color = g.dust) }
        }
        for (w in 0 until 6) {
            val monday = start.plusWeeks(w.toLong())
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(Dates.short(monday), Modifier.width(40.dp), style = MaterialTheme.typography.labelSmall, color = g.dust)
                for (d in 0..6) {
                    val day = monday.plusDays(d.toLong())
                    val ss = byDay[day].orEmpty()
                    val shape = RoundedCornerShape(6.dp)
                    var m = Modifier.weight(1f).height(30.dp).clip(shape)
                    m = if (ss.isNotEmpty()) m.background(colorOf(ss.first().split)).clickable { nav.go(Route.SessionDetail(ss.first().id)) }
                    else m.background(g.chalk).border(1.dp, if (day == today) g.plate else g.line, shape)
                    Box(m, contentAlignment = Alignment.Center) {
                        if (ss.isNotEmpty()) Text(
                            ss.joinToString("") { splitAbbrev(it.split).take(2) }, style = NumberStyle.copy(fontSize = 12.sp),
                            color = if (ss.first().split == "Freestyle") g.iron else androidx.compose.ui.graphics.Color.White, maxLines = 1,
                        )
                    }
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            listOf("Push", "Pull", "Legs", "Freestyle").forEach { s ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.width(10.dp).height(10.dp).clip(RoundedCornerShape(3.dp)).background(colorOf(s)))
                    Text(" $s", style = MaterialTheme.typography.labelSmall, color = g.iron2)
                }
            }
        }
    }
}
