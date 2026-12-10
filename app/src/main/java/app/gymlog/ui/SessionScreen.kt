@file:OptIn(ExperimentalMaterial3Api::class)

package app.gymlog.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.gymlog.data.Exercise
import app.gymlog.data.SetEntry
import app.gymlog.data.WeightUnit
import app.gymlog.data.fmt
import app.gymlog.data.rirLabel
import app.gymlog.session.PlanTarget
import app.gymlog.session.SessionController
import app.gymlog.session.UiState
import app.gymlog.ui.theme.Gym
import app.gymlog.ui.theme.NumberStyle
import kotlinx.coroutines.delay

@Composable
private fun rememberNow(): Long {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(500)
            now = System.currentTimeMillis()
        }
    }
    return now
}

private fun mmss(sec: Long) = "%d:%02d".format(sec / 60, sec % 60)

/** Quiet tinted border: marks something as an AI suggestion without shouting. */
private fun Modifier.targetBorder(color: Color, radius: Dp = 12.dp, width: Dp = 1.dp): Modifier =
    border(width, color.copy(alpha = 0.35f), RoundedCornerShape(radius))

private fun PlanTarget.short(): String = "${fmt(weight)} ${unit.label} × ${repsLabel()}"

/**
 * Active workout, top to bottom:
 * 1. logger card (weight, reps, warm-up, RIR buttons — logs a set)
 * 2. sideways row of exercise preview cards (tap = make current)
 * 3. info card for the current exercise
 * 4. its logged sets, each tappable to edit, plus quiet rows for sets still to do.
 */
@Composable
fun SessionScreen(onPick: (swap: Boolean) -> Unit, onFinished: () -> Unit) {
    val c = SessionController
    val st = c.state
    val s = st.session ?: return
    val now = rememberNow()
    var confirmFinish by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<SetEntry?>(null) }
    var changing by remember { mutableStateOf(false) }

    LazyColumn(
        Modifier.fillMaxSize().background(Gym.colors.chalk),
        contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(s.split, style = MaterialTheme.typography.headlineSmall, color = Gym.colors.iron)
                    Label(
                        "${mmss((now - s.startedAt) / 1000)} · ${st.sessionSets.count { !it.warmup }} working sets" +
                            if (st.targets.isNotEmpty()) " · AI plan" else "",
                    )
                }
                if (s.queue.isNotEmpty() && c.secure.hasApiKey) IconButton(Ico.SPARK, "Change workout", { changing = true })
                OutlinedButton(
                    onClick = { confirmFinish = true },
                    border = BorderStroke(1.dp, Gym.colors.line),
                    shape = RoundedCornerShape(12.dp),
                ) { Text("Finish", color = Gym.colors.iron) }
            }
        }

        // 1. Logger
        item {
            if (st.exercise == null) {
                PrimaryButton("Pick first exercise", { onPick(false) }, height = 72.dp)
            } else {
                LoggerCard(st, now, onSwap = { onPick(true) })
            }
        }

        // 2. Exercise previews
        if (s.queue.isNotEmpty()) {
            item { PreviewRow(st, onAdd = { onPick(false) }) }
        }

        // 3. Exercise info
        st.exercise?.let { ex -> item { InfoCard(st, ex) } }

        // 4. Sets
        if (st.exercise != null) {
            val logged = st.setsThisExercise
            if (logged.isNotEmpty() || st.targetSets > 0) {
                item { Label("SETS", Modifier.padding(start = 4.dp, top = 2.dp)) }
            }
            itemsIndexed(logged, key = { _, e -> e.id }) { _, set ->
                LoggedSetRow(set, st.planTarget, onClick = { editing = set })
            }
            val pending = (st.targetSets - st.workingDone).coerceAtLeast(0)
            if (pending > 0) {
                val lastWorking = st.lastTime.filter { !it.warmup }
                items(pending) { k ->
                    val n = st.workingDone + k + 1
                    PendingSetRow(n, st.planTarget, lastWorking.getOrNull(n - 1))
                }
            }
        } else if (s.queue.isEmpty()) {
            item { EmptyNote("No exercises yet. Pick one to start logging.") }
        }
    }

    editing?.let { set -> SetEditDialog(set, onDismiss = { editing = null }) }
    if (changing || ChangeStore.loading) ChangeWorkoutDialog(onDismiss = { changing = false })

    if (confirmFinish) {
        val sets = st.sessionSets.size
        AlertDialog(
            onDismissRequest = { confirmFinish = false },
            title = { Text("Finish session?") },
            text = { Text(if (sets == 0) "Nothing logged — the session will be discarded." else "$sets sets will be saved to your vault.") },
            confirmButton = { Button(onClick = { confirmFinish = false; c.finish(); onFinished() }) { Text("Finish") } },
            dismissButton = { TextButton(onClick = { confirmFinish = false }) { Text("Keep going") } },
        )
    }
}

