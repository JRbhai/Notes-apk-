package com.example.ui.security

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.fragment.app.FragmentActivity
import com.example.core.prefs.UserSettings
import com.example.core.security.BiometricHelper
import com.example.core.security.CryptoManager

@Composable
fun AppLockOverlay(
    settings: UserSettings,
    title: String = "ALINE Notes Locked",
    subtitle: String = "Enter your PIN or use Biometric to unlock",
    onUnlocked: () -> Unit,
    onCancel: (() -> Unit)? = null
) {
    val context = LocalContext.current
    var pinInput by remember { mutableStateOf("") }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    fun triggerBiometric() {
        if (BiometricHelper.canAuthenticate(context)) {
            BiometricHelper.authenticate(
                context = context,
                title = "Unlock ALINE Notes",
                subtitle = "Authenticate with Fingerprint or Face",
                negativeButtonText = "Use PIN",
                onSuccess = onUnlocked,
                onError = { err -> errorMsg = err }
            )
        }
    }

    LaunchedEffect(settings.biometricEnabled) {
        if (settings.biometricEnabled && BiometricHelper.canAuthenticate(context)) {
            triggerBiometric()
        }
    }

    Surface(
        modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background),
        color = MaterialTheme.colorScheme.background
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Surface(
                color = MaterialTheme.colorScheme.primaryContainer,
                shape = RoundedCornerShape(24.dp),
                modifier = Modifier.size(72.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(Icons.Default.Lock, contentDescription = null, modifier = Modifier.size(36.dp), tint = MaterialTheme.colorScheme.onPrimaryContainer)
                }
            }
            Spacer(Modifier.height(16.dp))
            Text(title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(6.dp))
            Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(20.dp))

            OutlinedTextField(
                value = pinInput,
                onValueChange = { pinInput = it; errorMsg = null },
                label = { Text("PIN / Password") },
                visualTransformation = PasswordVisualTransformation(),
                singleLine = true,
                modifier = Modifier.widthIn(max = 320.dp).fillMaxWidth().testTag("lock_pin_input")
            )

            errorMsg?.let {
                Spacer(Modifier.height(8.dp))
                Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }

            Spacer(Modifier.height(16.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                if (onCancel != null) {
                    OutlinedButton(onClick = onCancel, modifier = Modifier.heightIn(min = 48.dp)) {
                        Text("Cancel")
                    }
                }
                Button(
                    onClick = {
                        if (settings.pinHash.isBlank() || CryptoManager.verifySecret(pinInput, settings.pinSalt, settings.pinHash)) {
                            onUnlocked()
                        } else {
                            errorMsg = "Incorrect PIN or Password."
                        }
                    },
                    modifier = Modifier.heightIn(min = 48.dp).testTag("lock_unlock_btn")
                ) {
                    Text("Unlock")
                }
            }

            if (settings.biometricEnabled && BiometricHelper.canAuthenticate(context)) {
                Spacer(Modifier.height(16.dp))
                FilledTonalButton(onClick = { triggerBiometric() }, modifier = Modifier.heightIn(min = 48.dp)) {
                    Icon(Icons.Default.Fingerprint, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text("Use Fingerprint / Biometric")
                }
            }
        }
    }
}
