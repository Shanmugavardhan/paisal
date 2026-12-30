# PaisaPilot — Core R&D v2.0: Android Platform Architecture & Privacy/Security

**Document ID:** `12-ANDROID-PLATFORM-AND-SECURITY`  
**Review Stage:** **Step 5 — Android Platform Architecture & Privacy/Security** (Parts VII & VIII of Core R&D v2.0)  
**Status:** **FROZEN** — Step 5 Approved Baseline (All P0, P1 & P2 Fixes Applied)  
**Scope:** Android SDK/toolchain stabilization (`DEF-002`), permission & distribution model, foreground execution, SQLCipher + Android Keystore encryption, portable encrypted backup/restore, atomic **"Wipe All Data"**, app lock & screen protection, and calibrated threat model (`T-1`–`T-10`).

---

## Part VII — Android Platform Architecture

### 1. SDK Targets, Schema Baseline & Stabilized Toolchain Plan (`DEF-002`)

The Phase 1–3 starter ZIPs declare bleeding-edge versions (`AGP 9.4.0`, `Gradle 9.6.0`, `Kotlin 2.4.10`, `KSP 2.4.10-2.0.2`, `compileSdk 37`, missing `gradlew`). Before Slice 0 build begins:

| Setting | Target Baseline Rule | Compatibility Note |
| :--- | :--- | :--- |
| **`minSdk`** | `26` (Android 8.0) | Native `java.time` (`Instant`, `LocalDate`, `YearMonth`, `ZoneId`) without core library desugaring |
| **`compileSdk` / `targetSdk`** | Latest **stable** SDK installed in Android Studio (API 35/36+) | Never pin preview SDKs on release branches |
| **AGP / Gradle / Kotlin / KSP / Compose BOM** | Latest mutually compatible **stable** release matrix verified by clean sync | Pinned in `gradle/libs.versions.toml` |
| **Gradle Wrapper** | Generate & commit `gradlew`, `gradlew.bat`, `gradle-wrapper.jar`, `gradle-wrapper.properties` | Reproducible CLI & CI builds |
| **Core v2.0 Room Schema Baseline** | **Start cleanly at Room schema `v1` for the 14-table Core v2.0 schema** | Starter Phase 1–3 ZIPs had synthetic dev data only; if legacy v1–v3 starter DBs must ever migrate, add explicit legacy migrations & `1.json`–`3.json` schemas (`DEF-001`) |
| **Room Schema Export** | `ksp { arg("room.schemaLocation", "$projectDir/schemas") }` (`DEF-001`) | Commit versioned JSON schemas for `MigrationTestHelper` |
| **16 KB Page-Size Alignment** | Pin a `net.zetetic:sqlcipher-android` release verified for **16 KB memory page-size alignment** | Mandatory for API 35/36+ devices & Google Play |
| **R8 / ProGuard Keep Rules** | Add explicit keep rules for **SQLCipher** and **Room** in Slice 0 | Prevents release-build reflection/JNI stripping |
| **JDK** | JDK `17` (`jvmToolchain(17)`) | Standard AGP/Kotlin LTS target |

### 2. Android API Compatibility Matrix (`minSdk 26` → Current `targetSdk`)

| Android Version | Platform Behavior Impacting PaisaPilot | Required Handling |
| :--- | :--- | :--- |
| **API 26–29 (8.0–10)** | `BiometricPrompt` **throws `IllegalArgumentException`** if `BIOMETRIC_STRONG \| DEVICE_CREDENTIAL` are combined! | Use **`BIOMETRIC_WEAK \| DEVICE_CREDENTIAL`** or `setDeviceCredentialAllowed(true)` on API 26–29; use `BIOMETRIC_STRONG \| DEVICE_CREDENTIAL` on **API 30+ only** |
| **API 26+** | Scoped storage / SAF & enrollment check | Always check `BiometricManager.canAuthenticate(...)` before enabling App Lock (prevent lockout on `BIOMETRIC_ERROR_NONE_ENROLLED`); use SAF exclusively for backups |
| **API 31+ (12+)** | Device-to-device backup rules split from legacy `fullBackupContent` | Declare **both** `android:fullBackupContent` (API ≤ 30) **and** `android:dataExtractionRules` (API 31+, excluding `cloud-backup` and `device-transfer`) |
| **API 33+ (13+)** | Restricted settings for sideloaded apps | Show in-app guidance if user sideloads `directInbox` and Android blocks `READ_SMS` under "Restricted settings" |
| **API 35+ (15+)** | Mandatory edge-to-edge UI & 16 KB page sizes | Use `enableEdgeToEdge()` + proper `WindowInsets` / `Scaffold` padding; verify 16 KB-aligned SQLCipher |
| **API 36+ (16+)** | Predictive back gesture defaults | Clean Compose Navigation back handlers; no silent back interception |

