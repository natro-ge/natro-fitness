package app.gymlog.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.gymlog.ai.DayPlan
import app.gymlog.ai.PlanCache
import app.gymlog.ai.PlanClient
import app.gymlog.ai.PlanException
import app.gymlog.ai.PlannedExercise
import app.gymlog.data.Dates
import app.gymlog.data.TrainingData
import app.gymlog.data.WeightUnit
import app.gymlog.data.fmt
import app.gymlog.session.SessionController
import app.gymlog.session.SessionService
import app.gymlog.ui.theme.Gym
import app.gymlog.ui.theme.NumberStyle
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/** Plans per day, the request in flight and its error. Lives outside the screen so a request survives navigation. */
object PlanStore {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var cache: PlanCache? = null
    val plans = mutableStateMapOf<String, DayPlan>()
    val loading = mutableStateMapOf<String, Boolean>()
    val errors = mutableStateMapOf<String, String>()
    /** His note for Claude per day, sent with the next request ("left knee hurts", "45 minutes only"). */
    val notes = mutableStateMapOf<String, String>()

    private fun cache(): PlanCache = cache ?: PlanCache(app.gymlog.GymApp.instance).also { cache = it }

    fun get(split: String): DayPlan? = plans[split] ?: cache().load(split)?.also { plans[split] = it }

    fun generate(split: String) {
        if (loading[split] == true) return
        val key = SessionController.secure.apiKey()
        if (key == null) { errors[split] = "Add your Anthropic API key in Settings → Claude first."; return }
        loading[split] = true
        errors.remove(split)
        scope.launch {
            try {
                val data = TrainingData.load(SessionController.db, SessionController.catalog)
                val plan = PlanClient.generate(key, split, data, notes[split].orEmpty())
                plans[split] = plan
                cache().save(plan)
            } catch (e: PlanException) {
                errors[split] = e.message ?: "Something went wrong."
            } catch (e: Exception) {
                errors[split] = "Something went wrong: ${e.message ?: e.javaClass.simpleName}"
            } finally {
                loading[split] = false
            }
        }
    }

    /** A plan made elsewhere (Natro's coach): shown and saved as if Claude had just made it here. */
    fun put(plan: DayPlan) {
        plans[plan.split] = plan
        errors.remove(plan.split)
        cache().save(plan)
    }

    fun remove(split: String) {
        plans.remove(split)
        cache().delete(split)
    }

    private fun update(split: String, f: (List<PlannedExercise>) -> List<PlannedExercise>) {
        val p = get(split) ?: return
        val np = p.copy(exercises = f(p.exercises), edited = true)
        plans[split] = np
        cache().save(np)
    }

    fun setWeight(split: String, i: Int, w: Double, u: WeightUnit) = update(split) { l -> l.mapIndexed { j, e -> if (j == i) e.copy(weight = w, unit = u) else e } }
    fun setSets(split: String, i: Int, sets: Int) = update(split) { l -> l.mapIndexed { j, e -> if (j == i) e.copy(sets = sets.coerceIn(1, 10)) else e } }
    fun remove(split: String, i: Int) = update(split) { l -> l.filterIndexed { j, _ -> j != i } }
    fun move(split: String, i: Int, dir: Int) = update(split) { l ->
        val j = i + dir
        if (j !in l.indices) l else l.toMutableList().apply { add(j, removeAt(i)) }
    }

    /** Swap in another exercise, starting from your last working weight on it. */
    fun swap(split: String, i: Int, exerciseId: String) {
        val c = SessionController
        val ex = c.catalog.byId(exerciseId) ?: return
        val last = c.db.lastTimeSets(exerciseId, -1).filter { !it.warmup }
        val top = last.maxByOrNull { it.weightKg }
        update(split) { l ->
            l.mapIndexed { j, e ->
                if (j != i) e else e.copy(
                    exerciseId = ex.id, name = ex.name,
                    weight = top?.weight ?: 0.0, unit = top?.unit ?: c.db.prefs(ex.id).unit ?: c.prefs.defaultUnit,
                    warmups = emptyList(), cue = "",
                    reason = if (top != null) "Swapped in by you. Last time ${top.short()}." else "Swapped in by you.",
                )
            }
        }
    }
}

