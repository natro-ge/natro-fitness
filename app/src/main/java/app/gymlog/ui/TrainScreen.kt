@file:OptIn(ExperimentalLayoutApi::class)

package app.gymlog.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.gymlog.data.Calc
import app.gymlog.data.DayTemplates
import app.gymlog.data.Dates
import app.gymlog.data.MapMuscle
import app.gymlog.data.MuscleGroups
import app.gymlog.data.RangeOption
import app.gymlog.data.Splits
import app.gymlog.data.TrainingData
import app.gymlog.data.fmt1
import app.gymlog.session.SessionController
import app.gymlog.session.SessionService
import app.gymlog.ui.theme.Gym
import app.gymlog.ui.theme.NumberStyle

private val TRAIN_CARDS = listOf("next" to "Next up", "week" to "This week", "under" to "Under target", "recent" to "Recent sessions")

fun splitAbbrev(split: String) = when (split) {
    "Push" -> "Pu"; "Pull" -> "Pl"; "Legs" -> "Lg"; "Freestyle" -> "Fr"; else -> split.take(2)
}

@Composable
fun TrainScreen(nav: Nav) {
    val c = SessionController
    val st = c.state
    val ctx = LocalContext.current
    val data = remember(st.version, c.dataVersion) { TrainingData.load(c.db, c.catalog) }
    val recent = remember(st.version, c.dataVersion) {
        c.db.recentSessions(8).map { s -> s to c.db.setsForSession(s.id) }
    }
    var order by remember { mutableStateOf(c.prefs.cardOrder("train", TRAIN_CARDS.map { it.first })) }
    var hidden by remember { mutableStateOf(c.prefs.hiddenCards("train")) }
    var layoutOpen by remember { mutableStateOf(false) }
    var freestyleOpen by remember { mutableStateOf(false) }

    fun start(split: String, groups: List<String>) {
        c.startSession(split, groups)
        SessionService.start(ctx)
        nav.openSession()
        if (c.state.exercise == null) nav.go(Route.PickAdd)
    }

    LazyColumn(Modifier.fillMaxSize().then(ScreenPad), verticalArrangement = Gap) {
        item {
            ScreenHeader("GymLog") {
                IconButton(Ico.SPARK, "Preview plan with Claude", { nav.go(Route.Plan(c.suggestedSplit())) })
                IconButton(Ico.GEAR, "Settings", { nav.go(Route.Settings) })
            }
        }
        if (st.session != null) {
            item {
                Panel {
                    Label("Session in progress")
                    Text(st.session.split, style = MaterialTheme.typography.displaySmall)
                    Text("${st.sessionSets.count { !it.warmup }} working sets · started ${app.gymlog.vault.Markdown.time(st.session.startedAt)}", color = Gym.colors.iron2)
                    PrimaryButton("Open session", { nav.openSession() }, icon = Ico.PLAY)
                }
            }
        }
        order.filter { it !in hidden }.forEach { key ->
            when (key) {
                "next" -> if (st.session == null) item(key) { NextUpCard(nav, data, ::start) { freestyleOpen = true } }
                "week" -> item(key) { WeekCard(data) }
                "under" -> item(key) { UnderTargetCard(nav, data) }
                "recent" -> item(key) {
                    Panel {
                        Label("Recent")
                        if (recent.isEmpty()) EmptyNote("No sessions yet. Start one above, or import your history in Settings.")
                        recent.forEachIndexed { i, (s, sets) ->
                            val w = sets.count { !it.warmup }
                            RowItem(
                                title = s.split + if (s.hidden) " · hidden" else "",
                                subtitle = "${Dates.withDow(s.startedAt)} · $w sets · ${Calc.minutes(s, sets)} min" + (s.gym?.let { " · $it" } ?: ""),
                                onClick = { nav.go(Route.SessionDetail(s.id)) },
                                divider = i > 0,
                            ) { Icon(Ico.RIGHT, size = 16.dp) }
                        }
                    }
                }
            }
        }
        item {
            TextButton(onClick = { layoutOpen = true }, modifier = Modifier.fillMaxWidth().height(48.dp)) {
                Icon(Ico.LAYOUT, size = 16.dp); Spacer(Modifier.width(6.dp)); Text("Rearrange or hide cards", color = Gym.colors.iron2)
            }
            Spacer(Modifier.height(8.dp))
        }
    }

    if (layoutOpen) LayoutDialog(TRAIN_CARDS, order, hidden, onDismiss = { layoutOpen = false }) { o, h ->
        order = o; hidden = h
        c.prefs.setCardOrder("train", o); c.prefs.setHiddenCards("train", h)
    }

    if (freestyleOpen) {
        val chosen = remember { mutableStateOf(setOf<String>()) }
        AlertDialog(
            onDismissRequest = { freestyleOpen = false },
            title = { Text("Freestyle: what are you training?") },
            text = {
                FlowChips {
                    MuscleGroups.all.forEach { g ->
                        Chip(g, selected = g in chosen.value, onClick = {
                            chosen.value = if (g in chosen.value) chosen.value - g else chosen.value + g
                        })
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    freestyleOpen = false
                    start(Splits.FREESTYLE, MuscleGroups.all.filter { it in chosen.value })
                }) { Text("Start") }
            },
            dismissButton = { TextButton(onClick = { freestyleOpen = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun NextUpCard(nav: Nav, data: TrainingData, start: (String, List<String>) -> Unit, onFreestyle: () -> Unit) {
    val c = SessionController
    val split = c.suggestedSplit()
    val idx = Splits.rotation.indexOf(split) + 1
    val names = DayTemplates.days[split].orEmpty().map { shortName(it.name) }
    Panel {
        Label("Next up · day $idx of your ${Splits.rotation.size}-day plan")
        Text(split, style = MaterialTheme.typography.displayMedium)
        if (names.isNotEmpty()) FlowChips {
            names.take(3).forEach { Chip(it) }
            if (names.size > 3) Chip("+${names.size - 3}")
        }
        PrimaryButton("Start $split", { start(split, Splits.groups[split].orEmpty()) }, icon = Ico.PLAY, height = 56.dp)
        SecondaryButton("Preview plan with Claude", { nav.go(Route.Plan(split)) }, icon = Ico.SPARK)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Label("Or start", Modifier.padding(end = 8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Splits.rotation.filter { it != split }.forEach { s -> Chip(s, onClick = { start(s, Splits.groups[s].orEmpty()) }) }
                Chip("Freestyle", onClick = onFreestyle)
            }
        }
    }
}

fun shortName(name: String) = name
    .replace("Barbell Bench Press", "Bench press").replace(" - Medium Grip", "")
    .replace("Seated Cable Rows", "Cable rows").replace("Wide-Grip Lat Pulldown", "Lat pulldown")
    .replace(Regex(" \\(.*\\)"), "")
    .lowercase().replaceFirstChar { it.uppercase() }

@Composable
private fun WeekCard(data: TrainingData) {
    val c = SessionController
    val g = Gym.colors
    val today = Dates.today()
    val monday = Dates.weekStart(today)
    val byDay = data.sessions.groupBy { Dates.day(it.startedAt) }
    val done = (0..6).sumOf { byDay[monday.plusDays(it.toLong())]?.size ?: 0 }
    Panel {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Label("This week", Modifier.weight(1f))
            Text("$done of ${c.prefs.daysPerWeek}", fontWeight = FontWeight.SemiBold, color = g.iron, style = MaterialTheme.typography.labelLarge)
            Text(" sessions", style = MaterialTheme.typography.labelMedium, color = g.dust)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            for (i in 0..6) {
                val d = monday.plusDays(i.toLong())
                val ss = byDay[d].orEmpty()
                val isToday = d == today
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("MTWTFSS"[i].toString(), style = MaterialTheme.typography.labelSmall, color = g.dust)
                    Spacer(Modifier.height(3.dp))
                    val shape = RoundedCornerShape(9.dp)
                    var m = Modifier.fillMaxWidth().height(34.dp).clip(shape)
                    m = when {
                        ss.isNotEmpty() -> m.background(g.iron)
                        isToday -> m.background(g.surface).drawBehind {
                            drawRoundRect(
                                g.plate, style = Stroke(width = 1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 5f))),
                                cornerRadius = CornerRadius(9.dp.toPx()),
                            )
                        }
                        else -> m.background(g.surface).border(1.dp, g.line, shape)
                    }
                    Box(m, contentAlignment = Alignment.Center) {
                        val text = when {
                            ss.isNotEmpty() -> ss.joinToString("+") { splitAbbrev(it.split) }
                            isToday -> splitAbbrev(c.suggestedSplit())
                            else -> ""
                        }
                        Text(
                            text, style = NumberStyle.copy(fontSize = 14.sp), maxLines = 1,
                            color = if (ss.isNotEmpty()) g.chalk else if (isToday) g.plate else g.dust,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun UnderTargetCard(nav: Nav, data: TrainingData) {
    val lag = remember(data) { Calc.underTarget(data, 4) }
    Panel {
        Label("Under target, last 4 weeks (hard sets per week)")
        if (lag.isEmpty()) EmptyNote("Every muscle is at or above its weekly target.")
        else FlowChips {
            lag.forEach { l ->
                Chip("${l.muscle.label} ${fmt1(l.perWeek)} / ${app.gymlog.data.fmt(l.target.low)}", onClick = {
                    BodyState.range = RangeOption.Weeks(4) // the weeks this card counts
                    BodyState.selected = MapMuscle.of(l.muscle)
                    nav.tab(Route.Body)
                })
            }
        }
    }
}

/** Reorder (up/down) and show/hide cards. */
@Composable
fun LayoutDialog(
    cards: List<Pair<String, String>>,
    order: List<String>,
    hidden: Set<String>,
    onDismiss: () -> Unit,
    onSave: (List<String>, Set<String>) -> Unit,
) {
    var o by remember { mutableStateOf(order) }
    var h by remember { mutableStateOf(hidden) }
    val names = cards.toMap()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Cards") },
        text = {
            Column {
                o.forEachIndexed { i, key ->
                    if (i > 0) HorizontalDivider(color = Gym.colors.line)
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().height(52.dp)) {
                        Checkbox(checked = key !in h, onCheckedChange = { show -> h = if (show) h - key else h + key })
                        Text(names[key] ?: key, Modifier.weight(1f).clickable { h = if (key in h) h - key else h + key })
                        IconButton(Ico.UP, "Move up", { if (i > 0) o = o.toMutableList().apply { add(i - 1, removeAt(i)) } })
                        IconButton(Ico.DOWN, "Move down", { if (i < o.size - 1) o = o.toMutableList().apply { add(i + 1, removeAt(i)) } })
                    }
                }
            }
        },
        confirmButton = { Button(onClick = { onSave(o, h); onDismiss() }) { Text("Save") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