### 3. `READ_SMS` Policy, Flavors & Cross-Flavor Data Movement

| Dimension | `manual` Flavor (Default / Public) | `directInbox` Flavor (Private / Sideloaded) |
| :--- | :--- | :--- |
| **`applicationId`** | `com.paisapilot` | `com.paisapilot.direct` |
| **`READ_SMS` Manifest** | **Absent** | Declared exclusively in `app/src/directInbox/AndroidManifest.xml` |
| **Telephony Hardware Feature** | N/A | Declare `<uses-feature android:name="android.hardware.telephony" android:required="false" />` for tablet/Wi-Fi installs |
| **SMS Query Bytecode** | **Absent** (`NoOpDirectInboxSmsAdapter`) | Present in `app/src/directInbox/java/` |
| **`INTERNET` Permission** | **`tools:node="remove"`** in `src/main/AndroidManifest.xml` + CI check | **`tools:node="remove"`** + CI check |
| **Google Play Distribution** | **Policy-compliant** | **Not Play-eligible** without default SMS/Assistant handler exemption |
| **Scope Boundary** | Manual paste/entry only | Classic **SMS only** (does **not** see alerts delivered solely via RCS, email, or WhatsApp) |

> **Cross-Flavor Migration:** Because `manual` (`com.paisapilot`) and `directInbox` (`com.paisapilot.direct`) have distinct `applicationId`s, Android isolates their databases and Keystore namespaces. Moving history between flavors uses the **portable passphrase-encrypted SAF backup/restore flow** (Section 6).

### 4. Execution Model, SMS Ordering & Lifecycle Safety
- **Default Execution (Core v1):** **Foreground coroutine only** (no `WorkManager`, background SMS receiver, or persistent service in Core v1).
- **Large-Inbox Safety (`ImportBankSmsUseCase`):**
  - Runs on `Dispatchers.IO`, cancellable via coroutine `Job`.
  - Queries `Telephony.Sms.Inbox` ordered by **`DATE ASC` (oldest first)** so original purchases are processed before subsequent reversals/refunds; closes every `Cursor` via `.use { }`.
  - Processes in chunks (**100 messages/chunk**), executing **one `inTransactionResult` per message** so 1 duplicate or malformed row never rolls back valid imports.
  - Enforces `days in 1..365` bound and throttled progress updates (`scanned`, `imported`, `ignored`, `unassignedWarnings`).
  - **Cross-device `_ID` caveat:** `Telephony.Sms._ID` is deterministic on single-device re-scans, whereas restoring SMS onto a new phone typically reassigns `_ID`s (cross-device re-imports may require manual review or fallback matching).
- **Lifecycle & Navigation Privacy:**
  - Feature **`ViewModel(s)`** survive configuration changes.
  - Compose Navigation route arguments pass **opaque IDs only**—never transaction amounts, account suffixes, or sensitive text (keeps them out of `SavedStateHandle` bundles and logs).
  - `onResume` plus an optional foreground midnight delay / `ACTION_DATE_CHANGED` trigger fires `dayTick` against `UserProfile.financialZoneId`.

---

## Part VIII — Privacy & Security Architecture

### 5. At-Rest Database Encryption (**SQLCipher + Android Keystore**)

| Option | Security Posture | Core v1 Decision |
| :--- | :--- | :--- |
| **Plain SQLite** | App sandbox / FBE only; readable on rooted devices or physical dump | Dev/synthetic starter testing **only** |
| **SQLCipher (`net.zetetic:sqlcipher-android`) + Keystore AES-256-GCM wrapped random key** | **AES-256 encrypted DB file at rest** | **★ Adopted for Production Release** |

- **Mandatory `PRAGMA foreign_keys = ON`:**
  - Explicitly enable `PRAGMA foreign_keys = ON` inside `onOpen` / `onConfigure` on **every** SQLCipher/Room connection (critical for all `RESTRICT` FKs and the composite FK from `planned_occurrences` → `schedule_version_snapshots`).
  - Verify `PRAGMA foreign_keys` returns `1` via an automated instrumentation test.
