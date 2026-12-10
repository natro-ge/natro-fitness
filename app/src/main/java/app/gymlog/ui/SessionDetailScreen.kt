package app.gymlog.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import app.gymlog.data.Calc
import app.gymlog.data.Dates
import app.gymlog.data.Session
import app.gymlog.data.SetEntry
import app.gymlog.data.Splits
import app.gymlog.data.WeightUnit
import app.gymlog.data.fmt
import app.gymlog.data.fmt1
import app.gymlog.data.rirLabel
import app.gymlog.session.SessionController
import app.gymlog.ui.theme.Gym
import app.gymlog.vault.Markdown

/** One session: details, hide toggle, delete, and every set (tap to edit). Changes rewrite the vault. */
@Composable
fun SessionDetailScreen(nav: Nav, id: Long) {
    val c = SessionController
    val s = remember(c.dataVersion, c.state.version) { c.db.session(id) }
    val sets = remember(c.dataVersion, c.state.version) { c.db.setsForSession(id) }
    var editSet by remember { mutableStateOf<SetEntry?>(null) }
    var editMeta by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    if (s == null) {
        Column(ScreenPad) { ScreenHeader("Session", onBack = { nav.back() }); EmptyNote("This session was deleted.") }
        return
    }
    val live = s.endedAt == null
    LazyColumn(Modifier.fillMaxSize().then(ScreenPad), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item { ScreenHeader("${s.split} · ${Dates.withDow(s.startedAt)}", onBack = { nav.back() }) }
        item {
            val w = sets.filter { !it.warmup }
            Panel {
                Text(
                    "${Markdown.time(s.startedAt)}–${s.endedAt?.let { Markdown.time(it) } ?: "now"} · ${Calc.minutes(s, sets)} min · ${w.size} working sets · " +
                        "${fmt(Calc.r1(w.sumOf { it.volumeKg }))} kg volume" + (s.gym?.let { " · $it" } ?: ""),
                    color = Gym.colors.iron2,
                )
                s.note?.let { Text("Note: $it", style = MaterialTheme.typography.bodySmall) }
                ToggleRow("Count in stats", !s.hidden, { show -> c.setHidden(s.id, !show) },
                    subtitle = if (s.hidden) "Hidden: kept in the vault, left out of charts" else "Shown in Body, Progress and Stats")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SecondaryButton("Edit details", { editMeta = true }, Modifier.weight(1f), icon = Ico.EDIT)
                    if (!live) SecondaryButton("Delete", { confirmDelete = true }, Modifier.weight(1f), icon = Ico.CLOSE)
                }
                if (live) Label("This session is still running.")
            }
        }
        val byEx = sets.groupBy { it.exerciseId }
        byEx.forEach { (exId, ss) ->
            item(exId) {
                Panel {
                    Text(c.catalog.byId(exId)?.name ?: exId, style = MaterialTheme.typography.titleMedium)
                    ss.forEachIndexed { i, st ->
                        RowItem(setLine(st), st.note, onClick = { editSet = st }, divider = i > 0) { Icon(Ico.EDIT, size = 16.dp) }
                    }
                }
            }
        }
        if (sets.isEmpty()) item { EmptyNote("No sets in this session.") }
        item { Spacer(Modifier.height(16.dp)) }
    }

    editSet?.let { st -> SetEditDialog(st, onDismiss = { editSet = null }) }
    if (editMeta) SessionMetaDialog(s, onDismiss = { editMeta = false })
    if (confirmDelete) ConfirmDialog(
        "Delete this session?",
        "${s.split} on ${Dates.withDow(s.startedAt)} with ${sets.size} sets. It's removed from the app and the vault. This can't be undone.",
        "Delete", { c.deleteSession(s.id); nav.back() }, { confirmDelete = false }, danger = true,
    )
}

fun setLine(st: SetEntry): String =
    (if (st.warmup) "Warm-up · " else "Set ${st.setNo} · ") + "${fmt(st.weight)} ${st.unit.label} × ${st.reps}" +
        (st.rir?.let { " · ${rirLabel(it)} left" } ?: "") + (st.e1rmKg?.let { " · est. ${fmt1(it)} kg" } ?: "")

