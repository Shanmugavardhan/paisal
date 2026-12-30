package com.paisapilot

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import com.paisapilot.data.PaisaPilotDatabase
import com.paisapilot.data.backup.EncryptedBackupManager
import com.paisapilot.data.backup.WipeAllDataManager
import com.paisapilot.data.security.KeyLoadResult
import com.paisapilot.data.security.SqlCipherKeyManager
import com.paisapilot.di.AppContainer
import com.paisapilot.sms.SmsAdapterFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.paisapilot.ui.screens.ActivityScreen
import com.paisapilot.ui.screens.ForecastAndSettingsScreen
import com.paisapilot.ui.screens.PaisaPilotApp
import com.paisapilot.ui.screens.PlanScreen
import com.paisapilot.ui.security.AppLockGateScreen
import com.paisapilot.ui.security.AppSecurityPreferences
import com.paisapilot.ui.security.BiometricAuthHelper
import com.paisapilot.ui.security.KeystoreRecoveryScreen
import com.paisapilot.ui.viewmodel.MainUiViewModel
import java.io.File

/**
 * Main host activity:
 * - Extends `FragmentActivity` (required for `BiometricPrompt`).
 * - Enables `enableEdgeToEdge()`.
 * - Enforces `FLAG_SECURE` by default (user-toggleable).
 * - Sets `filterTouchesWhenObscured = true` on root decor view against tapjacking.
 * - Triggers `dayTick` on `onResume` and `Intent.ACTION_DATE_CHANGED`.
 */
class MainActivity : FragmentActivity() {

    private lateinit var prefs: AppSecurityPreferences
    private var viewModel: MainUiViewModel? = null
    private var db: PaisaPilotDatabase? = null
    private var isLocked by mutableStateOf(false)
    private var lockError by mutableStateOf<String?>(null)
    private var lastStoppedAtMs: Long = 0L
    private var activeImportJob: Job? = null
    private var pendingExportPassphrase: CharArray? = null
    private var pendingRestorePassphrase: CharArray? = null

    private val createBackupLauncher = registerForActivityResult(
        ActivityResultContracts.CreateDocument("application/octet-stream"),
    ) { uri ->
        val pass = pendingExportPassphrase
        pendingExportPassphrase = null
        val database = db
        if (uri == null || pass == null || database == null) {
            pass?.fill('\u0000')
            return@registerForActivityResult
        }
        lifecycleScope.launch(Dispatchers.IO) {
            val bytes = EncryptedBackupManager.exportEncrypted(database, pass)
            contentResolver.openOutputStream(uri)?.use { it.write(bytes) }
        }
    }