- **Key Wrapping & Memory Hygiene (No Deprecated `EncryptedSharedPreferences`):**
  - Generate a random 32-byte DB passphrase via `SecureRandom` on first launch.
  - Wrap it with an **Android Keystore AES-256-GCM master key** (`setUserAuthenticationRequired(false)` with **TEE fallback**—do **not** require StrongBox unconditionally).
  - Store the wrapped binary blob in **`context.noBackupFilesDir`** (do **not** pull in deprecated `androidx.security:security-crypto` / `EncryptedSharedPreferences`).
  - Pass the unwrapped key to SQLCipher as a **mutable `ByteArray`** and **zeroize it (`fill(0)`) immediately** after initializing the factory (never hold immutable `String` passphrases in heap).
  - **Raw 256-Bit Key Format (`v1.0.0`):** Because the local DB key is already a full-entropy 32-byte `SecureRandom` key (wrapped by Android Keystore AES-256-GCM), `PaisaPilotDatabase.buildEncrypted` passes it in SQLCipher's official raw-key format (`x'<64-hex>'`, zeroizing both the 32-byte and 67-byte ASCII arrays in `finally`), keeping full AES-256-CBC + HMAC-SHA512 encryption while skipping redundant PBKDF2 stretching (`19 ms` / `29 ms` cold open on `SM-S731B`). Portable passphrase backups **retain `PBKDF2-HMAC-SHA256` (`600,000` iterations)**.
- **Keystore Corruption / Recovery:** Catch **`AEADBadTagException`**, **`UnrecoverableKeyException`**, **`GeneralSecurityException`**, and **`KeyPermanentlyInvalidatedException`**. **Never silently wipe the DB**—present a recovery screen offering restore from encrypted backup or explicit user-confirmed **"Wipe & Start Fresh"**.

### 6. Backup Hardening & Portable Encrypted Export/Restore

- **Zero OS Backup & Zero Network:**
  - `android:allowBackup="false"` in `src/main/AndroidManifest.xml`.
  - `android:fullBackupContent` (API ≤ 30) **and** `android:dataExtractionRules` (API 31+, excluding both `cloud-backup` and `device-transfer`) explicitly exclude the DB file and wrapped key blob.
  - `<uses-permission android:name="android.permission.INTERNET" tools:node="remove" />` prevents transitive dependencies from silently introducing network access (verified by CI merged-manifest test).
- **Encrypted Export / Backup Format (Portable Across Devices & Flavors):**
  - **Primary KDF:** **Argon2id** (documented memory/time/parallelism params; OWASP-compliant). Fallback if unavailable: platform **`PBKDF2-HMAC-SHA256` with ≥ 600,000 iterations**.
  - **Cipher:** **AES-256-GCM** with random 16-byte salt, random 12-byte IV, authenticated tag.
  - **Header AAD Binding:** Envelope header (`formatVersion`, `schemaVersion`, `kdf`, `kdfParams`, `salt`, `iv`) is bound as **Additional Authenticated Data (AAD)** so metadata tampering fails authentication immediately.
  - **Export Scope:** Unencrypted CSV/JSON export is **out of scope for Core v1** (deferred post-v1.0 behind an explicit risk prompt).
  - **Restore Contract (Zero Plaintext On Flash):** Decrypt strictly in memory or into a **temporary SQLCipher-encrypted staging DB** (never plaintext JSON on disk). Run **`PRAGMA foreign_key_check`** + domain invariant validation before atomically swapping, then reset/re-bind the live DB handle and `StateFlow` snapshots.
  - **Passphrase Warning:** Clearly warn users that a **forgotten backup passphrase cannot be recovered** (local-only, zero server).

### 7. App Lock, Screen Protection & Atomic "Wipe All Data"

- **Optional Biometric / Device-Credential App Lock:**
  - API 30+: `BIOMETRIC_STRONG | DEVICE_CREDENTIAL` (or `BIOMETRIC_WEAK | DEVICE_CREDENTIAL`).
  - API 26–29: **`BIOMETRIC_WEAK | DEVICE_CREDENTIAL`** or `setDeviceCredentialAllowed(true)` (avoids `IllegalArgumentException`).
  - Pre-check `BiometricManager.canAuthenticate(...)` before enabling so users with `BIOMETRIC_ERROR_NONE_ENROLLED` cannot lock themselves out.
