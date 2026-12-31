package com.paisapilot

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.*
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import com.paisapilot.data.PaisaPilotDatabase
import com.paisapilot.data.backup.EncryptedBackupManager
import com.paisapilot.data.backup.WipeAllDataManager
import com.paisapilot.data.security.KeyLoadResult
import com.paisapilot.data.security.SqlCipherKeyManager
import com.paisapilot.data.v2.DefaultCategories
import com.paisapilot.data.v2.LiabilityDisplayMetaEntity
import com.paisapilot.data.v2.MerchantRuleEntity
import com.paisapilot.data.v2.UserCategoryEntity
import com.paisapilot.di.AppContainer
import com.paisapilot.domain.*
import com.paisapilot.sms.SmsAdapterFactory
import com.paisapilot.sms.core.BankSmsParser
import com.paisapilot.ui.notifications.SmsCategorizeNotifier
import com.paisapilot.ui.screens.V2MainShell
import com.paisapilot.ui.security.AppLockGateScreen
import com.paisapilot.ui.security.AppSecurityPreferences
import com.paisapilot.ui.security.BiometricAuthHelper
import com.paisapilot.ui.security.KeystoreRecoveryScreen
import com.paisapilot.ui.theme.PaisaPilotTheme
import com.paisapilot.ui.viewmodel.MainUiViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.time.ZoneId
import java.util.UUID

/**
 * PaisaPilot v2.0 Host Activity:
 * - Extends `FragmentActivity` (required for `BiometricPrompt`).
 * - Eye-comfort dark theme (`PaisaPilotTheme`).
 * - Fixed App Lock (confirms biometric/PIN immediately on toggle ON, `Immediate` 0s default timeout, `Lock Now`).
 * - `FLAG_SECURE` default ON, `filterTouchesWhenObscured = true`.
 * - Inline notification categorisation (`POST_NOTIFICATIONS` + `SmsCategorizeReceiver`).
 */
class MainActivity : FragmentActivity() {

    private lateinit var prefs: AppSecurityPreferences
    private var viewModel: MainUiViewModel? = null
    private var container: AppContainer? = null
    private var db: PaisaPilotDatabase? = null
    private var isLocked by mutableStateOf(false)
    private var lockError by mutableStateOf<String?>(null)
    private var lastStoppedAtMs: Long = 0L
    private var activeImportJob: Job? = null
    private var pendingExportPassphrase: CharArray? = null
    private var pendingRestorePassphrase: CharArray? = null

