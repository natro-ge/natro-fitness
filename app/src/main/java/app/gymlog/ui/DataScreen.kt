package app.gymlog.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.gymlog.data.Calc
import app.gymlog.data.DayTemplates
import app.gymlog.data.Dates
import app.gymlog.data.Muscle
import app.gymlog.data.MuscleCredit
import app.gymlog.data.Target
import app.gymlog.data.fmt
import app.gymlog.session.SessionController
import app.gymlog.ui.theme.Gym

object DataState {
    var tab by mutableStateOf("mapping")
}

@Composable
fun DataScreen(nav: Nav) {
    val c = SessionController
    var version by remember { mutableIntStateOf(0) }
    LazyColumn(Modifier.fillMaxSize().then(ScreenPad), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item { ScreenHeader("Your data", onBack = { nav.back() }) }
        item { Segmented(listOf("mapping" to "Muscle mapping", "targets" to "Targets", "hidden" to "Sessions"), DataState.tab, { DataState.tab = it }) }
        when (DataState.tab) {
            "mapping" -> {
                item { Label("Main muscle counts 1 set, helpers 0.5. Tap an exercise to change it.") }
                val overridden = c.db.overriddenExercises()
                val overrides = c.db.muscleOverrides()
                val ids = (c.db.usageCounts().keys + DayTemplates.days.values.flatten().map { it.exerciseId })
                    .distinct().filter { c.catalog.byId(it) != null }.sortedBy { c.catalog.byId(it)!!.name }
                items(ids, key = { "$it-$version" }) { id ->
                    val ex = c.catalog.byId(id)!!
                    val credit = overrides[id] ?: MuscleCredit.defaults(ex)
                    var open by remember { mutableStateOf(false) }
                    RowItem(
                        ex.name + if (id in overridden) " · edited" else "",
                        credit.entries.sortedByDescending { it.value }.joinToString(" · ") { "${it.key.label} ${fmt(it.value)}" }.ifBlank { "Not counted for any muscle" },
                        onClick = { open = true },
                    ) { Icon(Ico.EDIT, size = 16.dp) }
                    if (open) MappingDialog(ex.name, credit, id in overridden, onDismiss = { open = false }) { newCredit ->
                        c.db.setMuscleOverride(id, newCredit)
                        version++
                        c.dataChanged()
                    }
                }
            }
            "targets" -> {
                item { Label("Weekly hard sets per muscle. The band shows on Body and Stats.") }
                val targets = c.db.targets()
                items(Muscle.entries, key = { "${it.key}-$version" }) { m ->
                    val t = targets[m]!!
                    TargetRow(m, t, isDefault = t.low == m.defaultLow && t.high == m.defaultHigh) { nt ->
                        c.db.setTarget(m, nt)
                        version++
                        c.dataChanged()
                    }
                }
            }
            else -> {
                item { Label("Hidden sessions stay in the vault but don't count in Body, Progress or Stats.") }
                val sessions = c.db.allSessions().filter { it.endedAt != null }.reversed()
                val sets = c.db.allSets().groupBy { it.sessionId }
                items(sessions, key = { "${it.id}-$version" }) { s ->
                    val ss = sets[s.id].orEmpty()
                    RowItem(
                        "${s.split} · ${Dates.withDow(s.startedAt)}",
                        "${ss.count { !it.warmup }} sets · ${Calc.minutes(s, ss)} min" + (s.gym?.let { " · $it" } ?: ""),
                        onClick = { nav.go(Route.SessionDetail(s.id)) },
                    ) {
                        Text(if (s.hidden) "Hidden" else "Shown", style = MaterialTheme.typography.labelMedium, color = Gym.colors.dust)
                        Spacer(Modifier.width(8.dp))
                        Switch(checked = !s.hidden, onCheckedChange = { show -> c.setHidden(s.id, !show); version++ })
                    }
                }
            }
        }
        item { Spacer(Modifier.height(16.dp)) }
    }
}

@Composable
private fun MappingDialog(name: String, current: Map<Muscle, Double>, edited: Boolean, onDismiss: () -> Unit, onSave: (Map<Muscle, Double>?) -> Unit) {
    var credit by remember { mutableStateOf(current) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(name) },
        text = {
            Column(Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState())) {
                Muscle.entries.forEach { m ->
                    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(m.label, Modifier.weight(1f))
                        Segmented(listOf(0.0 to "–", 0.5 to "0.5", 1.0 to "1"), credit[m] ?: 0.0, { v ->
                            credit = if (v == 0.0) credit - m else credit + (m to v)
                        }, Modifier.width(150.dp), height = 36.dp)
                    }
                }
            }
        },
        confirmButton = { Button(onClick = { onSave(credit); onDismiss() }) { Text("Save") } },
        dismissButton = {
            Row {
                if (edited) TextButton(onClick = { onSave(null); onDismiss() }) { Text("Reset to default") }
                TextButton(onClick = onDismiss) { Text("Cancel") }
            }
        },
    )
}

@Composable
private fun TargetRow(m: Muscle, t: Target, isDefault: Boolean, onChange: (Target?) -> Unit) {
    RowItem(m.label, "${fmt(t.low)}–${fmt(t.high)} hard sets / week" + if (isDefault) "" else " · default ${fmt(m.defaultLow)}–${fmt(m.defaultHigh)}") {
        Column(horizontalAlignment = Alignment.End) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Label("low ")
                SmallStep("−") { if (t.low > 0) onChange(Target(t.low - 1, t.high)) }
                SmallStep("+") { if (t.low + 1 <= t.high) onChange(Target(t.low + 1, t.high)) }
                Label("  high ")
                SmallStep("−") { if (t.high - 1 >= t.low) onChange(Target(t.low, t.high - 1)) }
                SmallStep("+") { onChange(Target(t.low, t.high + 1)) }
            }
            if (!isDefault) TextButton(onClick = { onChange(null) }) { Text("Reset") }
        }
    }
}

@Composable
private fun SmallStep(text: String, onClick: () -> Unit) {
    OutlinedButton(onClick = onClick, modifier = Modifier.width(44.dp).height(40.dp), contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp)) {
        Text(text, fontWeight = FontWeight.Bold)
    }
}
