# QA Verification Report — SSH-1: Enable Screenshots by Default & Allow User to Disable in Settings

## 1. Summary
Audited every `WindowManager.LayoutParams.FLAG_SECURE` and screenshot-blocking reference across the CoSSH codebase to confirm:
1. **Screenshots are enabled (allowed) by default on app launch** (`FLAG_SECURE` is NOT set).
2. **Users can opt-in to disable screenshots via Settings** ("Block Screenshots (FLAG_SECURE)" switch), which applies dynamically at runtime via `SharedPreferences.OnSharedPreferenceChangeListener` in `MainActivity` and persists across app restarts.
3. **No temporary dialog or lock-screen `DisposableEffect` leaves `FLAG_SECURE` stuck** when `isScreenshotBlockingEnabled` is `false`.

## 2. Full `FLAG_SECURE` Codebase Audit

| File | Lines | Behavior | Audit Verdict |
| :--- | :--- | :--- | :--- |
| `app/src/main/kotlin/com/adamoutler/ssh/crypto/SettingsManager.kt` | 41–42, 138–140 | `KEY_SCREENSHOT_BLOCKING_ENABLED = "is_screenshot_blocking_enabled"`, `DEFAULT_SCREENSHOT_BLOCKING_ENABLED = false`. Persists via `"cossh_settings"` `SharedPreferences`. | **PASS** — Defaults to `false` (screenshots allowed), persists across restarts. |
| `app/src/main/kotlin/com/adamoutler/ssh/MainActivity.kt` | 42–53, 77, 158–185 | `onCreate()` calls `initWindowSecuritySettings(applicationContext)` which calls `updateScreenshotBlocking(settingsManager.isScreenshotBlockingEnabled)` (`clearFlags(FLAG_SECURE)` when `false`, `setFlags(FLAG_SECURE, FLAG_SECURE)` when `true`) and registers a strong `OnSharedPreferenceChangeListener` (unregistered in `onDestroy()`). | **PASS** — No `FLAG_SECURE` on default launch; toggles dynamically at runtime; persists across restarts. |
| `app/src/main/kotlin/com/adamoutler/ssh/ui/screens/SettingsViewModel.kt` | 51, 98, 158–161 | `SettingsUiState.isScreenshotBlockingEnabled` defaults to `false`, initialized from `settingsManager.isScreenshotBlockingEnabled`, updated via `updateScreenshotBlockingEnabled(enabled)`. | **PASS** — State stays synchronized with `SettingsManager`. |
| `app/src/main/kotlin/com/adamoutler/ssh/ui/screens/SettingsScreen.kt` | 142–143, 354–355, 974–985 | Renders `"Block Screenshots (FLAG_SECURE)"` `Switch` (`testTag("ScreenshotBlockingSwitch")`) wired to `uiState.isScreenshotBlockingEnabled` and `viewModel.updateScreenshotBlockingEnabled(it)`. | **PASS** — UI control wired cleanly. |
| `app/src/main/kotlin/com/adamoutler/ssh/ui/screens/SettingsScreen.kt` (`SyncPassphraseDialog`, `RestorePassphraseDialog`) | 180–190, 232–242 | Captures `wasAlreadySecure` before `window?.addFlags(FLAG_SECURE)`; clears `FLAG_SECURE` in `onDispose` if `!wasAlreadySecure`. | **PASS** — Does not leave `FLAG_SECURE` stuck. |
| `app/src/main/kotlin/com/adamoutler/ssh/ui/screens/AppLockScreen.kt` | 45–55 | Captures `wasAlreadySecure` via `view.context.findActivity()?.window` before `addFlags(FLAG_SECURE)`; clears `FLAG_SECURE` in `onDispose` if `!wasAlreadySecure`. | **PASS** — Does not leave `FLAG_SECURE` stuck upon unlock. |
| `app/src/main/kotlin/com/adamoutler/ssh/ui/screens/identity/components/EncryptedKeyPassphraseModal.kt` | 32–42 | Captures `wasAlreadySecure` before `addFlags(FLAG_SECURE)`; clears `FLAG_SECURE` in `onDispose` if `!wasAlreadySecure`. | **PASS** — Does not leave `FLAG_SECURE` stuck upon dismiss. |
| `app/src/main/kotlin/com/adamoutler/ssh/ui/components/PamAuthDialog.kt` | 39–49 | Captures `wasAlreadySecure` before `addFlags(FLAG_SECURE)`; clears `FLAG_SECURE` in `onDispose` if `!wasAlreadySecure`. | **PASS** — Does not leave `FLAG_SECURE` stuck upon dismiss. |
| `app/src/main/kotlin/com/adamoutler/ssh/ui/components/UrlConfirmationBottomSheet.kt` | 73–83 | Captures `wasAlreadySecure` before `addFlags(FLAG_SECURE)`; clears `FLAG_SECURE` in `onDispose` if `!wasAlreadySecure`. | **PASS** — Does not leave `FLAG_SECURE` stuck upon dismiss. |
| `app/src/main/AndroidManifest.xml` | 1–57 | No manifest-level screenshot restriction attributes. | **PASS** — Clean. |

No production bugs were found in the `FLAG_SECURE` lifecycle.

## 3. Changes Made
1. **`app/src/test/kotlin/com/adamoutler/ssh/ui/screens/SettingsViewModelTest.kt`**:
   - Added explicit default assertion `assertFalse("Screenshot blocking should default to false", state.isScreenshotBlockingEnabled)` in `testInitialState()`.
