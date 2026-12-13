# QA Evidence Report: SSH-3

## Ticket Summary
**Ticket:** SSH-3 — Open terminal soft keyboard and extra keys button bar by default on connection open  
**Branch:** `feat/SSH-3-keyboard-default`  
**Requirement:** When opening a connection, the soft keyboard and extra keys button bar should be up by default (`terminalInputState = 1`), while still allowing single-tap toggling (`1 <-> 0`) during the session unless Fixed (`2`) mode is configured.

## Implementation Summary
1. **`app/src/main/kotlin/com/adamoutler/ssh/data/ConnectionProfile.kt`**
   - Changed default `terminalInputState` from `0` to `1` so newly created connection profiles default to keyboard + extra keys visible on open.
2. **`app/src/main/kotlin/com/adamoutler/ssh/ui/screens/AddEditProfileViewModel.kt`**
   - Changed default `terminalInputState` from `0` to `1` in both `ProfileFormState` (line 37) and `saveProfile(...)` (line 339).
3. **`app/src/main/kotlin/com/adamoutler/ssh/ui/components/TerminalScreen.kt`**
   - Changed `TerminalScreenContent` default parameter `initialTerminalInputState: Int = 1`.
   - Added `resolveInitialTerminalInputState(profileTerminalInputState, initialTerminalInputState)`:
     - Preserves Fixed mode (`2`) when `profile?.terminalInputState == 2`.
     - Respects explicit `initialTerminalInputState = 0` overrides (used by targeted tests such as `TerminalSnippetInjectionUITest` and `TerminalScreenContentScreenshotTest.terminalScreen_Connected_WithSnippets`).
     - Defaults to `1` (keyboard + extra keys visible, toggleable) on connection open for both new profiles (`1`) and legacy profiles saved with `0`.
   - Added `toggleTerminalInputStateOnSingleTap(currentState)` to cleanly toggle `1 <-> 0` in Standard mode while keeping Fixed (`2`) immutable.
   - Added `showTerminalSoftKeyboard(terminalView, activityWindow)` and `hideTerminalSoftKeyboard(terminalView, activityWindow)` helpers:
     - Calls `terminalView.requestFocus()` and uses `WindowInsetsControllerCompat(activityWindow, terminalView).show/hide(WindowInsetsCompat.Type.ime())` with `InputMethodManager.showSoftInput(terminalView, InputMethodManager.SHOW_IMPLICIT)` / `hideSoftInputFromWindow` fallback.
   - Added `LaunchedEffect(terminalViewRef, showLogOverlay)` that posts to `terminalView.post { ... }` and invokes `showTerminalSoftKeyboard(...)` whenever `terminalViewRef != null && !showLogOverlay && terminalInputState != 0`.
   - Fixed the `window` vs `activityWindow` typo in `onSingleTapUp` by delegating hide/show to `showTerminalSoftKeyboard` and `hideTerminalSoftKeyboard` with `activityWindow`.

## Unit & UI Tests Added / Updated
- **`app/src/test/kotlin/com/adamoutler/ssh/ui/screens/AddEditProfileViewModelTest.kt`**
  - Added `test terminalInputState defaults to 1 in ConnectionProfile and AddEditProfileViewModel` verifying `ConnectionProfile`, `ProfileFormState`, `saveProfile(...)`, and `saveProfileFromState(...)` all default `terminalInputState` to `1`.
- **`app/src/test/kotlin/com/adamoutler/ssh/ui/components/TerminalSettingsIntegrationTest.kt`**
  - Added `testDefaultTerminalInputStateAndResolution` verifying default persisted `terminalInputState == 1` and all resolution cases (`null`, `0`, `1`, `2`, and explicit `initialTerminalInputState = 0`).
- **`app/src/test/kotlin/com/adamoutler/ssh/ui/components/TerminalScreenContentUITest.kt`**
  - Added `testTerminalOpensWithExtraKeysVisibleByDefaultAndShowsIme` verifying `TerminalExtraKeys` (`Esc`, `Tab`) render by default on open, `TerminalView` receives focus, and IME show/hide helpers work with both `WindowInsetsControllerCompat` and `InputMethodManager` fallback.
  - Added `testSingleTapTogglesExtraKeysInStandardModeAndPreservesFixedMode` verifying `1 <-> 0` single-tap toggling, Fixed (`2`) immutability, legacy `terminalInputState = 0` profile opening with extra keys up, and explicit `initialTerminalInputState = 0` hiding extra keys cleanly.