// ---------------------------------------------------------------------------------------- 1. logger

@Composable
private fun LoggerCard(st: UiState, now: Long, onSwap: () -> Unit) {
    val c = SessionController
    val g = Gym.colors
    val ex = st.exercise ?: return
    val d = st.draft ?: return
    val pt = st.planTarget
    var typing by remember { mutableStateOf(false) }

    Panel(padding = 12.dp) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(ex.name, style = MaterialTheme.typography.titleMedium, color = g.iron, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val setNo = st.workingDone + 1
                Label(
                    when {
                        d.warmup -> "Warm-up"
                        setNo > st.targetSets -> "Set $setNo (extra)"
                        else -> "Set $setNo of ${st.targetSets}"
                    },
                )
            }
            if (pt != null) TargetChip(pt)
        }

        st.banner?.let { Text(it, color = g.plate, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodyMedium) }

        st.restEndsAt?.let { end ->
            val left = (end - now) / 1000
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    if (left > 0) "⏱ Rest ${mmss(left)}" else "⏱ Go!",
                    style = NumberStyle.copy(fontSize = 24.sp), color = g.iron, modifier = Modifier.weight(1f),
                )
                TextButton(onClick = { c.addRest(30) }) { Text("+30s") }
                TextButton(onClick = { c.skipRest() }) { Text("Skip") }
            }
        }

        Stepper(
            value = if (ex.isBodyweight && d.weight == 0.0) "BW" else fmt(d.weight),
            suffix = d.unit.label,
            onMinus = { c.adjustWeight(-1) },
            onPlus = { c.adjustWeight(1) },
            onValueClick = { typing = true },
            onSuffixClick = { c.toggleUnit() },
        )
        Stepper(
            value = d.reps.toString(),
            suffix = "reps",
            onMinus = { c.adjustReps(-1) },
            onPlus = { c.adjustReps(1) },
            onValueClick = { typing = true },
            onSuffixClick = null,
        )

        Row(verticalAlignment = Alignment.CenterVertically) {
            FilterChip(selected = d.warmup, onClick = { c.toggleWarmup() }, label = { Text("Warm-up") })
            Spacer(Modifier.width(8.dp))
            if (!d.warmup) Label(if (pt != null && pt.rirValues.isNotEmpty()) "Reps left · ringed = target" else "Tap reps left in the tank to log")
        }

        if (d.warmup) {
            Button(
                onClick = { c.logSet(null) }, Modifier.fillMaxWidth().height(56.dp),
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(containerColor = g.plate, contentColor = g.onPlate),
            ) { Text("✓ Log warm-up", fontSize = 18.sp) }
        } else {
            val targetRir = pt?.rirValues.orEmpty()
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(3, 2, 1, 0).forEach { rir ->
                    val isTarget = rir in targetRir
                    val shape = RoundedCornerShape(14.dp)
                    Button(
                        onClick = { c.logSet(rir) },
                        modifier = Modifier
                            .weight(1f)
                            .height(60.dp)
                            .then(if (isTarget) Modifier.border(1.5.dp, g.plate.copy(alpha = 0.45f), shape).padding(2.dp) else Modifier),
                        shape = shape,
                        contentPadding = PaddingValues(0.dp),
                        colors = if (rir == 0) ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                        else ButtonDefaults.buttonColors(containerColor = g.plate, contentColor = g.onPlate),
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(rirLabel(rir), style = NumberStyle.copy(fontSize = 22.sp))
                            Text(if (isTarget) "target" else if (rir == 0) "failure" else "left", fontSize = 10.sp)
                        }
                    }
                }
            }
        }

        Row {
            TextButton(onClick = { c.prev() }, Modifier.weight(1f)) { Text("◀ Prev") }
            TextButton(onClick = { c.undo() }, Modifier.weight(1f)) { Text("↶ Undo") }
            TextButton(onClick = onSwap, Modifier.weight(1f)) { Text("⇄ Swap") }
            TextButton(onClick = { c.next() }, Modifier.weight(1f)) { Text("Next ▶") }
        }
    }

    if (typing) TypeDialog(d.weight, d.unit, d.reps, onDismiss = { typing = false }) { w, u, r ->
        c.setDraft(w, u, r)
        typing = false
    }
}

