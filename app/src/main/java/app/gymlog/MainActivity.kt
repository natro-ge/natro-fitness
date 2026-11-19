package app.gymlog

import android.content.Intent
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
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import app.gymlog.session.Notifs
import app.gymlog.session.SessionController
import app.gymlog.session.SessionService
import app.gymlog.ui.HomeScreen
import app.gymlog.ui.PickerScreen
import app.gymlog.ui.SessionScreen

enum class Screen { Home, Session, PickAdd, PickSwap }

class MainActivity : ComponentActivity() {
    private var screen by mutableStateOf(Screen.Home)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (SessionController.state.session != null) screen = Screen.Session
        handleIntent(intent)
        setContent {
            GymTheme {
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    App()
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
        screen = when (intent?.getStringExtra(Notifs.EXTRA_SCREEN)) {
            Notifs.SCREEN_SESSION -> Screen.Session
            Notifs.SCREEN_PICK_ADD -> Screen.PickAdd
            Notifs.SCREEN_PICK_SWAP -> Screen.PickSwap
            else -> screen
        }
    }

    @Composable
    private fun App() {
        val st = SessionController.state
        val current = if (st.session == null && screen != Screen.Home) Screen.Home else screen
        BackHandler(enabled = current != Screen.Home) {
            screen = if (current == Screen.Session) Screen.Home else Screen.Session
        }
        when (current) {
            Screen.Home -> HomeScreen(
                onSessionStarted = { hasPlan -> screen = if (hasPlan) Screen.Session else Screen.PickAdd },
                onOpenSession = { screen = Screen.Session },
            )
            Screen.Session -> SessionScreen(
                onPick = { swap -> screen = if (swap) Screen.PickSwap else Screen.PickAdd },
                onFinished = { screen = Screen.Home },
            )
            Screen.PickAdd, Screen.PickSwap -> PickerScreen(
                swap = current == Screen.PickSwap,
                onDone = { screen = Screen.Session },
            )
        }
    }
}

@Composable
fun GymTheme(content: @Composable () -> Unit) {
    val dark = isSystemInDarkTheme()
    val ctx = LocalContext.current
    val scheme = when {
        android.os.Build.VERSION.SDK_INT >= 31 -> if (dark) dynamicDarkColorScheme(ctx) else dynamicLightColorScheme(ctx)
        dark -> darkColorScheme()
        else -> lightColorScheme()
    }
    MaterialTheme(colorScheme = scheme, content = content)
}
