@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package app.gymlog.ui

import androidx.compose.foundation.clickable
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
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import app.gymlog.data.MuscleGroups
import app.gymlog.session.SessionController

@Composable
fun PickerScreen(
    swap: Boolean,
    onDone: () -> Unit,
    title: String? = null,
    groups: List<String>? = null,
    /** When set, the chosen id goes here instead of the live session (e.g. swapping in a plan). */
    onChoose: ((String) -> Unit)? = null,
) {
    val c = SessionController
    val st = c.state
    val groups = groups ?: st.session?.muscleGroups.orEmpty()
    var query by remember { mutableStateOf("") }
    var onlyGroups by remember { mutableStateOf(groups.isNotEmpty()) }
    var customOpen by remember { mutableStateOf(false) }
    var customVersion by remember { mutableIntStateOf(0) }

    val usage = remember { c.db.usageCounts() }
    val pool = remember(onlyGroups, customVersion) {
        if (onlyGroups) c.catalog.forGroups(groups, usage) else c.catalog.rank(c.catalog.all, usage)
    }
    val words = query.lowercase().split(" ").filter { it.isNotBlank() }
    val list = if (words.isEmpty()) pool else pool.filter { ex -> words.all { ex.name.lowercase().contains(it) } }

    fun choose(id: String) {
        when {
            onChoose != null -> onChoose(id)
            swap -> c.swapCurrent(id)
            else -> c.addExercise(id)
        }
        onDone()
    }

    Column(Modifier.safeDrawingPadding().padding(horizontal = 16.dp)) {
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                title ?: if (swap) "Swap ${st.exercise?.name ?: "exercise"}" else "Add exercise",
                style = MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f),
            )
            TextButton(onClick = onDone) { Text("Back") }
        }
        OutlinedTextField(
            query, { query = it }, Modifier.fillMaxWidth(),
            placeholder = { Text("Search, e.g. incline press") }, singleLine = true,
        )
        Row(Modifier.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            if (groups.isNotEmpty()) {
                FilterChip(
                    selected = onlyGroups, onClick = { onlyGroups = !onlyGroups },
                    label = { Text(groups.joinToString(" · ")) },
                )
                Spacer(Modifier.width(8.dp))
            }
            OutlinedButton(onClick = { customOpen = true }) { Text("+ Custom") }
        }
        LazyColumn(Modifier.fillMaxWidth()) {
            items(list, key = { it.id }) { ex ->
                val n = usage[ex.id] ?: 0
                Column(
                    Modifier
                        .fillMaxWidth()
                        .clickable { choose(ex.id) }
                        .padding(vertical = 10.dp)
                ) {
                    Text(ex.name, fontWeight = if (n > 0) FontWeight.Bold else FontWeight.Normal)
                    Text(
                        listOfNotNull(
                            ex.equipment,
                            ex.primaryMuscles.joinToString(", "),
                            if (n > 0) "done ${n}×" else null,
                            if (ex.custom) "custom" else null,
                        ).joinToString(" · "),
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                HorizontalDivider()
            }
        }
    }

    if (customOpen) {
        var name by remember { mutableStateOf(query) }
        var group by remember { mutableStateOf(groups.firstOrNull() ?: "Chest") }
        var equipment by remember { mutableStateOf("machine") }
        AlertDialog(
            onDismissRequest = { customOpen = false },
            title = { Text("Custom exercise") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(name, { name = it }, label = { Text("Name (as you'd recognize it)") }, singleLine = true)
                    Text("Muscle group", style = MaterialTheme.typography.labelLarge)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        MuscleGroups.all.forEach { g -> FilterChip(selected = g == group, onClick = { group = g }, label = { Text(g) }) }
                    }
                    Text("Equipment", style = MaterialTheme.typography.labelLarge)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("machine", "cable", "barbell", "dumbbell", "body only", "other").forEach { e ->
                            FilterChip(selected = e == equipment, onClick = { equipment = e }, label = { Text(e) })
                        }
                    }
                }
            },
            confirmButton = {
                Button(enabled = name.isNotBlank(), onClick = {
                    val ex = c.catalog.addCustom(name, group, equipment)
                    customVersion++
                    customOpen = false
                    choose(ex.id)
                }) { Text("Add") }
            },
            dismissButton = { TextButton(onClick = { customOpen = false }) { Text("Cancel") } },
        )
    }
}