/** The AI plan's ask for this exercise, with a faint tinted border so it reads as a suggestion. */
@Composable
private fun TargetChip(pt: PlanTarget, modifier: Modifier = Modifier) {
    val g = Gym.colors
    Column(
        modifier
            .targetBorder(g.plate, radius = 10.dp)
            .padding(horizontal = 10.dp, vertical = 5.dp),
        horizontalAlignment = Alignment.End,
    ) {
        Text("AI TARGET", style = MaterialTheme.typography.labelSmall, color = g.dust, fontWeight = FontWeight.SemiBold)
        Text(pt.short(), style = NumberStyle.copy(fontSize = 16.sp), color = g.iron)
        if (pt.rir.isNotBlank()) Text("RIR ${pt.rir}", style = MaterialTheme.typography.labelSmall, color = g.iron2)
    }
}

@Composable
private fun Stepper(
    value: String,
    suffix: String,
    onMinus: () -> Unit,
    onPlus: () -> Unit,
    onValueClick: () -> Unit,
    onSuffixClick: (() -> Unit)?,
) {
    val g = Gym.colors
    Row(verticalAlignment = Alignment.CenterVertically) {
        FilledTonalButton(onClick = onMinus, Modifier.size(56.dp), shape = RoundedCornerShape(14.dp), contentPadding = PaddingValues(0.dp)) {
            Text("−", fontSize = 26.sp)
        }
        Column(
            Modifier
                .weight(1f)
                .padding(horizontal = 8.dp)
                .clip(RoundedCornerShape(12.dp))
                .clickable(onClick = onValueClick)
                .padding(vertical = 2.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Row(verticalAlignment = Alignment.Bottom) {
                Text(value, style = NumberStyle.copy(fontSize = 40.sp, lineHeight = 42.sp), color = g.iron)
                Spacer(Modifier.width(6.dp))
                val suffixMod = if (onSuffixClick != null) Modifier.clickable(onClick = onSuffixClick) else Modifier
                Text(
                    if (onSuffixClick != null) "$suffix ⇄" else suffix,
                    fontSize = 16.sp,
                    modifier = suffixMod.padding(bottom = 6.dp),
                    color = if (onSuffixClick != null) g.plate else g.iron2,
                )
            }
        }
        FilledTonalButton(onClick = onPlus, Modifier.size(56.dp), shape = RoundedCornerShape(14.dp), contentPadding = PaddingValues(0.dp)) {
            Text("+", fontSize = 26.sp)
        }
    }
}

// ---------------------------------------------------------------------------------------- 2. previews

@Composable
private fun PreviewRow(st: UiState, onAdd: () -> Unit) {
    val c = SessionController
    val s = st.session ?: return
    val listState = rememberLazyListState()
    LaunchedEffect(s.currentIndex) {
        if (s.currentIndex in s.queue.indices) listState.animateScrollToItem((s.currentIndex - 1).coerceAtLeast(0))
    }
    LazyRow(state = listState, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        itemsIndexed(s.queue) { i, id ->
            val ex = c.catalog.byId(id)
            val done = st.sessionSets.count { it.exerciseId == id && !it.warmup }
            val pt = st.targets[id]
            PreviewCard(
                index = i,
                ex = ex,
                name = ex?.name ?: id,
                done = done,
                planned = pt?.sets,
                target = pt,
                current = i == s.currentIndex,
                onClick = { c.moveTo(i) },
            )
        }
        item {
            val g = Gym.colors
            val shape = RoundedCornerShape(14.dp)
            Box(
                Modifier
                    .size(width = 72.dp, height = 112.dp)
                    .clip(shape)
                    .border(1.dp, g.line, shape)
                    .clickable(onClick = onAdd),
                contentAlignment = Alignment.Center,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("+", style = NumberStyle.copy(fontSize = 28.sp), color = g.plate)
                    Label("Add")
                }
            }
        }
    }
}