## Paparazzi Screenshot Tests Requiring Re-recording (`amd64` Docker Container)
Because `ConnectionProfile.terminalInputState` and `TerminalScreenContent.initialTerminalInputState` now default to `1` (extra keys bar visible on open), the following Paparazzi screenshot test classes render the extra keys bar on default terminal states and should be re-recorded via `recordPaparazziDebug` after merge:
- `com.adamoutler.ssh.ui.components.TerminalScreenContentScreenshotTest` (all tests except `terminalScreen_Connected_WithSnippets`, which explicitly passes `initialTerminalInputState = 0`)
- `com.adamoutler.ssh.ui.components.TerminalThemeScreenshotTest`
- `com.adamoutler.ssh.ui.components.TerminalScreenResumeScreenshotTest`
- `com.adamoutler.ssh.ui.components.TerminalScreen256ColorScreenshotTest`

## Verification & Test Output

### Targeted Unit Tests
Command:
```bash
JAVA_HOME=/usr/lib/jvm/java-21-openjdk-arm64 QEMU_LD_PREFIX=/home/adamoutler/Android/x86_64-rootfs ./gradlew :app:testDebugUnitTest --tests "com.adamoutler.ssh.ui.components.Terminal*" --tests "com.adamoutler.ssh.ui.screens.AddEditProfileViewModelTest"
```
Result: **BUILD SUCCESSFUL in 16s** (120/120 tests passed, 0 failed, 0 warnings):
- `TerminalScreenContentUITest > testTerminalOpensWithExtraKeysVisibleByDefaultAndShowsIme PASSED`
- `TerminalScreenContentUITest > testSingleTapTogglesExtraKeysInStandardModeAndPreservesFixedMode PASSED`
- `TerminalScreenContentUITest > testTerminalExtraKeysTriggerCallbacks PASSED`
- `TerminalSettingsIntegrationTest > testDefaultTerminalInputStateAndResolution PASSED`
- `TerminalSettingsIntegrationTest > testConnectionCanStartWithButtonBarOpen PASSED`
- `TerminalSettingsIntegrationTest > testConnectionCanStartWithButtonBarClosed PASSED`
- `TerminalSettingsIntegrationTest > testTogglingButtonBarTriggersBackgroundWrite PASSED`
- `AddEditProfileViewModelTest > test terminalInputState defaults to 1 in ConnectionProfile and AddEditProfileViewModel PASSED`
- All remaining `Terminal*` and `AddEditProfileViewModelTest` tests PASSED.

### Static Analysis
- `./gradlew :detekt`: **PASSED** (163 Kotlin files analyzed, 0 code smells).
- `./gradlew :app:lintDebug`: **PASSED** (BUILD SUCCESSFUL in 30s, 0 errors).

## Consolidated Merge & Paparazzi Verification
- Re-recorded Paparazzi snapshots in `linux/amd64` Docker (`docker.gitea.com/runner-images:ubuntu-latest`) for:
  - `TerminalScreenContentScreenshotTest`
  - `TerminalThemeScreenshotTest`
  - `TerminalScreenResumeScreenshotTest`
  - `TerminalScreen256ColorScreenshotTest`
  - Result: `BUILD SUCCESSFUL` (18/18 Paparazzi tests passed).
- Copied default connected terminal snapshot (`com.adamoutler.ssh.ui.components_TerminalScreenContentScreenshotTest_terminalScreen_Connected_Normal.png`) to `docs/qa/SSH-3-terminal-keyboard-default.png` and visually confirmed the extra keys button bar renders by default on connection open.
- Post-merge consolidated checks:
  - `./gradlew :detekt`: PASS (163 files, 0 code smells)
  - `./gradlew :app:lintDebug --no-build-cache --rerun-tasks`: PASS (`BUILD SUCCESSFUL in 51s`)
  - Merged targeted `:app:testDebugUnitTest` across SSH-1, SSH-2, and SSH-3: PASS (`BUILD SUCCESSFUL in 39s`)
