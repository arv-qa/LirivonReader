package com.arvqa.novelreader.incognito

import android.app.KeyguardManager
import android.content.Intent
import android.graphics.Color
import android.hardware.biometrics.BiometricManager.Authenticators
import android.hardware.biometrics.BiometricPrompt
import android.os.Build
import android.os.Bundle
import android.os.CancellationSignal
import android.os.SystemClock
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.arvqa.novelreader.MainActivity
import com.arvqa.novelreader.NovelReaderApp

/** Whether incognito mode is unlocked. Android closing its process locks it too. */
internal object Lock {
    var open = false

    /** When it was last unlocked, by the phone's clock since it started. */
    var openedAt = 0L

    /** The lock screen is over incognito mode, so covering it doesn't lock it again. */
    var asking = false
}

/**
 * Covers incognito mode until the phone's own fingerprint, face or PIN check is passed. A screen
 * of its own, as a dialog of the app would show over anything drawn in the app's screen.
 */
class UnlockActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        val bars = SystemBarStyle.dark(Color.TRANSPARENT)
        enableEdgeToEdge(bars, bars)
        setContent {
            MaterialTheme((application as NovelReaderApp).settings.darkTheme.colors()) {
                CompositionLocalProvider(LocalMode provides Mode(incognito = true, dark = true, onSwitch = ::leave)) {
                    BackHandler { leave() }
                    Surface(Modifier.fillMaxSize()) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                            IncognitoMark(Modifier.size(72.dp))
                            Text("Incognito mode", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(top = 16.dp, bottom = 8.dp))
                            Text("Unlock it to see this library.", style = MaterialTheme.typography.bodyMedium)
                            Spacer(Modifier.height(24.dp))
                            Button(onClick = ::ask) { Text("Unlock") }
                            OutlinedButton(onClick = ::leave, modifier = Modifier.padding(top = 8.dp)) { Text("Back to normal mode") }
                        }
                    }
                }
            }
        }
        ask()
    }

    private fun ask() {
        if (!getSystemService(KeyguardManager::class.java).isDeviceSecure) {
            Toast.makeText(this, "Set a screen lock on your phone to lock incognito mode", Toast.LENGTH_LONG).show()
            unlock()
            return
        }
        val prompt = BiometricPrompt.Builder(this).setTitle("Open incognito mode")
        if (Build.VERSION.SDK_INT >= 30) {
            prompt.setAllowedAuthenticators(Authenticators.BIOMETRIC_WEAK or Authenticators.DEVICE_CREDENTIAL)
        } else {
            @Suppress("DEPRECATION") // Its replacement needs Android 11.
            prompt.setDeviceCredentialAllowed(true)
        }
        // When it is cancelled or fails, the buttons on this screen stay.
        val answer = object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) = unlock()
        }
        prompt.build().authenticate(CancellationSignal(), mainExecutor, answer)
    }

    private fun unlock() {
        Lock.open = true
        Lock.openedAt = SystemClock.elapsedRealtime()
        finish()
    }

    /** Normal mode closes this screen, with incognito mode under it. */
    private fun leave() = startActivity(Intent(this, MainActivity::class.java))
}