2. **`app/src/main/kotlin/com/adamoutler/ssh/GEMINI.md`**:
   - Updated line 11 to accurately reflect that `MainActivity` applies opt-in `WindowManager.LayoutParams.FLAG_SECURE` controlled by `SettingsManager.isScreenshotBlockingEnabled` (default `false`, screenshots allowed by default).
3. **`docs/qa/SSH-1-settings-screenshots.png`**:
   - Copied verified Paparazzi screenshot from `app/src/test/snapshots/images/com.adamoutler.ssh.ui.screens_SettingsScreenScreenshotTest_screenWithConfigurableSecurityControls.png` (no UI layout changes made).

## 4. Verification Output

### Static Analysis (`detekt`)
Command:
```bash
JAVA_HOME=/usr/lib/jvm/java-21-openjdk-arm64 ./gradlew detekt
```
Result:
```text
163 kotlin files were analyzed.
0 number of total code smells
BUILD SUCCESSFUL in 3s
```

### Targeted Unit Tests
Command:
```bash
JAVA_HOME=/usr/lib/jvm/java-21-openjdk-arm64 QEMU_LD_PREFIX=/home/adamoutler/Android/x86_64-rootfs ./gradlew :app:testDebugUnitTest --tests "com.adamoutler.ssh.ui.screens.SettingsViewModelTest" --tests "com.adamoutler.ssh.security.PreReleaseCryptoAndAppLockHardeningTest" --console=plain
```
Result: **PASS (36/36 tests passed, 0 failed, 0 warnings)**
```text
PreReleaseCryptoAndAppLockHardeningTest > biometric fallback unlocks only when allowHeadlessTestFallback is explicitly enabled PASSED
PreReleaseCryptoAndAppLockHardeningTest > AppLockScreen preserves FLAG_SECURE on dispose if user already enabled screenshot blocking PASSED
PreReleaseCryptoAndAppLockHardeningTest > AppLockManager allowHeadlessTestFallback defaults strictly to false PASSED
PreReleaseCryptoAndAppLockHardeningTest > biometric failure does not unlock when allowHeadlessTestFallback is false PASSED
PreReleaseCryptoAndAppLockHardeningTest > MainActivity applies and clears FLAG_SECURE and filterTouchesWhenObscured dynamically PASSED
PreReleaseCryptoAndAppLockHardeningTest > window FLAG_SECURE is cleanly cleared if window was not secure prior to dialog display PASSED
PreReleaseCryptoAndAppLockHardeningTest > SettingsManager screenshot and obscured touch blocking default to false and persist changes PASSED
PreReleaseCryptoAndAppLockHardeningTest > SshHandshakeCoordinator configures HardwareKeyAuthenticator when keystoreAlias is present PASSED
PreReleaseCryptoAndAppLockHardeningTest > IdentityViewModel preserves keystoreAlias in UI state and saveIdentity PASSED
PreReleaseCryptoAndAppLockHardeningTest > SshHandshakeCoordinator parsePublicKeyFromOpenSsh handles valid and malformed keys safely PASSED
PreReleaseCryptoAndAppLockHardeningTest > AppLockScreen enforces FLAG_SECURE while displayed and restores non-secure state on dispose PASSED
PreReleaseCryptoAndAppLockHardeningTest > window FLAG_SECURE is preserved when already active prior to dialog display PASSED
PreReleaseCryptoAndAppLockHardeningTest > IdentityStorageManager hydrates keystoreAlias from legacy auxiliary entry PASSED
PreReleaseCryptoAndAppLockHardeningTest > IdentityProfile preserves keystoreAlias across serialization and equality PASSED
PreReleaseCryptoAndAppLockHardeningTest > IdentityStorageManager persists and retrieves keystoreAlias PASSED
SettingsViewModelTest > testUpdateDefaultGroupName_emptyString_fallsBackToUncategorized PASSED
SettingsViewModelTest > testPurchaseCloudSync PASSED
SettingsViewModelTest > testUpdateEnableSecurityAuditLog PASSED
SettingsViewModelTest > testUpdateTerminalUrlConfirmationMode PASSED
SettingsViewModelTest > testUpdateVolumeKeysAction PASSED
SettingsViewModelTest > testUpdateTerminalBellHapticEnabled PASSED
SettingsViewModelTest > testAuthenticateGoogleWhenPassphraseIsSet PASSED
SettingsViewModelTest > testShowAndDismissPassphraseDialog PASSED
SettingsViewModelTest > testUpdatePocketDetectionEnabled PASSED
SettingsViewModelTest > testUpdateCursorBlink PASSED
SettingsViewModelTest > testUpdateCursorStyle PASSED
SettingsViewModelTest > testUpdateOverlayTouchBlockingEnabled PASSED
SettingsViewModelTest > testAuthenticateGoogleShowsPassphraseDialogIfNotSet PASSED
SettingsViewModelTest > testInitialState PASSED
SettingsViewModelTest > testUpdateDefaultGroupName PASSED
SettingsViewModelTest > testUpdateBackButtonBehavior PASSED
SettingsViewModelTest > testUpdateClipboardAutoClearSeconds PASSED
SettingsViewModelTest > testUpdatePinchToZoomEnabled PASSED
SettingsViewModelTest > testUpdateEnforceCharBasedInput PASSED
SettingsViewModelTest > testUpdateScreenshotBlockingEnabled PASSED
SettingsViewModelTest > testSavePassphraseAndSync PASSED
BUILD SUCCESSFUL in 1m 33s
```

## 5. Visual Proof
- `docs/qa/SSH-1-settings-screenshots.png` — Shows the Settings screen with the `Block Screenshots (FLAG_SECURE)` toggle off by default.
