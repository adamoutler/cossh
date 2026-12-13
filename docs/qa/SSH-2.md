# QA Verification Report: SSH-2

**Ticket:** SSH-2 — Fix stale/unused SSH connections failing to connect until edited and saved  
**Branch:** `feat/SSH-2-stale-connection`

## Root-Cause Summary

1. **Stale `ConnectionState` race on direct tap & service startup (`ConnectionListScreen.kt`, `SshService.kt`)**
   - In `ConnectionListScreen.kt` (`activeCount == 0` branch), tapping a profile started `SshService` and immediately navigated to `TerminalScreen` without calling `ConnectionStateRepository.clearConnectionState(profileId)`.
   - Because `SshService`'s `finally` block intentionally preserves terminal `Error`, `Disconnected`, and `Terminated` states, `TerminalScreen` observed the leftover state from a previous session and showed `ConnectionFailedDialog` or bounced back before `SshService`'s async coroutine finished Keystore/storage initialization and emitted `ConnectionState.Connecting`.
   - **Fix:** Clear stale connection state in `ConnectionListScreen.kt` (both direct-tap and QuickConnect branches) before calling `startForegroundService` and `onConnect`. Also synchronously emit `ConnectionState.Connecting` in `SshService.startSshConnection` before launching the IO coroutine so all entry points (taps, shortcuts, intents) reset stale states immediately.

2. **Missing `host.trim()` and `identity.authType` sync on direct connect (`SshHandshakeCoordinator.kt`, `SshConnectionHandler.kt`, `TelnetConnectionHandler.kt`)**
   - Opening Edit -> Save in `AddEditProfileViewModel` trimmed `host` and synced `authType = selectedIdent.authType`, but connecting directly to an older saved profile passed raw `profile.host` (with potential leading/trailing whitespace) to DNS resolution / TCP connect and did not propagate `identity.authType` onto `effectiveProfile` or into `authenticateClient`.
   - **Fix:** Trim `profile.host.trim()` in `SshHandshakeCoordinator.executeWithConnection` (for port knocking, local DNS resolution, system fallback, TCP connect, and `effectiveProfile`), as well as in `SshConnectionHandler` (jump host direct-tcpip) and `TelnetConnectionHandler`. Propagate `authType = identity.authType` onto `effectiveProfile` and pass `effectiveProfile` to `authenticateClient`.

3. **Metadata-only profile updates silently wiping saved passwords (`SecurityStorageManager.kt`, `ConnectionListViewModel.kt`, `TerminalViewModel.kt`)**
   - `SecurityStorageManager.getAllProfiles()` intentionally omits passwords in memory (`password == null`, per SSH-138).
   - `ConnectionListViewModel.moveProfileInFlatList()` passed those password-less profiles into `SecurityStorageManager.saveProfile()`, which executed `editor.remove("${profile.id}_pwd")` and silently deleted saved passwords whenever profiles were reordered.
   - **Fix:** Added `SecurityStorageManager.updateProfileMetadata(profile: ConnectionProfile)` to persist only JSON metadata without modifying or deleting `"${profile.id}_pwd"`. Updated `ConnectionListViewModel` (`moveProfileInFlatList`, `moveToFolder`) and `TerminalViewModel` (font size, theme, font, cursor style/blink updates) to use `updateProfileMetadata` and scrub hydrated profiles via `clearSensitiveData()`.

4. **Legacy serialized profile resilience (`SecurityStorageManager.kt`)**
   - Replaced default strict `Json` with `Json { ignoreUnknownKeys = true }` so older saved profiles containing removed/legacy JSON keys deserialize cleanly instead of failing with `SerializationException` ("Profile not found"), while still rejecting invalid enum values as verified by existing `IllegalArgumentException` tests.

## Files Modified

