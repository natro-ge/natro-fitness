package app.gymlog.ui

import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import app.gymlog.data.WeightUnit
import app.gymlog.data.fmt1
import app.gymlog.session.SessionController
import app.gymlog.ui.theme.Gym
import app.gymlog.vault.VaultImporter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Where the folder picker opens: Documents/Gym-Bsidian on the phone's main storage. */
private val VAULT_INITIAL_URI: Uri = DocumentsContract.buildDocumentUri(
    "com.android.externalstorage.documents", "primary:Documents/Gym-Bsidian",
)

/** Merges Data/sets.csv + Data/sessions.csv from the vault into the database. Runs off the main thread. */
suspend fun importFromVault(): String = withContext(Dispatchers.IO) {
    val c = SessionController
    val sets = c.vault.readText("Data", "sets.csv") ?: return@withContext "No Data/sets.csv in the vault folder."
    val sessions = c.vault.readText("Data", "sessions.csv")
    val r = VaultImporter(c.db, c.catalog).import(sessions, sets) { c.isTestSession(it) }
    r.summary
}

@Composable
fun SettingsScreen(nav: Nav) {
    val c = SessionController
    val p = c.prefs
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var vaultVersion by remember { mutableIntStateOf(0) }
    var importing by remember { mutableStateOf(false) }
    var importResult by remember { mutableStateOf<String?>(null) }
    var keyOpen by remember { mutableStateOf(false) }
    var keyVersion by remember { mutableIntStateOf(0) }
    var edit by remember { mutableStateOf<String?>(null) }
    var unit by remember { mutableStateOf(p.defaultUnit) }
    var rest by remember { mutableIntStateOf(p.restSec) }
    var days by remember { mutableIntStateOf(p.daysPerWeek) }
    var profileVersion by remember { mutableIntStateOf(0) }

    /** Import, then rewrite the vault from the merged database (dataChanged does both the reload and the write). */
    fun runImport() {
        importing = true
        scope.launch {
            val msg = try { importFromVault() } catch (e: Exception) { "Import failed: ${e.message ?: e.javaClass.simpleName}" }
            importing = false
            importResult = msg
            c.dataChanged()
        }
    }

    val vaultPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            ctx.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
            p.vaultUri = uri.toString()
            vaultVersion++
            // Merge what's already in the folder first, so connecting never overwrites history with an empty log.
            runImport()
        }
    }

    LazyColumn(Modifier.fillMaxSize().then(ScreenPad), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { ScreenHeader("Settings", onBack = { nav.back() }) }

        item {
            val name = remember(vaultVersion) { c.vault.folderName() }
            Panel {
                Label("Vault")
                RowItem(name?.let { "Documents/$it" } ?: "No folder chosen", if (name == null) "Pick your Obsidian vault folder. Every set is written there." else c.vault.lastError?.let { "Last write failed: $it" }, divider = false) {
                    if (name != null && c.vault.lastError == null) Text("Connected", color = Gym.colors.good, fontWeight = FontWeight.SemiBold)
                }
                RowItem(if (name == null) "Choose vault folder" else "Change folder", "Opens at Documents/Gym-Bsidian", onClick = { vaultPicker.launch(VAULT_INITIAL_URI) }) { Icon(Ico.RIGHT, size = 16.dp) }
                RowItem("Import history from vault", "Reads Data/sets.csv and sessions.csv and adds what's missing. Safe to run again.",
                    onClick = { if (name == null) Toast.makeText(ctx, "Choose the vault folder first", Toast.LENGTH_SHORT).show() else if (!importing) runImport() }) {
                    if (importing) CircularProgressIndicator(Modifier.width(20.dp).height(20.dp), strokeWidth = 2.dp) else Icon(Ico.RIGHT, size = 16.dp)
                }
                if (name != null) RowItem("Rewrite vault from the app", "Regenerates notes and CSVs from the app's data", onClick = {
                    c.vault.writeAllAsync(); Toast.makeText(ctx, "Rewriting the vault…", Toast.LENGTH_SHORT).show()
                }) { Icon(Ico.REDO, size = 16.dp) }
            }
        }

        item { Label("Gym auto-detect") }
        item { GymCard() }
        item { Label("One-tap start") }
        item { QuickStartCard() }

        item {
            Panel {
                Label("Defaults")
                RowItem("New exercises in", divider = false) {
                    Segmented(WeightUnit.entries.map { it to it.label }, unit, { unit = it; p.defaultUnit = it }, Modifier.width(110.dp))
                }
                RowItem("Rest timer") {
                    OutlinedButton(onClick = { p.restSec = rest - 15; rest = p.restSec }) { Text("−15s") }
                    Text(" %d:%02d ".format(rest / 60, rest % 60), fontWeight = FontWeight.Bold)
                    OutlinedButton(onClick = { p.restSec = rest + 15; rest = p.restSec }) { Text("+15s") }
                }
            }
        }

        item {
            val masked = remember(keyVersion) { c.secure.maskedKey() }
            val hasCipher = remember(keyVersion) { c.secure.hasApiKey }
            Panel {
                Label("Claude")
                RowItem(
                    "API key",
                    when {
                        masked != null -> "Saved, encrypted on this phone · $masked"
                        hasCipher -> "Saved key can't be read on this phone. Add it again."
                        else -> "Needed for plan previews. Uses your Anthropic account."
                    },
                    onClick = { keyOpen = true }, divider = false,
                ) { Text(if (masked == null) "Add key" else "Change", color = Gym.colors.plate, fontWeight = FontWeight.SemiBold) }
                androidx.compose.runtime.key(profileVersion) {
                    RowItem("Goal", p.goal, onClick = { edit = "goal" }) { Icon(Ico.RIGHT, size = 16.dp) }
                    RowItem("Days per week", divider = true) {
                        Segmented((2..6).map { it to "$it" }, days, { days = it; p.daysPerWeek = it }, Modifier.width(190.dp))
                    }
                    RowItem("Bodyweight", "${fmt1(p.bodyweightKg)} kg (updates when you log bodyweight)", onClick = { edit = "bw" }) { Icon(Ico.RIGHT, size = 16.dp) }
                    RowItem("Height", "${p.heightCm} cm", onClick = { edit = "height" }) { Icon(Ico.RIGHT, size = 16.dp) }
                    RowItem("Experience", p.experience, onClick = { edit = "exp" }) { Icon(Ico.RIGHT, size = 16.dp) }
                    RowItem("Injuries or limits", p.injuries, onClick = { edit = "inj" }) { Icon(Ico.RIGHT, size = 16.dp) }
                }
            }
        }

        item {
            Panel {
                Label("Your data")
                RowItem("Muscle mapping, targets, hidden sessions", "Which muscles each exercise trains, weekly targets, test sessions", onClick = { nav.go(Route.Data) }, divider = false) {
                    Icon(Ico.RIGHT, size = 16.dp)
                }
            }
        }
        item {
            Panel {
                Label("About")
                Text("GymLog 0.2 · Fonts: Barlow and Barlow Condensed (SIL Open Font License). Body map shapes: react-native-body-highlighter by Hicham El Abbassi (MIT).",
                    style = MaterialTheme.typography.bodySmall, color = Gym.colors.iron2)
            }
            Spacer(Modifier.height(16.dp))
        }
    }

    importResult?.let { msg ->
        AlertDialog(
            onDismissRequest = { importResult = null },
            title = { Text("Import from vault") },
            text = { Text(msg) },
            confirmButton = { Button(onClick = { importResult = null }) { Text("OK") } },
        )
    }
    if (keyOpen) ApiKeyDialog(onDismiss = { keyOpen = false }, onChanged = { keyVersion++ })
    edit?.let { what ->
        when (what) {
            "goal" -> ChoiceDialog("Goal", listOf("Build muscle", "Get stronger", "Lose fat, keep muscle", "General fitness"), p.goal, { edit = null }) { p.goal = it; profileVersion++ }
            "exp" -> ChoiceDialog("Experience", listOf("Beginner", "Intermediate", "Advanced"), p.experience, { edit = null }) { p.experience = it; profileVersion++ }
            "bw" -> TextDialog("Bodyweight, kg", fmt1(p.bodyweightKg), KeyboardType.Decimal, { edit = null }) { t -> t.replace(',', '.').toDoubleOrNull()?.let { p.bodyweightKg = it; profileVersion++ } }
            "height" -> TextDialog("Height, cm", p.heightCm.toString(), KeyboardType.Number, { edit = null }) { t -> t.toIntOrNull()?.let { p.heightCm = it; profileVersion++ } }
            "inj" -> TextDialog("Injuries or limits", p.injuries, KeyboardType.Text, { edit = null }) { t -> p.injuries = t.ifBlank { "None" }; profileVersion++ }
        }
    }
}