- **`FLAG_SECURE` (Default: ON):** Blocks screenshots and masks financial balances in the Recents thumbnail.
- **Atomic "Wipe All Data" Sequence (Strict Order):**
  1. Two-step user confirmation (+ biometric/device credential if App Lock is enabled; guarded by touch-obscured check).
  2. **Cancel any active `ImportBankSmsUseCase` coroutine `Job` first** (prevents mid-wipe crash or DB recreation).
  3. Clear all in-memory `StateFlow` snapshots immediately.
  4. Close Room/SQLCipher instance.
  5. Delete `paisapilot.db` + `-wal` + `-shm` + **`-journal`** files, any temp restore-staging files, and the wrapped DB key blob in `noBackupFilesDir`.
  6. Delete the Android Keystore alias and clear Preferences/DataStore (App Lock timeout, `FLAG_SECURE`, onboarding flag).
  7. Reset navigation stack to clean Onboarding state.

### 8. Calibrated Threat Model (`T-1` – `T-10`)

| # | Threat | Vector / Attack | Severity | Mitigation |
| :---: | :--- | :--- | :---: | :--- |
| **T-1** | **Offline / Locked-Device Extraction** | Lost/stolen locked device or physical forensic dump *(Note: `setUserAuthenticationRequired(false)` means SQLCipher does **not** stop an active root attacker extracting the unwrapped key while the app runs)* | High | SQLCipher AES-256 DB at rest + Keystore-wrapped `ByteArray` key + optional Biometric App Lock |
| **T-2** | **Cloud / ADB / D2D Backup Leakage** | OS auto-backup or device-to-device transfer | High | `allowBackup="false"` + `fullBackupContent` (API ≤ 30) + `dataExtractionRules` (API 31+) |
| **T-3** | **Sensitive Log / Crash / `toString()` Leakage** | SMS text, account hints, amounts leaked via Logcat or Kotlin auto-generated **`data class.toString()`** / exception messages | High | Strip debug logs in release; override/redact `toString()` on sensitive models; opaque route IDs only |
| **T-4** | **Network Exfiltration** | Compromised transitive library or telemetry upload | High | `INTERNET` `tools:node="remove"` + CI merged-manifest assertion |
| **T-5** | **SMS Spoofing / ReDoS** | Phishing SMS from 10-digit personal number or crafted input stalling regexes | Medium | Sender-ID header heuristic check + **hard ~2,000-char body-length cap** before regex evaluation + confidence/review UI |
| **T-6** | **Clipboard Paste Exposure** | Manual SMS paste remaining in clipboard | Medium | Privacy tip + one-tap clear-clipboard after parse; parse strictly in memory |
| **T-7** | **Shoulder-Surfing / Recents Thumbnail** | Viewing unlocked screen or app-switcher preview | Medium | `FLAG_SECURE` (default ON) + optional hide-balances toggle |
| **T-8** | **Tampered / Corrupted Backup Restore** | Modified header/payload injected to corrupt ledger | Medium | Argon2id / PBKDF2-600k + AES-256-GCM with **header AAD** + encrypted staging DB + `PRAGMA foreign_key_check` |
| **T-9** | **Overlay / Tapjacking on Destructive Actions** | Malicious overlay tricking user into wiping DB or restoring backup | Medium | Apply `filterTouchesWhenObscured` (or equivalent touch-obscured check) on `Wipe All Data`, `Restore Backup`, and confirmation dialogs |
| **T-10** | **Debuggable Build Exposure** | Real financial data inspected via ADB `run-as` | Medium | Explicitly restrict real personal financial data to **release-signed builds (`android:debuggable="false"`)** |

---

## Step 5 Review Checklist (**FROZEN**)

- [x] P0 fixes applied: `PRAGMA foreign_keys = ON` + `ByteArray` zeroize, `BiometricPrompt` API 26–29 branch + enrollment guard, Keystore AES-256-GCM blob in `noBackupFilesDir` (no deprecated `EncryptedSharedPreferences`), Argon2id / PBKDF2-600k + header AAD + encrypted staging DB.
- [x] P1 tightenings applied: 16 KB page alignment & R8 keep rules, clean Room `v1` Core v2.0 baseline, `DATE ASC` SMS cursor + `_ID` cross-device caveat + `android.hardware.telephony` optional, cross-flavor migration note, ordered `Wipe All Data` + `-journal`, `INTERNET tools:node="remove"`, opaque nav route IDs.
- [x] P2 calibrations applied: `T-1` root-attacker caveat, `T-3` `data class.toString()` rule, `T-5` sender heuristic + 2,000-char cap, `T-9` tapjacking, `T-10` release-only guidance, `ViewModel(s)`, `ACTION_DATE_CHANGED`.
- [x] **Step 5 frozen** → proceed to **Step 6** (sync remaining handbook chapters, UI/UX, QA & Exit Gate to Core R&D v2.0).
