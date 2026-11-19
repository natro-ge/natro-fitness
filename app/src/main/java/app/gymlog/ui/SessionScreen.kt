@file:OptIn(ExperimentalMaterial3Api::class)

package app.gymlog.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.gymlog.data.WeightUnit
import app.gymlog.data.fmt
import app.gymlog.data.rirLabel
import app.gymlog.session.SessionController
import app.gymlog.session.UiState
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

@Composable
fun SessionScreen(onPick: (swap: Boolean) -> Unit, onFinished: () -> Unit) {
    val c = SessionController
    val st = c.state
    val s = st.session ?: return
    val now = rememberNow()
    var confirmFinish by remember { mutableStateOf(false) }

    LazyColumn(
        Modifier.safeDrawingPadding().padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 8.dp)) {
                Column(Modifier.weight(1f)) {
                    Text(s.split, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                    Text("${mmss((now - s.startedAt) / 1000)} · ${st.sessionSets.count { !it.warmup }} working sets")
                }
                OutlinedButton(onClick = { confirmFinish = true }) { Text("Finish") }
            }
        }

        if (st.exercise == null) {
            item {
                Button(onClick = { onPick(false) }, Modifier.fillMaxWidth().height(80.dp)) {
                    Text("Pick first exercise", fontSize = 20.sp)
                }
            }
        } else {
            item { ExerciseCard(st, now, onSwap = { onPick(true) }) }
        }

        if (s.queue.isNotEmpty()) {
            item { Text("Today's plan", style = MaterialTheme.typography.titleMedium) }
            itemsIndexed(s.queue) { i, id ->
                val ex = c.catalog.byId(id)
                val done = st.sessionSets.count { it.exerciseId == id && !it.warmup }
                val current = i == s.currentIndex
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (current) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surface)
                        .clickable { c.moveTo(i) }
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(if (done > 0) "✓" else "${i + 1}", Modifier.width(28.dp), fontWeight = FontWeight.Bold)
                    Text(ex?.name ?: id, Modifier.weight(1f))
                    if (done > 0) Text("$done sets", style = MaterialTheme.typography.bodySmall)
                    else TextButton(onClick = { c.removeFromQueue(i) }) { Text("✕") }
                }
            }
        }
        item {
            OutlinedButton(onClick = { onPick(false) }, Modifier.fillMaxWidth().height(52.dp)) { Text("+ Add exercise") }
            Spacer(Modifier.height(24.dp))
        }
    }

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

@Composable
private fun ExerciseCard(st: UiState, now: Long, onSwap: () -> Unit) {
    val c = SessionController
    val ex = st.exercise ?: return
    val d = st.draft ?: return
    var typing by remember { mutableStateOf(false) }

    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (st.image != null) {
                    Image(
                        st.image.asImageBitmap(), contentDescription = ex.name,
                        modifier = Modifier.size(96.dp).clip(RoundedCornerShape(12.dp)),
                        contentScale = ContentScale.Crop,
                    )
                    Spacer(Modifier.width(12.dp))
                }
                Column(Modifier.weight(1f)) {
                    Text(ex.name, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    val setNo = st.workingDone + 1
                    Text(
                        when {
                            d.warmup -> "Warm-up"
                            setNo > st.targetSets -> "Set $setNo (extra)"
                            else -> "Set $setNo of ${st.targetSets}"
                        },
                        style = MaterialTheme.typography.titleMedium,
                    )
                    val last = st.lastTime.filter { !it.warmup }
                    Text(
                        if (last.isEmpty()) "First time — set your starting weight"
                        else "Last time: " + last.joinToString(", ") { "${fmt(it.weight)}×${it.reps}" },
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }

            st.banner?.let { Text(it, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold) }

            st.restEndsAt?.let { end ->
                val left = (end - now) / 1000
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        if (left > 0) "⏱ Rest ${mmss(left)}" else "⏱ Go!",
                        style = MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f),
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
                if (!d.warmup) Text("Tap reps left in the tank to log:", style = MaterialTheme.typography.bodySmall)
            }

            if (d.warmup) {
                Button(onClick = { c.logSet(null) }, Modifier.fillMaxWidth().height(64.dp)) { Text("✓ Log warm-up", fontSize = 20.sp) }
            } else {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(3, 2, 1, 0).forEach { rir ->
                        Button(
                            onClick = { c.logSet(rir) },
                            modifier = Modifier.weight(1f).height(68.dp),
                            colors = if (rir == 0) ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                            else ButtonDefaults.buttonColors(),
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text(rirLabel(rir), fontSize = 22.sp, fontWeight = FontWeight.Bold)
                                Text(if (rir == 0) "failure" else "left", fontSize = 10.sp)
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

            if (st.setsThisExercise.isNotEmpty()) {
                Text("Logged", style = MaterialTheme.typography.labelLarge)
                st.setsThisExercise.forEach { set ->
                    Text(
                        (if (set.warmup) "W  " else "${set.setNo}.  ") + set.short() + (set.note?.let { "  📝 $it" } ?: ""),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
        }
    }

    if (typing) TypeDialog(d.weight, d.unit, d.reps, onDismiss = { typing = false }) { w, u, r ->
        c.setDraft(w, u, r)
        typing = false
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
    Row(verticalAlignment = Alignment.CenterVertically) {
        FilledTonalButton(onClick = onMinus, Modifier.size(64.dp), shape = RoundedCornerShape(16.dp)) { Text("−", fontSize = 28.sp) }
        Row(
            Modifier.weight(1f).clickable(onClick = onValueClick),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.Bottom,
        ) {
            Text(value, fontSize = 36.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.width(6.dp))
            val suffixMod = if (onSuffixClick != null) Modifier.clickable(onClick = onSuffixClick) else Modifier
            Text(
                if (onSuffixClick != null) "$suffix ⇄" else suffix,
                fontSize = 18.sp,
                modifier = suffixMod.padding(bottom = 6.dp),
                color = if (onSuffixClick != null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
            )
        }
        FilledTonalButton(onClick = onPlus, Modifier.size(64.dp), shape = RoundedCornerShape(16.dp)) { Text("+", fontSize = 28.sp) }
    }
}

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
