package com.paisapilot.ui.security

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

/**
 * Cold-start Keystore Recovery Screen (`05-PART-IV-UI-AND-WORKFLOWS.md`):
 * Never silently wipes the DB on decryption/Keystore failure.
 */
@Composable
fun KeystoreRecoveryScreen(
    errorSummary: String,
    onRestoreBackup: () -> Unit,
    onWipeAndStartFresh: () -> Unit,
) {
    var confirmWipeStep by remember { mutableStateOf(false) }

    Surface(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .safeDrawingPadding()
                .padding(24.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Icon(
                imageVector = Icons.Filled.Warning,
                contentDescription = "Critical security alert",
                tint = MaterialTheme.colorScheme.error,
                modifier = Modifier.size(48.dp),
            )
            Spacer(modifier = Modifier.height(16.dp))
            Text("Encryption Key Unavailable", style = MaterialTheme.typography.headlineSmall)
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = "PaisaPilot could not unlock your local encrypted database. Your data has not been deleted. ($errorSummary)",
                style = MaterialTheme.typography.bodyMedium,
            )
            Spacer(modifier = Modifier.height(24.dp))
            Button(
                onClick = onRestoreBackup,
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
            ) {
                Text("Restore Encrypted Backup")
            }
            Spacer(modifier = Modifier.height(12.dp))
            OutlinedButton(
                onClick = { confirmWipeStep = true },
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .semantics { contentDescription = "Wipe local database and start fresh" },
            ) {
                Text("Wipe & Start Fresh")
            }
        }
    }

    if (confirmWipeStep) {
        AlertDialog(
            onDismissRequest = { confirmWipeStep = false },
            title = { Text("Confirm Permanent Wipe") },
            text = { Text("This permanently deletes the unreadable local database and encryption key. Exported backups remain untouched.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmWipeStep = false
                        onWipeAndStartFresh()
                    },
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text("Yes, Wipe & Reset", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmWipeStep = false }, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text("Cancel")
                }
            },
        )
    }
}

/** App Lock Gate screen (UI lock only, decoupled from Keystore DB key wrapping). */
@Composable
fun AppLockGateScreen(
    errorMessage: String?,
    onUnlockClick: () -> Unit,
) {
    Surface(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .safeDrawingPadding()
                .padding(24.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Icon(
                imageVector = Icons.Filled.Lock,
                contentDescription = "App locked",
                modifier = Modifier.size(48.dp),
            )
            Spacer(modifier = Modifier.height(16.dp))
            Text("PaisaPilot is Locked", style = MaterialTheme.typography.headlineSmall)
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = "Authenticate with your device biometric or screen lock to continue.",
                style = MaterialTheme.typography.bodyMedium,
            )
            if (!errorMessage.isNullOrBlank()) {
                Spacer(modifier = Modifier.height(8.dp))
                Text(errorMessage, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }
            Spacer(modifier = Modifier.height(24.dp))
            Button(
                onClick = onUnlockClick,
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
            ) {
                Text("Unlock")
            }
        }
    }
}
