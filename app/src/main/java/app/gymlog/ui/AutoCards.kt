@file:OptIn(ExperimentalMaterial3Api::class)

package app.gymlog.ui

import android.Manifest
import android.location.Location
import android.nfc.NfcAdapter
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.gymlog.MainActivity
import app.gymlog.auto.GymDetector
import app.gymlog.session.SessionController
import kotlin.math.roundToInt

@Composable
fun GymCard() {
    val ctx = LocalContext.current
    val db = SessionController.db
    var version by remember { mutableIntStateOf(0) }
    val gyms = remember(version) { db.gyms() }
    var hasFine by remember { mutableStateOf(GymDetector.hasFine(ctx)) }
    var hasBg by remember { mutableStateOf(GymDetector.hasBackground(ctx)) }
    var locating by remember { mutableStateOf(false) }
    var pending by remember { mutableStateOf<Location?>(null) }

    fun locate() {
        locating = true
        GymDetector.currentLocation(ctx) { loc ->
            locating = false
            if (loc == null) Toast.makeText(ctx, "Couldn't get your location — is location on?", Toast.LENGTH_LONG).show()
            else pending = loc
        }
    }

    val bgLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        hasBg = ok || GymDetector.hasBackground(ctx)
        GymDetector.register(ctx)
        version++
    }
    val fineLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { r ->
        hasFine = r[Manifest.permission.ACCESS_FINE_LOCATION] == true
        if (hasFine) locate()
    }

    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Gym auto-detect", style = MaterialTheme.typography.titleMedium)
            if (gyms.isEmpty()) {
                Text("Stand inside your gym and save it. Next time you arrive, GymLog asks to start your session — and closes it if you leave and forget.")
            }
            gyms.forEach { g ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(g.name, fontWeight = FontWeight.SemiBold)
                        Text(
                            "${g.radiusM.roundToInt()} m radius" + (g.ssid?.let { " · Wi-Fi “$it”" } ?: ""),
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    TextButton(onClick = { db.deleteGym(g.id); GymDetector.register(ctx); version++ }) { Text("Remove") }
                }
            }
            Button(
                enabled = !locating,
                onClick = {
                    if (!hasFine) fineLauncher.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
                    else locate()
                },
            ) { Text(if (locating) "Locating…" else "I'm at my gym — save this place") }

            if (gyms.isNotEmpty()) {
                if (!hasBg) {
                    Text(
                        "To notice you arriving while the app is closed, set Location to “Allow all the time”.",
                        color = MaterialTheme.colorScheme.error,
                    )
                    OutlinedButton(onClick = { bgLauncher.launch(Manifest.permission.ACCESS_BACKGROUND_LOCATION) }) {
                        Text("Allow all the time")
                    }
                } else {
                    Text(
                        "✓ Auto-detect on" + (GymDetector.lastError?.let { " · $it" } ?: ""),
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        }
    }

    pending?.let { loc ->
        SaveGymDialog(loc, GymDetector.currentSsid(ctx), onDismiss = { pending = null }) { name, radius, ssid ->
            db.insertGym(name, loc.latitude, loc.longitude, radius, ssid)
            GymDetector.register(ctx)
            pending = null
            version++
            if (!hasBg) bgLauncher.launch(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
        }
    }
}

@Composable
private fun SaveGymDialog(loc: Location, ssid: String?, onDismiss: () -> Unit, onSave: (String, Float, String?) -> Unit) {
    var name by remember { mutableStateOf("Gym") }
    var radius by remember { mutableFloatStateOf(150f) }
    var useWifi by remember { mutableStateOf(ssid != null) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Save this gym") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(name, { name = it }, label = { Text("Name") }, singleLine = true)
                Text("Location accuracy ±${loc.accuracy.roundToInt()} m", style = MaterialTheme.typography.bodySmall)
                Text("Detection radius", style = MaterialTheme.typography.labelLarge)
                Row {
                    listOf(100f, 150f, 250f).forEach { r ->
                        FilterChip(selected = radius == r, onClick = { radius = r }, label = { Text("${r.roundToInt()} m") })
                        Spacer(Modifier.width(6.dp))
                    }
                }
                if (ssid != null) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(useWifi, { useWifi = it })
                        Text("Gym Wi-Fi is “$ssid” (asks faster on arrival)")
                    }
                } else {
                    Text(
                        "Tip: connect to the gym Wi-Fi before saving — arrival is then detected faster.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        },
        confirmButton = {
            Button(enabled = name.isNotBlank(), onClick = { onSave(name.trim(), radius, if (useWifi) ssid else null) }) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
fun QuickStartCard() {
    val ctx = LocalContext.current
    val activity = ctx as? MainActivity
    val hasNfc = remember { NfcAdapter.getDefaultAdapter(ctx) != null }
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("One-tap start", style = MaterialTheme.typography.titleMedium)
            Text("• Quick Settings: swipe down → edit tiles → add “Start workout”", style = MaterialTheme.typography.bodySmall)
            Text("• Long-press the GymLog icon → “Start workout”", style = MaterialTheme.typography.bodySmall)
            if (hasNfc && activity != null) {
                Text("• NFC sticker on your bag/locker key: tap the phone on it to start", style = MaterialTheme.typography.bodySmall)
                if (activity.nfcWriting) {
                    Text("Hold an NFC sticker to the back of the phone…", color = MaterialTheme.colorScheme.primary)
                    TextButton(onClick = { activity.stopNfcWrite() }) { Text("Cancel") }
                } else {
                    OutlinedButton(onClick = { activity.startNfcWrite() }) { Text("Write NFC start tag") }
                }
            }
        }
    }
}