### Production Code
- `app/src/main/kotlin/com/adamoutler/ssh/ui/screens/ConnectionListScreen.kt`
- `app/src/main/kotlin/com/adamoutler/ssh/network/SshService.kt`
- `app/src/main/kotlin/com/adamoutler/ssh/network/SshHandshakeCoordinator.kt`
- `app/src/main/kotlin/com/adamoutler/ssh/network/SshConnectionHandler.kt`
- `app/src/main/kotlin/com/adamoutler/ssh/network/TelnetConnectionHandler.kt`
- `app/src/main/kotlin/com/adamoutler/ssh/crypto/SecurityStorageManager.kt`
- `app/src/main/kotlin/com/adamoutler/ssh/ui/screens/ConnectionListViewModel.kt`
- `app/src/main/kotlin/com/adamoutler/ssh/ui/screens/TerminalViewModel.kt`

### Unit Tests Added / Updated
- `app/src/test/kotlin/com/adamoutler/ssh/ui/screens/ConnectionListScreenTest.kt`
  - `testDirectTapClearsStaleErrorConnectionState`
  - `testDirectTapClearsStaleDisconnectedConnectionState`
- `app/src/test/kotlin/com/adamoutler/ssh/network/SshServiceTest.kt`
  - `ACTION_START synchronously resets stale Error state to Connecting`
- `app/src/test/kotlin/com/adamoutler/ssh/network/SshHandshakeCoordinatorTest.kt`
  - `executeWithConnection trims whitespace on host and propagates identity authType`
  - `executeWithConnection trims whitespace on host when useLocalDns is enabled`
- `app/src/test/kotlin/com/adamoutler/ssh/crypto/SecurityStorageManagerTest.kt`
  - `testUpdateProfileMetadata_PreservesSavedPassword`
  - `testUpdateProfileMetadata_RejectsEphemeralProfile`
  - `testGetProfile_IgnoresUnknownLegacyJsonFields`
- `app/src/test/kotlin/com/adamoutler/ssh/ui/screens/ConnectionListViewModelDragDropTest.kt`
  - `testDragAndDropReorderPreservesSavedPasswords`

## Verification & Test Outputs

### Static Analysis (`./gradlew detekt`)
```text
> Task :detekt
163 kotlin files were analyzed.
- 0 number of total code smells
- 0 code smells per 1,000 lloc
```

### Targeted Unit Tests
Command:
```bash
JAVA_HOME=/usr/lib/jvm/java-21-openjdk-arm64 QEMU_LD_PREFIX=/home/adamoutler/Android/x86_64-rootfs \
  ./gradlew :app:testDebugUnitTest \
  --tests "com.adamoutler.ssh.network.SshHandshakeCoordinator*" \
  --tests "com.adamoutler.ssh.crypto.SecurityStorageManager*" \
  --tests "com.adamoutler.ssh.ui.screens.ConnectionList*" \
  --tests "com.adamoutler.ssh.network.SshServiceTest" \
  --tests "com.adamoutler.ssh.ui.screens.TerminalViewModel*"
```

Result: **119 passed, 0 failed, 0 compiler warnings (`BUILD SUCCESSFUL in 39s`)**

New/updated regression tests verified:
```text
SecurityStorageManagerTest > testUpdateProfileMetadata_RejectsEphemeralProfile PASSED
SecurityStorageManagerTest > testUpdateProfileMetadata_PreservesSavedPassword PASSED
SecurityStorageManagerTest > testGetProfile_IgnoresUnknownLegacyJsonFields PASSED
SshHandshakeCoordinatorTest > executeWithConnection trims whitespace on host and propagates identity authType PASSED
SshHandshakeCoordinatorTest > executeWithConnection trims whitespace on host when useLocalDns is enabled PASSED
SshServiceTest > ACTION_START synchronously resets stale Error state to Connecting PASSED
ConnectionListScreenTest > testDirectTapClearsStaleDisconnectedConnectionState PASSED
ConnectionListScreenTest > testDirectTapClearsStaleErrorConnectionState PASSED
ConnectionListViewModelDragDropTest > testDragAndDropReorderPreservesSavedPasswords PASSED
```