@Composable
private fun ApiKeyDialog(onDismiss: () -> Unit, onChanged: () -> Unit) {
    val c = SessionController
    val uri = LocalUriHandler.current
    var text by remember { mutableStateOf("") }
    val has = c.secure.hasApiKey
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Anthropic API key") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Paste a key from console.anthropic.com. It's encrypted with Android Keystore and only sent to Anthropic when you ask for a plan (about $0.10–0.20 a plan).",
                    style = MaterialTheme.typography.bodySmall)
                OutlinedTextField(
                    text, { text = it.trim() }, singleLine = true, label = { Text("sk-ant-…") },
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                )
                TextButton(onClick = { uri.openUri("https://console.anthropic.com/settings/keys") }) { Text("Open console.anthropic.com") }
            }
        },
        confirmButton = {
            Button(enabled = text.length > 20, onClick = { c.secure.saveApiKey(text); onChanged(); onDismiss() }) { Text("Save") }
        },
        dismissButton = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (has) TextButton(onClick = { c.secure.clearApiKey(); onChanged(); onDismiss() }) { Text("Remove key") }
                TextButton(onClick = onDismiss) { Text("Cancel") }
            }
        },
    )
}

@Composable
fun ChoiceDialog(title: String, options: List<String>, current: String, onDismiss: () -> Unit, onPick: (String) -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column {
                options.forEachIndexed { i, o ->
                    RowItem(o, onClick = { onPick(o); onDismiss() }, divider = i > 0) {
                        if (o == current) Text("✓", color = Gym.colors.plate, fontWeight = FontWeight.Bold)
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
    )
}

@Composable
fun TextDialog(title: String, initial: String, type: KeyboardType, onDismiss: () -> Unit, onSave: (String) -> Unit) {
    var t by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { OutlinedTextField(t, { t = it }, singleLine = type != KeyboardType.Text, keyboardOptions = KeyboardOptions(keyboardType = type)) },
        confirmButton = { Button(onClick = { onSave(t.trim()); onDismiss() }) { Text("Save") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
