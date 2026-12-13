package com.adamoutler.ssh.ui.screens

import android.app.Application
import android.net.Uri
import com.adamoutler.ssh.backup.BackupManager
import com.adamoutler.ssh.crypto.SecurityStorageManager
import com.adamoutler.ssh.data.ConnectionProfile
import com.adamoutler.ssh.data.IdentityProfile
import com.adamoutler.ssh.openssh.OpenSshConfigParser
import com.adamoutler.ssh.openssh.OpenSshParseResult
import com.adamoutler.ssh.ui.base.BaseAndroidViewModel
import com.adamoutler.ssh.ui.screens.connectionlist.components.ConflictResolutionStrategy
import com.adamoutler.ssh.util.AppLog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext

sealed class ConnectionListItem {
    data class Header(val title: String, val folderId: String?) : ConnectionListItem()
    data class Profile(val profile: ConnectionProfile) : ConnectionListItem()
}

class ConnectionListViewModel(
    application: Application,
    private val storageManager: SecurityStorageManager,
    private val backupManager: BackupManager,
    private val identityStorageManager: com.adamoutler.ssh.crypto.IdentityStorageManager = com.adamoutler.ssh.crypto.IdentityStorageManager(application),
) : BaseAndroidViewModel(application) {

    companion object {
        private const val TAG = "CoSSH:ConnectionListViewModel"
    }

    constructor(application: Application) : this(
        application,
        SecurityStorageManager(application),
        BackupManager(application, SecurityStorageManager(application), com.adamoutler.ssh.crypto.IdentityStorageManager(application)),
        com.adamoutler.ssh.crypto.IdentityStorageManager(application),
    )

    private val _profiles = MutableStateFlow<List<ConnectionProfile>>(emptyList())
    val profiles: StateFlow<List<ConnectionProfile>> = _profiles.asStateFlow()

    private val _identities = MutableStateFlow<List<IdentityProfile>>(emptyList())
    val identities: StateFlow<List<IdentityProfile>> = _identities.asStateFlow()

    private val _groupedProfiles = MutableStateFlow<Map<String?, List<ConnectionProfile>>>(emptyMap())
    val groupedProfiles: StateFlow<Map<String?, List<ConnectionProfile>>> = _groupedProfiles.asStateFlow()

    private val _flatItems = MutableStateFlow<List<ConnectionListItem>>(emptyList())
    val flatItems: StateFlow<List<ConnectionListItem>> = _flatItems.asStateFlow()

    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    init {
        loadProfiles()
    }

    fun loadProfiles() {
        launchWithHandler {
            if (com.adamoutler.ssh.BuildConfig.DEBUG) {
                if (storageManager.getAllProfiles().isEmpty()) {
                    val testProfile = ConnectionProfile(
                        id = "default_test_profile",
                        nickname = "mock.hackedyour.info",
                        host = "mock.hackedyour.info",
                        username = "cossh_tester",
                        authType = com.adamoutler.ssh.data.AuthType.PASSWORD,
                        password = "password".toByteArray(),
                        port = 32222,
                    )
                    storageManager.saveProfile(testProfile)
                } else {
                    val existingDefault = storageManager.getProfile("default_test_profile")
                    if (existingDefault != null && existingDefault.authType == com.adamoutler.ssh.data.AuthType.KEY) {
                        val updatedProfile = existingDefault.copy(
                            username = "cossh_tester",
                            authType = com.adamoutler.ssh.data.AuthType.PASSWORD,
                            password = "password".toByteArray(),
                        )
                        storageManager.saveProfile(updatedProfile)
                    }
                }
            }

            val all = storageManager.getAllProfiles().sortedBy { it.sortOrder }
            val query = _searchQuery.value
            val filtered = if (query.isBlank()) {
                all
            } else {
                all.filter {
                    it.nickname.contains(query, ignoreCase = true) ||
                        it.host.contains(query, ignoreCase = true) ||
                        it.folderId?.contains(query, ignoreCase = true) == true
                }
            }
            _profiles.value = filtered

            val grouped = filtered.groupBy { it.folderId }
            _groupedProfiles.value = grouped

            val defaultGroupName = com.adamoutler.ssh.crypto.SettingsManager(getApplication()).defaultGroupName
            val flatList = mutableListOf<ConnectionListItem>()
            val showHeaders = grouped.size > 1 || grouped.keys.firstOrNull() != null
            grouped.forEach { (folderId, profs) ->
                if (showHeaders) {
                    flatList.add(ConnectionListItem.Header(folderId ?: defaultGroupName, folderId))
                }
                profs.forEach { flatList.add(ConnectionListItem.Profile(it)) }
            }
            _flatItems.value = flatList
            _identities.value = identityStorageManager.getAllIdentities()
        }
    }

    fun updateSearchQuery(query: String) {
        _searchQuery.value = query
        loadProfiles()
    }

    fun moveToFolder(profileId: String, folderId: String?) {
        launchWithHandler {
            val profile = storageManager.getProfile(profileId)
            if (profile != null) {
                try {
                    storageManager.updateProfileMetadata(profile.copy(folderId = folderId))
                } finally {
                    profile.clearSensitiveData()
                }
                loadProfiles()
            }
        }
    }

    fun deleteProfile(profileId: String) {
        launchWithHandler {
            storageManager.deleteProfile(profileId)
            loadProfiles()
        }
    }

    fun moveProfileInFlatList(fromIndex: Int, toIndex: Int) {
        val currentList = _flatItems.value.toMutableList()
        if (fromIndex !in currentList.indices || toIndex !in currentList.indices) return

        val item = currentList[fromIndex]

        if (item is ConnectionListItem.Header) {
            // Find the entire block for this category
            var blockEnd = fromIndex + 1
            while (blockEnd < currentList.size && currentList[blockEnd] is ConnectionListItem.Profile) {
                blockEnd++
            }
            val block = currentList.subList(fromIndex, blockEnd).toList()

            // If dragging within its own block, ignore
            if (toIndex in fromIndex until blockEnd) return

            // Calculate the target index.
            // If dragging down, we want to place the block AFTER the target item.
            // If dragging up, we want to place the block BEFORE the target item.
            var insertIndex = toIndex
            if (toIndex >= blockEnd) {
                // We dragged it down past our own block.
                // We remove our block first, which shifts everything down by block.size.
                insertIndex -= block.size
                // Since we want to drop it AFTER the item we are currently hovering over,
                // and that item just shifted left by block.size, we add 1.
                insertIndex += 1
            }

            currentList.subList(fromIndex, blockEnd).clear()
            currentList.addAll(insertIndex, block)
        } else if (item is ConnectionListItem.Profile) {
            // Avoid dropping a profile before the very first header
            var effectiveToIndex = toIndex
            if (effectiveToIndex == 0 && currentList.firstOrNull() is ConnectionListItem.Header) {
                effectiveToIndex = 1
            }

            currentList.removeAt(fromIndex)
            currentList.add(effectiveToIndex, item)
        }

        _flatItems.value = currentList // Optimistic UI update

        var currentFolderId: String? = null
        val updatedProfiles = mutableListOf<ConnectionProfile>()
        var sortIndex = 0

        for (flatItem in currentList) {
            when (flatItem) {
                is ConnectionListItem.Header -> {
                    currentFolderId = flatItem.folderId
                }

                is ConnectionListItem.Profile -> {
                    val profile = flatItem.profile
                    if (profile.folderId != currentFolderId || profile.sortOrder != sortIndex) {
                        val updated = profile.copy(folderId = currentFolderId, sortOrder = sortIndex)
                        updatedProfiles.add(updated)
                    }
                    sortIndex++
                }
            }
        }

        launchWithHandler(Dispatchers.IO) {
            updatedProfiles.forEach { storageManager.updateProfileMetadata(it) }
            loadProfiles()
        }
    }

    fun exportBackup(uri: Uri, password: CharArray, onComplete: (Boolean) -> Unit) {
        val passCopy = password.copyOf()
        launchWithHandler {
            try {
                AppLog.i(TAG, "Requesting backup export to $uri")
                withContext(Dispatchers.IO) {
                    backupManager.exportBackup(uri, passCopy)
                }
                AppLog.i(TAG, "Backup export completed successfully")
                onComplete(true)
            } catch (e: Exception) {
                AppLog.e(TAG, "Backup export failed: ${e.message}", e)
                onComplete(false)
            } finally {
                passCopy.fill('\u0000')
            }
        }
    }

    fun importBackup(uri: Uri, password: CharArray, onComplete: (Boolean, String?) -> Unit) {
        val passCopy = password.copyOf()
        launchWithHandler {
            try {
                AppLog.i(TAG, "Requesting backup import from $uri")
                val (profilesCount, identitiesCount) = withContext(Dispatchers.IO) {
                    backupManager.importBackup(uri, passCopy)
                }
                loadProfiles()
                AppLog.i(TAG, "Backup import succeeded: $profilesCount profiles and $identitiesCount identities loaded.")
                onComplete(true, "Restored $profilesCount profiles and $identitiesCount identities")
            } catch (e: Exception) {
                AppLog.e(TAG, "Backup import failed: ${e.message}", e)
                val errorReason = when {
                    e is IllegalArgumentException -> e.message ?: "Invalid password or corrupted backup file"
                    e.cause is javax.crypto.AEADBadTagException -> "Incorrect password or corrupted backup file"
                    e is kotlinx.serialization.SerializationException -> "Backup data format incompatible: ${e.message}"
                    else -> e.localizedMessage ?: e.message ?: "Unknown error occurred during import"
                }
                onComplete(false, errorReason)
            } finally {
                passCopy.fill('\u0000')
            }
        }
    }

    fun importBackup(uri: Uri, password: CharArray, onComplete: (Boolean) -> Unit) {
        importBackup(uri, password) { success, _ -> onComplete(success) }
    }

    fun inspectOpenSshConfig(uri: Uri, onResult: (OpenSshParseResult?, List<String>) -> Unit) {
        launchWithHandler(Dispatchers.IO) {
            try {
                val contentResolver = getApplication<Application>().contentResolver
                val inputStream = contentResolver.openInputStream(uri)
                    ?: throw java.io.IOException("Unable to open input stream for $uri")
                val parseResult = inputStream.use { stream ->
                    OpenSshConfigParser.parse(
                        stream,
                        existingIdentities = identityStorageManager.getAllIdentities(),
                        existingProfiles = storageManager.getAllProfiles(),
                    )
                }
                val existingNicknames = storageManager.getAllProfiles().map { it.nickname.lowercase() }.toSet()
                val conflicts = parseResult.profiles
                    .filter { it.nickname.lowercase() in existingNicknames }
                    .map { it.nickname }

                withContext(Dispatchers.Main) {
                    onResult(parseResult, conflicts)
                }
            } catch (e: Exception) {
                AppLog.e(TAG, "Failed to inspect OpenSSH config: ${e.message}", e)
                withContext(Dispatchers.Main) {
                    onResult(null, emptyList())
                }
            }
        }
    }

    fun importOpenSshConfig(
        parsedResult: OpenSshParseResult,
        strategy: ConflictResolutionStrategy,
        onComplete: (Result<OpenSshParseResult>) -> Unit,
    ) {
        launchWithHandler(Dispatchers.IO) {
            try {
                val existingProfiles = storageManager.getAllProfiles()
                val existingNicknames = existingProfiles.map { it.nickname.lowercase() }.toSet()
                val existingMap = existingProfiles.associateBy { it.nickname.lowercase() }

                val imported = mutableListOf<ConnectionProfile>()
                val skipped = parsedResult.skippedHosts.toMutableList()

                for (profile in parsedResult.profiles) {
                    val isConflict = profile.nickname.lowercase() in existingNicknames
                    if (isConflict) {
                        when (strategy) {
                            ConflictResolutionStrategy.SKIP_EXISTING -> {
                                skipped.add(profile.nickname)
                                continue
                            }

                            ConflictResolutionStrategy.RENAME_WITH_SUFFIX -> {
                                val renamed = profile.copy(nickname = "${profile.nickname} (Imported)")
                                storageManager.saveProfile(renamed)
                                imported.add(renamed)
                            }

                            ConflictResolutionStrategy.OVERWRITE -> {
                                val existingId = existingMap[profile.nickname.lowercase()]?.id ?: profile.id
                                val overwritten = profile.copy(id = existingId)
                                storageManager.saveProfile(overwritten)
                                imported.add(overwritten)
                            }
                        }
                    } else {
                        storageManager.saveProfile(profile)
                        imported.add(profile)
                    }
                }

                loadProfiles()
                val finalResult = parsedResult.copy(profiles = imported, skippedHosts = skipped)
                withContext(Dispatchers.Main) {
                    onComplete(Result.success(finalResult))
                }
            } catch (e: Exception) {
                AppLog.e(TAG, "Failed to import OpenSSH config: ${e.message}", e)
                withContext(Dispatchers.Main) {
                    onComplete(Result.failure(e))
                }
            }
        }
    }

    fun saveQuickConnectProfile(profile: ConnectionProfile) {
        launchWithHandler(Dispatchers.IO) {
            val permanentProfile = if (profile.isEphemeral) {
                profile.copy(
                    id = java.util.UUID.randomUUID().toString(),
                    isEphemeral = false,
                )
            } else {
                profile
            }
            storageManager.saveProfile(permanentProfile)
            loadProfiles()
        }
    }
}