    private val smsPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) startPast30DaysSmsScan()
    }

    private val notifPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { /* Optional: silently ignore denial */ }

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
                PaisaPilotTheme {
                    KeystoreRecoveryScreen(
                        errorSummary = keyResult.cause.javaClass.simpleName,
                        onRestoreBackup = { /* SAF restore */ },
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
        val appContainer = AppContainer(database, smsAdapter)
        container = appContainer
        val vm = MainUiViewModel(appContainer)
        viewModel = vm

        // Seed default category tree (Q16) idempotently on startup
        lifecycleScope.launch(Dispatchers.IO) {
            appContainer.v2Dao.insertCategoriesIgnore(DefaultCategories.seed())
        }

        isLocked = prefs.appLockEnabled && BiometricAuthHelper.canEnableAppLock(this)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }

        setContent {
            PaisaPilotTheme {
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
                    val categories by appContainer.v2Dao.observeCategories().collectAsStateWithLifecycle(initialValue = emptyList())
                    val metaList by appContainer.v2Dao.observeLiabilityMeta().collectAsStateWithLifecycle(initialValue = emptyList())
                    val metaMap = remember(metaList) { metaList.associateBy { it.liabilityId } }
                    var flagSecureUi by remember { mutableStateOf(prefs.flagSecureEnabled) }
                    var appLockUi by remember { mutableStateOf(prefs.appLockEnabled) }
                    var timeoutUi by remember { mutableIntStateOf(prefs.lockTimeoutSeconds) }
                    val canAppLock = remember { BiometricAuthHelper.canEnableAppLock(this) }

                    V2MainShell(
                        state = state,
                        categories = categories,
                        liabilityMeta = metaMap,
                        isIntroSeen = prefs::isIntroSeen,
                        onMarkIntroSeen = prefs::markIntroSeen,
                        onResetAllIntros = prefs::resetAllIntros,
                        flagSecureEnabled = flagSecureUi,
                        appLockEnabled = appLockUi,
                        lockTimeoutSeconds = timeoutUi,
                        canEnableAppLock = canAppLock,
                        isDirectInboxSupported = smsAdapter.isSupported,
                        onToggleFlagSecure = { enabled ->
                            flagSecureUi = enabled
                            applyFlagSecure(enabled)
                        },
                        onRequestToggleAppLock = { enable ->
                            if (enable) {
                                // Q25 Fix: verify biometric/PIN immediately when enabling App Lock!
                                BiometricAuthHelper.promptUnlock(
                                    activity = this,
                                    title = "Enable App Lock",
                                    subtitle = "Confirm biometric or screen lock to turn App Lock ON",
                                    onSuccess = {
                                        prefs.appLockEnabled = true
                                        appLockUi = true
                                        lockError = null
                                    },
                                    onError = {
                                        prefs.appLockEnabled = false
                                        appLockUi = false
                                    },
                                )
                            } else {
                                prefs.appLockEnabled = false
                                appLockUi = false
                            }
                        },
                        onChangeLockTimeout = { sec ->
                            prefs.lockTimeoutSeconds = sec
                            timeoutUi = sec
                        },
                        onLockNow = {
                            if (prefs.appLockEnabled && BiometricAuthHelper.canEnableAppLock(this)) {
                                isLocked = true
                            }
                        },
                        onCompleteOnboarding = vm::completeOnboarding,
                        onCreateAccount = vm::createAccount,
                        onConfirmBalance = vm::confirmAccountBalance,
                        onArchiveAccount = vm::archiveAccount,
                        onCreateLiabilityV2 = { name, subCatId, isPrimary, colorHex, shortLabel, isInst, freq, count, emiPaise, firstDue, totalPaise, rateBps, cardId, payId, notes ->
                            lifecycleScope.launch(Dispatchers.IO) {
                                val id = UUID.randomUUID().toString()
                                val res = appContainer.createLiabilityWithSchedule(
                                    id = id,
                                    name = name,
                                    type = LiabilityType.EMI,
                                    frequency = freq,
                                    initialInstallmentCount = count,
                                    installmentPaise = emiPaise,
                                    firstDueDate = firstDue,
                                    linkedAccountId = cardId,
                                    paymentAccountId = payId,
                                    outstandingPaise = totalPaise,
                                    annualInterestRateBps = rateBps,
                                    notes = notes,
                                )
                                if (res is DomainResult.Ok) {
                                    appContainer.v2Dao.upsertLiabilityMeta(
                                        LiabilityDisplayMetaEntity(
                                            liabilityId = id,
                                            subCategoryId = subCatId,
                                            isPrimary = isPrimary,
                                            colorHex = colorHex,
                                            shortLabel = shortLabel,
                                            isInstallmentBased = isInst,
                                            totalLoanPaise = totalPaise,
                                            currentValueNotes = notes,
                                            updatedAt = System.currentTimeMillis(),
                                        ),
                                    )
                                }
                            }
                        },
                        onTogglePrimaryLiability = { liabId, isPrimary ->
                            lifecycleScope.launch(Dispatchers.IO) {
                                appContainer.v2Dao.setLiabilityPrimary(liabId, isPrimary)
                            }
                        },
                        onCategorizeTransaction = { tx, categoryLabel, subCatId, liabId ->
                            lifecycleScope.launch(Dispatchers.IO) {
                                appContainer.ledgerMutation.updateTransactionMetadata(
                                    txId = tx.id,
                                    category = categoryLabel,
                                    reviewed = true,
                                )
                                if (!tx.merchant.isNullOrBlank()) {
                                    // Q15B: remember confirmed choice for silent auto-categorisation
                                    appContainer.v2Dao.upsertMerchantRule(
                                        MerchantRuleEntity(
                                            merchantKey = tx.merchant.trim().uppercase(),
                                            topCategoryId = categoryLabel,
                                            subCategoryId = subCatId,
                                            liabilityId = liabId,
                                            updatedAt = System.currentTimeMillis(),
                                        ),
                                    )
                                }
                            }
                        },
                        onAddCustomCategory = { name, parentId, topGroup, colorHex ->
                            lifecycleScope.launch(Dispatchers.IO) {
                                appContainer.v2Dao.upsertCategory(
                                    UserCategoryEntity(
                                        id = "custom_${UUID.randomUUID()}",
                                        parentId = parentId,
                                        name = name,
                                        topGroup = topGroup,
                                        colorHex = colorHex,
                                        isDefault = false,
                                        createdAt = System.currentTimeMillis(),
                                    ),
                                )
                            }
                        },
                        onDeleteCategoryWithReplacement = { oldId, replacementCategory ->
                            lifecycleScope.launch(Dispatchers.IO) {
                                appContainer.v2Dao.reassignTransactionsCategory(oldId, replacementCategory)
                                appContainer.v2Dao.deleteCategoryAndChildren(oldId)
                            }
                        },
                        onScanPast30DaysSms = {
                            if (ContextCompat.checkSelfPermission(this, Manifest.permission.READ_SMS) == PackageManager.PERMISSION_GRANTED) {
                                startPast30DaysSmsScan()
                            } else {
                                smsPermissionLauncher.launch(Manifest.permission.READ_SMS)
                            }
                        },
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
                        onDismissFeedback = vm::clearFeedback,
                    )
                }
            }
        }
    }

    private fun startPast30DaysSmsScan() {
        val c = container ?: return
        activeImportJob?.cancel()
        activeImportJob = lifecycleScope.launch(Dispatchers.IO) {
            val zone = c.profileRepo.getProfile()?.financialZoneId ?: ZoneId.of("Asia/Kolkata")
            c.directInboxSmsPort.importSince(days = 30) { chunk ->
                val parsed = chunk.mapNotNull { BankSmsParser.parse(it, zone) }
                val enriched = parsed.map { sms ->
                    val rule = sms.merchant?.trim()?.uppercase()?.let { c.v2Dao.getMerchantRule(it) }
                    if (rule != null) sms.copy(category = rule.topCategoryId) else sms
                }
                val results = c.importBankSms.importBatch(enriched)
                results.forEach { res ->
                    if (res is DomainResult.Ok) {
                        val tx = res.value
                        val ruleMatched = tx.merchant?.trim()?.uppercase()?.let { c.v2Dao.getMerchantRule(it) } != null
                        if (ruleMatched) {
                            c.ledgerMutation.updateTransactionMetadata(tx.id, reviewed = true)
                        } else if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
                            ContextCompat.checkSelfPermission(this@MainActivity, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
                        ) {
                            // Q12: inline multi-step notification categorisation without opening app
                            SmsCategorizeNotifier.showStep1(this@MainActivity, tx.id, tx.amountPaise, tx.merchant)
                        }
                    }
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
        activeImportJob?.cancel()
        db?.close()
    }
}
