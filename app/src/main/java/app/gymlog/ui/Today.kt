@file:OptIn(ExperimentalLayoutApi::class)

package app.gymlog.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.gymlog.ai.ChangeClient
import app.gymlog.ai.PlanException
import app.gymlog.ai.WorkoutChange
import app.gymlog.data.Dates
import app.gymlog.data.Recovery
import app.gymlog.data.TrainingData
import app.gymlog.session.SessionController
import app.gymlog.ui.theme.Gym
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * What the next plan works around, on the Plan screen: muscles not recovered (from the data), limits with an end
 * date, and what this gym doesn't have. Each limit and missing machine has an ✕.
 */
@Composable
fun TodayPanel() {
    val c = SessionController
    val g = Gym.colors
    var version by remember { mutableStateOf(0) }
    val dv = c.dataVersion
    val recovery = remember(dv, version) { Recovery.of(TrainingData.load(c.db, c.catalog)).filter { it.status != Recovery.Status.READY } }
    val limits = remember(dv, version) { c.db.limits() }
    val gym = remember(dv, version) { c.currentGym() }
    val missing = remember(dv, version, gym) { gym?.let { c.db.missingAt(it) }.orEmpty() }
    var addLimit by remember { mutableStateOf(false) }

    Panel {
        Text("Today", style = MaterialTheme.typography.titleMedium)
        Label("RECOVERY")
        if (recovery.isEmpty()) Text("Every muscle is recovered.", style = MaterialTheme.typography.bodySmall, color = g.iron2)
        else FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            recovery.sortedByDescending { it.load }.forEach { r ->
                val ready = r.readyAt?.let { " · ${Dates.dowShort(Dates.day(it))} ${app.gymlog.vault.Markdown.time(it)}" } ?: ""
                Chip("${r.muscle.label}: ${r.status.label.lowercase()}$ready", selected = r.status == Recovery.Status.TIRED)
            }
        }

        Label("LIMITS")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            limits.forEach { l ->
                val until = l.untilMs?.let { " · until ${Dates.withDow(it)}" } ?: ""
                Chip("${l.text}$until", trailing = Ico.CLOSE, onClick = { c.db.deleteLimit(l.id); version++ })
            }
            Chip("Add limit", trailing = Ico.PLUS, onClick = { addLimit = true })
        }
        if (c.prefs.injuries != "None") Label("Standing: ${c.prefs.injuries} (Settings)")

        if (gym != null) {
            Label("NOT AT ${gym.uppercase()}")
            if (missing.isEmpty()) Text(
                "Nothing yet. When a machine isn't there, say so in \"Change workout\" and it's remembered.",
                style = MaterialTheme.typography.bodySmall, color = g.iron2,
            )
            else FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                missing.forEach { m ->
                    Chip(c.catalog.byId(m.exerciseId)?.name ?: m.exerciseId, trailing = Ico.CLOSE,
                        onClick = { c.db.clearMissing(m.gym, m.exerciseId); version++ })
                }
            }
        }
    }

    if (addLimit) LimitDialog(onDismiss = { addLimit = false }) { text, days ->
        c.db.insertLimit(text, days?.let { System.currentTimeMillis() + it * 86_400_000L })
        addLimit = false
        version++
    }
}

@Composable
fun LimitDialog(onDismiss: () -> Unit, onSave: (String, Int?) -> Unit) {
    var text by remember { mutableStateOf("") }
    var days by remember { mutableStateOf<Int?>(7) }
    val options = listOf<Pair<Int?, String>>(3 to "3 days", 7 to "1 week", 14 to "2 weeks", null to "Until removed")
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add a limit") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(text, { text = it }, label = { Text("e.g. left knee hurts, no deep squats") })
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    options.forEach { (d, label) -> Chip(label, selected = days == d, onClick = { days = d }) }
                }
            }
        },
        confirmButton = { Button(onClick = { if (text.isNotBlank()) onSave(text.trim(), days) }, enabled = text.isNotBlank()) { Text("Save") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/** The request in flight and its answer. Outside the screen so it survives the dialog closing. */
object ChangeStore {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    var loading by mutableStateOf(false); private set
    var error by mutableStateOf<String?>(null)
    var done by mutableStateOf<WorkoutChange?>(null)

    fun ask(request: String) {
        if (loading || request.isBlank()) return
        val key = SessionController.secure.apiKey()
        if (key == null) { error = "Add your Anthropic API key in Settings → Claude first."; return }
        loading = true; error = null; done = null
        scope.launch {
            try {
                val change = ChangeClient.ask(key, request)
                if (!ChangeClient.apply(change, request)) error = "The workout ended before Claude answered."
                else done = change
            } catch (e: PlanException) {
                error = e.message
            } catch (e: Exception) {
                error = "Something went wrong: ${e.message ?: e.javaClass.simpleName}"
            } finally {
                loading = false
            }
        }
    }
}

/** "Change workout" during a session: say what's wrong, Claude rewrites what's left, one tap to undo. */
@Composable
fun ChangeWorkoutDialog(onDismiss: () -> Unit) {
    val c = SessionController
    val g = Gym.colors
    var text by remember { mutableStateOf("") }
    val done = ChangeStore.done
    AlertDialog(
        onDismissRequest = { if (!ChangeStore.loading) { ChangeStore.done = null; ChangeStore.error = null; onDismiss() } },
        title = { Text(if (done != null) "Workout changed" else "Change workout") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                when {
                    ChangeStore.loading -> Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.5.dp, color = g.plate)
                        Spacer(Modifier.width(12.dp))
                        Text("Asking Claude…", fontWeight = FontWeight.SemiBold)
                    }
                    done != null -> {
                        if (done.note.isNotBlank()) Text(done.note)
                        done.rest.forEach { e ->
                            Text("• ${e.name} · ${e.sets}×${e.repsLow}–${e.repsHigh}", style = MaterialTheme.typography.bodySmall)
                            remember(e) { e.weightWarning() }?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = g.warn) }
                        }
                        if (done.missingHere.isNotEmpty()) Label(
                            "Remembered as not here: " + done.missingHere.joinToString(", ") { c.catalog.byId(it)?.name ?: it },
                        )
                    }
                    else -> {
                        Text("Tell Claude what's wrong. It changes the exercises you haven't started.", style = MaterialTheme.typography.bodySmall, color = g.iron2)
                        OutlinedTextField(text, { text = it }, Modifier.fillMaxWidth(), label = { Text("e.g. no hack squat machine here") })
                    }
                }
                ChangeStore.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            when {
                done != null -> Button(onClick = { ChangeStore.done = null; onDismiss() }) { Text("OK") }
                else -> Button(onClick = { ChangeStore.ask(text) }, enabled = !ChangeStore.loading && text.isNotBlank()) { Text("Change") }
            }
        },
        dismissButton = {
            when {
                done != null && c.canUndoChange -> TextButton(onClick = { c.undoChange(); ChangeStore.done = null; onDismiss() }) { Text("Undo") }
                !ChangeStore.loading -> TextButton(onClick = { ChangeStore.error = null; onDismiss() }) { Text("Cancel") }
                else -> {}
            }
        },
    )
}
