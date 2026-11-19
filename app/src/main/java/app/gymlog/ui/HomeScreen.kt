@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package app.gymlog.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import app.gymlog.data.MuscleGroups
import app.gymlog.data.Splits
import app.gymlog.data.WeightUnit
import app.gymlog.session.SessionController
import app.gymlog.session.SessionService
import app.gymlog.vault.Markdown

@Composable
fun HomeScreen(onSessionStarted: (hasPlan: Boolean) -> Unit, onOpenSession: () -> Unit) {
    val c = SessionController
    val st = c.state
    val ctx = LocalContext.current

    val notifPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    LaunchedEffect(Unit) {
        if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            notifPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    var vaultVersion by remember { mutableIntStateOf(0) }
    val vaultPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            ctx.contentResolver.takePersistableUriPermission(
                uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            )
            c.prefs.vaultUri = uri.toString()
            c.vault.writeAllAsync()
            vaultVersion++
        }
    }

    fun start(split: String, groups: List<String>) {
        c.startSession(split, groups)
        SessionService.start(ctx)
        onSessionStarted(c.state.exercise != null)
    }

    var freestyleOpen by remember { mutableStateOf(false) }
    val suggested = remember(st.version) { c.suggestedSplit() }
    val recent = remember(st.version) {
        c.db.recentSessions(15).map { s -> s to c.db.setsForSession(s.id) }
    }

    LazyColumn(
        Modifier.safeDrawingPadding().padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Spacer(Modifier.height(8.dp))
            Text("GymLog", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
        }

        if (st.session != null) {
            item {
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp)) {
                        Text("Session in progress", style = MaterialTheme.typography.titleMedium)
                        Text("${st.session.split} · ${st.sessionSets.count { !it.warmup }} working sets")
                        Spacer(Modifier.height(8.dp))
                        Button(onClick = onOpenSession, Modifier.fillMaxWidth().height(56.dp)) { Text("Open session", fontSize = 18.sp) }
                    }
                }
            }
        } else {
            item {
                Button(
                    onClick = { start(suggested, Splits.groups[suggested].orEmpty()) },
                    modifier = Modifier.fillMaxWidth().height(88.dp),
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("Start $suggested", fontSize = 24.sp, fontWeight = FontWeight.Bold)
                        Text(Splits.groups[suggested].orEmpty().joinToString(" · "), fontSize = 13.sp)
                    }
                }
            }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    Splits.rotation.filter { it != suggested }.forEach { split ->
                        OutlinedButton(onClick = { start(split, Splits.groups[split].orEmpty()) }, Modifier.weight(1f).height(52.dp)) {
                            Text(split)
                        }
                    }
                    OutlinedButton(onClick = { freestyleOpen = true }, Modifier.weight(1f).height(52.dp)) { Text("Freestyle") }
                }
            }
        }

        item { VaultCard(vaultVersion) { vaultPicker.launch(null) } }
        item { GymCard() }
        item { QuickStartCard() }
        item { SettingsCard() }

        if (recent.isNotEmpty()) {
            item { Text("Recent sessions", style = MaterialTheme.typography.titleMedium) }
            items(recent, key = { it.first.id }) { (s, sets) ->
                val w = sets.filter { !it.warmup }
                val mins = ((s.endedAt ?: s.startedAt) - s.startedAt) / 60000
                Column(Modifier.fillMaxWidth()) {
                    Text("${Markdown.date(s.startedAt)} · ${s.split}", fontWeight = FontWeight.SemiBold)
                    Text(
                        "${w.size} sets · ${sets.map { it.exerciseId }.distinct().size} exercises · $mins min · " +
                            "${w.sumOf { it.volumeKg }.toLong()} kg",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    HorizontalDivider(Modifier.padding(top = 8.dp))
                }
            }
        }
        item { Spacer(Modifier.height(24.dp)) }
    }

    if (freestyleOpen) {
        val chosen = remember { mutableStateOf(setOf<String>()) }
        AlertDialog(
            onDismissRequest = { freestyleOpen = false },
            title = { Text("Freestyle — what are you hitting?") },
            text = {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    MuscleGroups.all.forEach { g ->
                        FilterChip(
                            selected = g in chosen.value,
                            onClick = { chosen.value = if (g in chosen.value) chosen.value - g else chosen.value + g },
                            label = { Text(g) },
                        )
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
private fun VaultCard(version: Int, onPick: () -> Unit) {
    val v = SessionController.vault
    val name = remember(version) { v.folderName() }
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp)) {
            Text("Obsidian vault", style = MaterialTheme.typography.titleMedium)
            if (name == null) {
                Text("Pick the folder of your Obsidian vault (e.g. Documents/GymVault). Every set is written there.")
                Spacer(Modifier.height(8.dp))
                Button(onClick = onPick) { Text("Choose vault folder") }
            } else {
                Text("Writing to: $name")
                v.lastError?.let { Text("Last write failed: $it", color = MaterialTheme.colorScheme.error) }
                TextButton(onClick = onPick) { Text("Change folder") }
            }
        }
    }
}

@Composable
private fun SettingsCard() {
    val p = SessionController.prefs
    var unit by remember { mutableStateOf(p.defaultUnit) }
    var rest by remember { mutableIntStateOf(p.restSec) }
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Defaults", style = MaterialTheme.typography.titleMedium)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("New exercises in", Modifier.weight(1f))
                WeightUnit.entries.forEach { u ->
                    FilterChip(selected = unit == u, onClick = { unit = u; p.defaultUnit = u }, label = { Text(u.label) })
                    Spacer(Modifier.width(6.dp))
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Rest timer", Modifier.weight(1f))
                OutlinedButton(onClick = { p.restSec = rest - 15; rest = p.restSec }) { Text("−15s") }
                Text(" %d:%02d ".format(rest / 60, rest % 60), fontWeight = FontWeight.Bold)
                OutlinedButton(onClick = { p.restSec = rest + 15; rest = p.restSec }) { Text("+15s") }
            }
        }
    }
}