@Composable
private fun PreviewCard(
    index: Int,
    ex: Exercise?,
    name: String,
    done: Int,
    planned: Int?,
    target: PlanTarget?,
    current: Boolean,
    onClick: () -> Unit,
) {
    val g = Gym.colors
    val shape = RoundedCornerShape(14.dp)
    val img = ex?.let { SessionController.images.bitmap(it) }
    Column(
        Modifier
            .size(width = 128.dp, height = 112.dp)
            .clip(shape)
            .background(if (current) g.plateWash else g.surface)
            .border(if (current) 2.dp else 1.dp, if (current) g.plate else g.line, shape)
            .clickable(onClick = onClick)
            .padding(8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (img != null) {
                Image(
                    img.asImageBitmap(), contentDescription = null,
                    modifier = Modifier.size(28.dp).clip(RoundedCornerShape(6.dp)),
                    contentScale = ContentScale.Crop,
                )
                Spacer(Modifier.width(6.dp))
            }
            val finished = planned != null && done >= planned
            Text(
                if (finished) "✓" else "${index + 1}",
                style = NumberStyle.copy(fontSize = 16.sp),
                color = if (finished) g.good else g.iron2,
                modifier = Modifier.weight(1f),
            )
            if (done > 0 || planned != null) {
                Label(if (planned != null) "$done/$planned" else "$done", color = if (done > 0) g.iron else g.dust)
            }
        }
        Text(
            name, style = MaterialTheme.typography.labelLarge, color = g.iron,
            maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
        )
        if (target != null) {
            Text(
                target.short(),
                style = MaterialTheme.typography.labelSmall, color = g.iron2, maxLines = 1,
                modifier = Modifier.targetBorder(g.plate, radius = 6.dp, width = 1.dp).padding(horizontal = 5.dp, vertical = 1.dp),
            )
        }
    }
}

// ---------------------------------------------------------------------------------------- 3. info