@Composable
fun PlanScreen(nav: Nav, split: String) {
    val c = SessionController
    val ctx = LocalContext.current
    val g = Gym.colors
    val cached = remember(split) { PlanStore.get(split) }
    val plan = PlanStore.plans[split] ?: cached
    val loading = PlanStore.loading[split] == true
    val error = PlanStore.errors[split]
    val hasKey = remember { c.secure.hasApiKey }
    var editing by remember { mutableStateOf(false) }
    var weightFor by remember { mutableStateOf<Int?>(null) }
    var noteOpen by remember { mutableStateOf(false) }

    // First visit with a key and nothing cached: ask right away.
    LaunchedEffect(split) { if (plan == null && hasKey && !loading) PlanStore.generate(split) }

    LazyColumn(Modifier.fillMaxSize().then(ScreenPad), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            ScreenHeader("$split plan", onBack = { nav.back() }) {
                if (hasKey) IconButton(Ico.REDO, "Regenerate", { PlanStore.generate(split) })
            }
        }
        if (!hasKey) item {
            Panel {
                Text("Claude needs your API key", style = MaterialTheme.typography.titleMedium)
                Text("Add an Anthropic API key in Settings → Claude. It's stored encrypted on this phone and only sent to Anthropic.", color = g.iron2)
                SecondaryButton("Open settings", { nav.go(Route.Settings) }, icon = Ico.GEAR)
            }
        }
        if (hasKey) item { TodayPanel() }
        if (hasKey) item {
            val note = PlanStore.notes[split].orEmpty()
            Panel {
                if (!noteOpen && note.isBlank()) {
                    SecondaryButton("Note for Claude", { noteOpen = true }, icon = Ico.EDIT)
                } else {
                    OutlinedTextField(
                        note, { PlanStore.notes[split] = it }, Modifier.fillMaxWidth(),
                        label = { Text("Note for Claude") },
                        placeholder = { Text("e.g. leg is hurt, skip chest, 45 minutes only") },
                    )
                    PrimaryButton(if (plan == null) "Ask Claude" else "Plan again with this note",
                        { PlanStore.generate(split) }, icon = Ico.SPARK, enabled = !loading && note.isNotBlank())
                }
            }
        }
        if (loading) item {
            Panel {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.5.dp, color = g.plate)
                    Spacer(Modifier.width(12.dp))
                    Column {
                        Text("Asking Claude…", fontWeight = FontWeight.SemiBold)
                        Text("Reading your last weeks of sets. This can take a minute.", style = MaterialTheme.typography.bodySmall, color = g.dust)
                    }
                }
            }
        }
        if (error != null && !loading) item {
            Panel {
                Text(error, color = MaterialTheme.colorScheme.error)
                if (hasKey) SecondaryButton("Try again", { PlanStore.generate(split) }, icon = Ico.REDO)
            }
        }
        if (plan != null) {
            item {
                Label(
                    "Made by Claude from your last ${plan.weeksUsed} weeks and your goal: ${c.prefs.goal.lowercase()}, ${c.prefs.daysPerWeek} days a week · " +
                        "${Dates.withDow(plan.createdAt)} ${app.gymlog.vault.Markdown.time(plan.createdAt)}" + if (plan.edited) " · edited" else "",
                )
                if (plan.asked.isNotBlank()) Label("You asked: ${plan.asked}")
            }
            itemsIndexed(plan.exercises, key = { i, e -> "$i-${e.exerciseId}" }) { i, e ->
                PlanRow(i, e, editing,
                    onWeight = { weightFor = i },
                    onSwap = { nav.go(Route.PlanPick(split, i)) },
                    onRemove = { PlanStore.remove(split, i) },
                    onMove = { d -> PlanStore.move(split, i, d) },
                    onSets = { s -> PlanStore.setSets(split, i, s) },
                )
            }
            if (plan.note.isNotBlank()) item {
                Text(
                    plan.note, style = MaterialTheme.typography.bodyMedium, color = g.iron,
                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(g.plateWash).padding(12.dp),
                )
            }
            item {
                val busy = c.state.session != null
                if (busy) Label("A session is already running. Finish it to start this plan.")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(bottom = 16.dp)) {
                    SecondaryButton(if (editing) "Done" else "Edit", { editing = !editing }, Modifier.weight(1f), icon = if (editing) null else Ico.EDIT)
                    PrimaryButton("Start this", {
                        c.startSessionWithPlan(split, plan.exercises.map { it.toTarget() })
                        SessionService.start(ctx)
                        nav.tab(Route.Train)
                        nav.openSession()
                    }, Modifier.weight(1f), icon = Ico.PLAY, enabled = !busy && plan.exercises.isNotEmpty())
                }
            }
        } else if (!loading && hasKey && error == null) item {
            EmptyNote("No plan yet for $split.")
            PrimaryButton("Ask Claude", { PlanStore.generate(split) }, icon = Ico.SPARK)
        }
    }

    weightFor?.let { i ->
        val e = plan?.exercises?.getOrNull(i)
        if (e == null) weightFor = null else WeightDialog(e.weight, e.unit, onDismiss = { weightFor = null }) { w, u ->
            PlanStore.setWeight(split, i, w, u); weightFor = null
        }
    }
}

