package app.gymlog

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.nfc.NdefMessage
import android.nfc.NdefRecord
import android.nfc.NfcAdapter
import android.nfc.Tag
import android.nfc.tech.Ndef
import android.nfc.tech.NdefFormatable
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import app.gymlog.session.Notifs
import app.gymlog.session.SessionController
import app.gymlog.session.SessionService
import app.gymlog.ui.AppRoot
import app.gymlog.ui.Nav
import app.gymlog.ui.Route
import app.gymlog.ui.theme.GymTheme

class MainActivity : ComponentActivity() {
    private val nav = Nav()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (SessionController.state.session != null) nav.openSession()
        handleIntent(intent)
        setContent {
            GymTheme {
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    NotificationPermission()
                    AppRoot(nav)
                }
            }
        }
    }
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    // ---------- NFC start-tag writer ----------

    var nfcWriting by mutableStateOf(false)
        private set

    fun startNfcWrite() {
        val adapter = NfcAdapter.getDefaultAdapter(this) ?: return
        if (!adapter.isEnabled) {
            Toast.makeText(this, "Turn on NFC first", Toast.LENGTH_SHORT).show()
            startActivity(Intent(Settings.ACTION_NFC_SETTINGS))
            return
        }
        nfcWriting = true
        val flags = NfcAdapter.FLAG_READER_NFC_A or NfcAdapter.FLAG_READER_NFC_B or
            NfcAdapter.FLAG_READER_NFC_F or NfcAdapter.FLAG_READER_NFC_V or NfcAdapter.FLAG_READER_SKIP_NDEF_CHECK
        adapter.enableReaderMode(this, { tag -> writeTag(tag) }, flags, null)
    }

    fun stopNfcWrite() {
        NfcAdapter.getDefaultAdapter(this)?.disableReaderMode(this)
        nfcWriting = false
    }

    private fun writeTag(tag: Tag) {
        val msg = NdefMessage(
            arrayOf(NdefRecord.createUri("gymlog://start"), NdefRecord.createApplicationRecord(packageName))
        )
        val ok = try {
            val ndef = Ndef.get(tag)
            if (ndef != null) {
                ndef.connect(); ndef.writeNdefMessage(msg); ndef.close(); true
            } else {
                val f = NdefFormatable.get(tag)
                if (f != null) { f.connect(); f.format(msg); f.close(); true } else false
            }
        } catch (_: Exception) {
            false
        }
        runOnUiThread {
            Toast.makeText(
                this,
                if (ok) "✓ Tag written — tap it to start a workout" else "Couldn't write this tag (locked or unsupported)",
                Toast.LENGTH_LONG,
            ).show()
            stopNfcWrite()
        }
    }

    override fun onPause() {
        super.onPause()
        if (nfcWriting) stopNfcWrite()
    }

    override fun onResume() {
        super.onResume()
        SessionController.refresh()
        // Re-attach the notification if the process was restarted mid-session.
        if (SessionController.state.session != null) SessionService.start(this)
    }

    private fun handleIntent(intent: Intent?) {
        when (intent?.getStringExtra(Notifs.EXTRA_SCREEN)) {
            Notifs.SCREEN_SESSION -> nav.openSession()
            Notifs.SCREEN_PICK_ADD -> { nav.openSession(); nav.go(Route.PickAdd) }
            Notifs.SCREEN_PICK_SWAP -> { nav.openSession(); nav.go(Route.PickSwap) }
        }
    }
}

@Composable
private fun NotificationPermission() {
    val ctx = LocalContext.current
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    LaunchedEffect(Unit) {
        if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            launcher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }
}