@Composable
private fun InfoCard(st: UiState, ex: Exercise) {
    val c = SessionController
    val g = Gym.colors
    val s = st.session ?: return
    val pt = st.planTarget
    Panel(padding = 12.dp) {
        Row {
            val img = st.image
            if (img != null) {
                Image(
                    img.asImageBitmap(), contentDescription = ex.name,
                    modifier = Modifier.size(104.dp).clip(RoundedCornerShape(12.dp)),
                    contentScale = ContentScale.Crop,
                )
                Spacer(Modifier.width(12.dp))
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(ex.name, style = MaterialTheme.typography.titleMedium, color = g.iron)
                if (ex.primaryMuscles.isNotEmpty()) {
                    Text("Targets " + ex.primaryMuscles.joinToString(", "), style = MaterialTheme.typography.bodySmall, color = g.iron2)
                }
                if (ex.secondaryMuscles.isNotEmpty()) {
                    Text("Helpers " + ex.secondaryMuscles.joinToString(", "), style = MaterialTheme.typography.bodySmall, color = g.dust)
                }
                Label(listOfNotNull(ex.equipment, ex.category.takeIf { it.isNotBlank() }).joinToString(" · "))
                val last = st.lastTime.filter { !it.warmup }
                Text(
                    if (last.isEmpty()) "First time — set your starting weight"
                    else "Last time: " + last.joinToString(", ") { "${fmt(it.weight)}×${it.reps}" + (it.rir?.let { r -> "@${rirLabel(r)}" } ?: "") },
                    style = MaterialTheme.typography.bodySmall, color = g.iron2,
                )
            }
        }
        if (pt != null && (pt.cue.isNotBlank() || pt.reason.isNotBlank())) {
            Column(
                Modifier.fillMaxWidth().targetBorder(g.plate, radius = 10.dp).padding(horizontal = 10.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text("AI COACH", style = MaterialTheme.typography.labelSmall, color = g.dust, fontWeight = FontWeight.SemiBold)
                if (pt.cue.isNotBlank()) Text(pt.cue, style = MaterialTheme.typography.bodySmall, color = g.iron)
                if (pt.reason.isNotBlank()) Text(pt.reason, style = MaterialTheme.typography.bodySmall, color = g.dust)
            }
        }
        if (st.setsThisExercise.isEmpty() && s.queue.size > 1) {
            TextButton(onClick = { c.removeFromQueue(s.currentIndex) }) { Text("Remove from today", color = g.dust) }
        }
    }
}

// ---------------------------------------------------------------------------------------- 4. sets

@Composable
private fun LoggedSetRow(set: SetEntry, pt: PlanTarget?, onClick: () -> Unit) {
    val g = Gym.colors
    val shape = RoundedCornerShape(12.dp)
    Row(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(g.surface)
            .border(1.dp, g.line, shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            if (set.warmup) "W" else "${set.setNo}",
            style = NumberStyle.copy(fontSize = 18.sp), color = if (set.warmup) g.dust else g.iron2,
            modifier = Modifier.width(32.dp),
        )
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.Bottom) {
                Text("${fmt(set.weight)} ${set.unit.label} × ${set.reps}", style = NumberStyle.copy(fontSize = 20.sp), color = g.iron)
                set.rir?.let {
                    Spacer(Modifier.width(8.dp))
                    Text("RIR ${rirLabel(it)}", style = MaterialTheme.typography.bodySmall, color = g.iron2, modifier = Modifier.padding(bottom = 2.dp))
                }
            }
            set.note?.let { Text("📝 $it", style = MaterialTheme.typography.bodySmall, color = g.dust) }
        }
        if (pt != null && !set.warmup) {
            val hit = set.unit == pt.unit && set.weight >= pt.weight && set.reps >= pt.repsLow
            Text(
                if (hit) "on target" else "below target",
                style = MaterialTheme.typography.labelSmall, color = if (hit) g.good else g.dust,
            )
            Spacer(Modifier.width(8.dp))
        }
        Text("Edit", style = MaterialTheme.typography.labelMedium, color = g.plate)
    }
}

/** A set still to do: faint, with the plan's target (or last time's numbers) as ghost text. */
@Composable
private fun PendingSetRow(n: Int, pt: PlanTarget?, lastTime: SetEntry?) {
    val g = Gym.colors
    Row(
        Modifier
            .fillMaxWidth()
            .border(1.dp, g.line, RoundedCornerShape(12.dp))
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("$n", style = NumberStyle.copy(fontSize = 18.sp), color = g.dust, modifier = Modifier.width(32.dp))
        Text(
            when {
                pt != null -> pt.short() + (if (pt.rir.isNotBlank()) " · RIR ${pt.rir}" else "")
                lastTime != null -> "last time ${fmt(lastTime.weight)} ${lastTime.unit.label} × ${lastTime.reps}"
                else -> "to do"
            },
            style = MaterialTheme.typography.bodyMedium, color = g.dust, modifier = Modifier.weight(1f),
        )
        if (pt != null) Text("target", style = MaterialTheme.typography.labelSmall, color = g.dust)
    }
}

// ---------------------------------------------------------------------------------------- dialogs

@Composable
private fun TypeDialog(
    weight: Double,
    unit: WeightUnit,
    reps: Int,
    onDismiss: () -> Unit,
    onSave: (Double?, WeightUnit, Int?) -> Unit,
) {
    var w by remember { mutableStateOf(fmt(weight)) }
    var r by remember { mutableStateOf(reps.toString()) }
    var u by remember { mutableStateOf(unit) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Enter weight & reps") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    w, { w = it }, label = { Text("Weight") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                )
                Row {
                    WeightUnit.entries.forEach { x ->
                        FilterChip(selected = u == x, onClick = { u = x }, label = { Text(x.label) })
                        Spacer(Modifier.width(8.dp))
                    }
                }
                OutlinedTextField(
                    r, { r = it }, label = { Text("Reps") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                )
            }
        },
        confirmButton = {
            Button(onClick = { onSave(w.replace(',', '.').toDoubleOrNull(), u, r.toIntOrNull()) }) { Text("Set") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