@Composable
private fun PlanRow(
    i: Int, e: PlannedExercise, editing: Boolean,
    onWeight: () -> Unit, onSwap: () -> Unit, onRemove: () -> Unit, onMove: (Int) -> Unit, onSets: (Int) -> Unit,
) {
    val g = Gym.colors
    val ex = SessionController.catalog.byId(e.exerciseId)
    val warning = remember(e.exerciseId, e.weight, e.unit) { e.weightWarning() }
    Column {
        HorizontalDivider(color = g.line)
        Row(Modifier.fillMaxWidth().padding(top = 10.dp), verticalAlignment = Alignment.Top) {
            Text("${i + 1}", style = NumberStyle.copy(fontSize = 18.sp), color = g.dust, modifier = Modifier.width(24.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(e.name, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                    Text(
                        if (e.weight == 0.0 && ex?.isBodyweight == true) "BW" else "${fmt(e.weight)} ${e.unit.label}",
                        style = NumberStyle.copy(fontSize = 22.sp), color = if (editing) g.plate else g.iron,
                        modifier = if (editing) Modifier.clickable(onClick = onWeight).padding(4.dp) else Modifier,
                    )
                }
                Text("${e.sets} × ${e.repsLow}–${e.repsHigh} · RIR ${e.rirTarget}", style = MaterialTheme.typography.bodyMedium, color = g.iron2)
                warning?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = g.warn) }
                if (ex?.equipment == "barbell" && e.unit == WeightUnit.KG) {
                    platesPerSide(e.weight)?.let { plates ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            PlateDiagram(plates)
                            Spacer(Modifier.width(8.dp))
                            Text(
                                if (plates.isEmpty()) "Empty 20 kg bar" else "20 kg bar + ${plates.joinToString(" + ") { fmt(it) }} each side",
                                style = MaterialTheme.typography.bodySmall, color = g.iron2,
                            )
                        }
                    }
                }
                if (e.warmups.isNotEmpty()) Text(
                    "Warm-up: " + e.warmups.joinToString(", ") { "${fmt(it.weight)} ${it.unit.label} × ${it.reps}" },
                    style = MaterialTheme.typography.bodySmall, color = g.iron2,
                )
                if (e.cue.isNotBlank()) Text(e.cue, style = MaterialTheme.typography.bodySmall, color = g.iron)
                if (e.reason.isNotBlank()) Text(e.reason, style = MaterialTheme.typography.bodySmall, color = g.dust)
                if (editing) Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Chip("Weight", onClick = onWeight)
                    Chip("Swap", onClick = onSwap)
                    Chip("Sets −", onClick = { onSets(e.sets - 1) })
                    Chip("+", onClick = { onSets(e.sets + 1) })
                }
                if (editing) Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Chip("Move up", onClick = { onMove(-1) })
                    Chip("Move down", onClick = { onMove(1) })
                    Chip("Remove", onClick = onRemove)
                }
            }
        }
        Spacer(Modifier.height(6.dp))
    }
}

@Composable
fun WeightDialog(weight: Double, unit: WeightUnit, onDismiss: () -> Unit, onSave: (Double, WeightUnit) -> Unit) {
    var w by remember { mutableStateOf(fmt(weight)) }
    var u by remember { mutableStateOf(unit) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Weight") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(w, { w = it }, singleLine = true, label = { Text("Weight") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
                Segmented(WeightUnit.entries.map { it to it.label }, u, { u = it })
            }
        },
        confirmButton = {
            Button(onClick = { w.replace(',', '.').toDoubleOrNull()?.let { onSave(it, u) } }) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