/** Edit or delete one logged set. */
@Composable
fun SetEditDialog(st: SetEntry, onDismiss: () -> Unit) {
    val c = SessionController
    var w by remember { mutableStateOf(fmt(st.weight)) }
    var u by remember { mutableStateOf(st.unit) }
    var reps by remember { mutableStateOf(st.reps.toString()) }
    var rir by remember { mutableStateOf(st.rir) }
    var warm by remember { mutableStateOf(st.warmup) }
    var note by remember { mutableStateOf(st.note.orEmpty()) }
    var confirmDelete by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Edit set · ${c.catalog.byId(st.exerciseId)?.name ?: st.exerciseId}") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Label("${Dates.withDow(st.loggedAt)} ${Markdown.time(st.loggedAt)}")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(w, { w = it }, label = { Text("Weight") }, singleLine = true, modifier = Modifier.weight(1f),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
                    OutlinedTextField(reps, { reps = it }, label = { Text("Reps") }, singleLine = true, modifier = Modifier.weight(1f),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                }
                Segmented(WeightUnit.entries.map { it to it.label }, u, { u = it })
                Label("Reps left in the tank")
                Segmented(listOf<Pair<Int?, String>>(null to "–", 0 to "0", 1 to "1", 2 to "2", 3 to "3+"), rir, { rir = it })
                ToggleRow("Warm-up", warm, { warm = it }, divider = false)
                OutlinedTextField(note, { note = it }, label = { Text("Note") }, singleLine = true)
            }
        },
        confirmButton = {
            Button(onClick = {
                val wv = w.replace(',', '.').toDoubleOrNull() ?: return@Button
                val rv = reps.toIntOrNull() ?: return@Button
                c.editSet(st.copy(weight = wv, unit = u, reps = rv, rir = if (warm) null else rir, warmup = warm, note = note.trim().ifBlank { null }))
                onDismiss()
            }) { Text("Save") }
        },
        dismissButton = {
            Row {
                TextButton(onClick = { confirmDelete = true }) { Text("Delete", color = MaterialTheme.colorScheme.error) }
                TextButton(onClick = onDismiss) { Text("Cancel") }
            }
        },
    )
    if (confirmDelete) ConfirmDialog("Delete this set?", "${fmt(st.weight)} ${st.unit.label} × ${st.reps}. The vault is rewritten without it.", "Delete",
        { c.deleteSet(st.id); onDismiss() }, { confirmDelete = false }, danger = true)
}

@Composable
private fun SessionMetaDialog(s: Session, onDismiss: () -> Unit) {
    val c = SessionController
    var split by remember { mutableStateOf(s.split) }
    var gym by remember { mutableStateOf(s.gym.orEmpty()) }
    var note by remember { mutableStateOf(s.note.orEmpty()) }
    var minutes by remember { mutableStateOf(s.endedAt?.let { ((it - s.startedAt) / 60000).toString() } ?: "") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Session details") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Label("Day")
                FlowChips { (Splits.rotation + Splits.FREESTYLE).forEach { sp -> Chip(sp, selected = sp == split, onClick = { split = sp }) } }
                OutlinedTextField(gym, { gym = it }, label = { Text("Gym") }, singleLine = true)
                if (s.endedAt != null) OutlinedTextField(minutes, { minutes = it }, label = { Text("Duration, minutes") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                OutlinedTextField(note, { note = it }, label = { Text("Note") })
            }
        },
        confirmButton = {
            Button(onClick = {
                val end = if (s.endedAt == null) null else minutes.toLongOrNull()?.let { s.startedAt + it * 60000 } ?: s.endedAt
                c.updateSessionMeta(s.copy(split = split, gym = gym.trim().ifBlank { null }, note = note.trim().ifBlank { null }, endedAt = end))
                onDismiss()
            }) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/** The sets behind a number (from Stats, Body or Progress), grouped by session. Tap to edit. */
@Composable
fun SetsScreen(nav: Nav, title: String, ids: List<Long>) {
    val c = SessionController
    val idSet = remember(ids) { ids.toHashSet() }
    val sets = remember(c.dataVersion, ids) { c.db.allSets().filter { it.id in idSet } }
    val sessions = remember(c.dataVersion) { c.db.allSessions().associateBy { it.id } }
    var edit by remember { mutableStateOf<SetEntry?>(null) }
    LazyColumn(Modifier.fillMaxSize().then(ScreenPad), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item { ScreenHeader(title, onBack = { nav.back() }) }
        item { Label("${sets.size} sets · tap a set to edit, a day to open the session") }
        if (sets.isEmpty()) item { EmptyNote("No sets.") }
        items(sets.groupBy { it.sessionId }.toList().sortedByDescending { it.second.first().loggedAt }, key = { it.first }) { (sid, ss) ->
            val s = sessions[sid]
            Panel {
                RowItem(
                    "${s?.split ?: "Session"} · ${Dates.withDow(ss.first().loggedAt)}", null,
                    onClick = { nav.go(Route.SessionDetail(sid)) }, divider = false,
                ) { Icon(Ico.RIGHT, size = 16.dp) }
                ss.forEach { st ->
                    RowItem(c.catalog.byId(st.exerciseId)?.name ?: st.exerciseId, setLine(st), onClick = { edit = st }) {
                        Text(if (st.rir == 0) "failure" else "", style = MaterialTheme.typography.labelSmall, color = Gym.colors.dust, fontWeight = FontWeight.Medium)
                    }
                }
            }
        }
        item { Spacer(Modifier.height(16.dp)) }
    }
    edit?.let { SetEditDialog(it, onDismiss = { edit = null }) }
}