    private val openBackupLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        val pass = pendingRestorePassphrase
        pendingRestorePassphrase = null
        if (uri == null || pass == null) {
            pass?.fill('\u0000')
            return@registerForActivityResult
        }
        lifecycleScope.launch(Dispatchers.IO) {
            val bytes = contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: run {
                pass.fill('\u0000')
                return@launch
            }
            val outcome = EncryptedBackupManager.restoreStaged(
                context = applicationContext,
                encryptedEnvelope = bytes,
                passphrase = pass,
                liveDb = db,
                onCancelActiveJobs = { activeImportJob?.cancel() },
            )
            if (outcome is EncryptedBackupManager.RestoreOutcome.Success) {
                outcome.newDbKey.fill(0)
                withContext(Dispatchers.Main) { recreate() }
            }
        }
    }

    private val dateChangedReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == Intent.ACTION_DATE_CHANGED) {
                viewModel?.onDayTick()
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)

        prefs = AppSecurityPreferences(this)
        applyFlagSecure(prefs.flagSecureEnabled)
        window.decorView.filterTouchesWhenObscured = true

        val keyManager = SqlCipherKeyManager(this)
        val keyResult = keyManager.loadOrCreateKey()

        if (keyResult is KeyLoadResult.Failure) {
            setContent {
                MaterialTheme {
                    KeystoreRecoveryScreen(
                        errorSummary = keyResult.cause.javaClass.simpleName,
                        onRestoreBackup = { /* Wired in Slice 4 SAF backup restore */ },
                        onWipeAndStartFresh = {
                            deleteDatabase(PaisaPilotDatabase.DATABASE_NAME)
                            File(noBackupFilesDir, SqlCipherKeyManager.DEFAULT_BLOB_FILE).delete()
                            recreate()
                        },
                    )
                }
            }
            return
        }

        val rawKey = (keyResult as KeyLoadResult.Success).key
        val database = PaisaPilotDatabase.buildEncrypted(this, rawKey)
        db = database
        val smsAdapter = SmsAdapterFactory.create(applicationContext)
        val container = AppContainer(database, smsAdapter)
        val vm = MainUiViewModel(container)
        viewModel = vm

        isLocked = prefs.appLockEnabled && BiometricAuthHelper.canEnableAppLock(this)

        setContent {
            MaterialTheme {
                if (isLocked) {
                    AppLockGateScreen(
                        errorMessage = lockError,
                        onUnlockClick = {
                            BiometricAuthHelper.promptUnlock(
                                activity = this,
                                onSuccess = {
                                    isLocked = false
                                    lockError = null
                                },
                                onError = { msg -> lockError = msg },
                            )
                        },
                    )
                } else {
                    val state by vm.uiState.collectAsStateWithLifecycle()
                    var flagSecureUi by remember { mutableStateOf(prefs.flagSecureEnabled) }
                    var appLockUi by remember { mutableStateOf(prefs.appLockEnabled) }
                    val canAppLock = remember { BiometricAuthHelper.canEnableAppLock(this) }
                    PaisaPilotApp(
                        state = state,
                        onCompleteOnboarding = vm::completeOnboarding,
                        onCreateAccount = vm::createAccount,
                        onConfirmBalance = vm::confirmAccountBalance,
                        onArchiveAccount = vm::archiveAccount,
                        onDismissFeedback = vm::clearFeedback,
                        planContent = {
                            PlanScreen(
                                state = state,
                                onCreateLiability = vm::createLiability,
                                onAdjustLiability = vm::adjustLiabilitySchedule,
                                onCreateExpense = vm::createNonLiabilityExpense,
                                onCreateGoal = vm::createGoal,
                            )
                        },
                        activityContent = {
                            ActivityScreen(
                                state = state,
                                onPostManualTx = vm::postManualTransaction,
                                onAssignAccount = vm::assignAccount,
                                onSkipOccurrence = vm::skipOccurrence,
                                onReopenOccurrence = vm::reopenSkippedOccurrence,
                            )
                        },
                        forecastContent = {
                            ForecastAndSettingsScreen(
                                state = state,
                                flagSecureEnabled = flagSecureUi,
                                appLockEnabled = appLockUi,
                                canEnableAppLock = canAppLock,
                                onToggleFlagSecure = { enabled ->
                                    flagSecureUi = enabled
                                    applyFlagSecure(enabled)
                                },
                                onToggleAppLock = { enabled ->
                                    appLockUi = enabled
                                    prefs.appLockEnabled = enabled
                                },
                                onHorizonChange = vm::setForecastHorizonMonths,
                                onUpdateZoneId = vm::updateFinancialZoneId,
                                onExportBackup = { pass ->
                                    pendingExportPassphrase = pass
                                    createBackupLauncher.launch("paisapilot-backup.ppbk")
                                },
                                onRestoreBackup = { pass ->
                                    pendingRestorePassphrase = pass
                                    openBackupLauncher.launch(arrayOf("*/*"))
                                },
                                onWipeAllData = {
                                    WipeAllDataManager.wipeAll(
                                        context = applicationContext,
                                        db = db,
                                        onCancelActiveJobs = { activeImportJob?.cancel() },
                                        onClearInMemoryState = { viewModel = null },
                                        onReinitialize = { recreate() },
                                    )
                                },
                            )
                        },
                    )
                }
            }
        }
    }

    fun applyFlagSecure(enabled: Boolean) {
        prefs.flagSecureEnabled = enabled
        if (enabled) {
            window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
    }

    override fun onStart() {
        super.onStart()
        registerReceiver(dateChangedReceiver, IntentFilter(Intent.ACTION_DATE_CHANGED))
    }

    override fun onResume() {
        super.onResume()
        viewModel?.onDayTick()
        if (prefs.appLockEnabled && lastStoppedAtMs > 0L && BiometricAuthHelper.canEnableAppLock(this)) {
            val elapsedSec = (System.currentTimeMillis() - lastStoppedAtMs) / 1_000L
            if (elapsedSec >= prefs.lockTimeoutSeconds) {
                isLocked = true
            }
        }
    }

    override fun onStop() {
        super.onStop()
        lastStoppedAtMs = System.currentTimeMillis()
        runCatching { unregisterReceiver(dateChangedReceiver) }
    }

    override fun onDestroy() {
        super.onDestroy()
        db?.close()
    }
}
