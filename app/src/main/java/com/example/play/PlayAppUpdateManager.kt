package com.example.play

import android.app.Activity
import android.content.Context
import android.content.SharedPreferences
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.IntentSenderRequest
import com.google.android.play.core.appupdate.AppUpdateInfo
import com.google.android.play.core.appupdate.AppUpdateManager
import com.google.android.play.core.appupdate.AppUpdateManagerFactory
import com.google.android.play.core.appupdate.AppUpdateOptions
import com.google.android.play.core.install.InstallStateUpdatedListener
import com.google.android.play.core.install.model.AppUpdateType
import com.google.android.play.core.install.model.InstallStatus
import com.google.android.play.core.install.model.UpdateAvailability
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

data class PlayUpdateUiState(
    val isChecking: Boolean = false,
    val isUpdateAvailable: Boolean = false,
    val isDownloadingFlexible: Boolean = false,
    val isUpdateDownloaded: Boolean = false,
    val downloadProgressPercent: Int = 0,
    val availableVersionCode: Int? = null,
    val activeUpdateType: Int? = null,
    val lastErrorMessage: String? = null
)

/**
 * Reusable Google Play In-App Updates manager supporting both Flexible and Immediate flows.
 * Uses [context.packageName] dynamically so it works seamlessly with any application ID
 * (including com.vidox.android).
 */
class PlayAppUpdateManager(
    context: Context,
    private val appUpdateManager: AppUpdateManager = AppUpdateManagerFactory.create(context.applicationContext),
    private val prefs: SharedPreferences = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE),
    private val clockMs: () -> Long = { System.currentTimeMillis() },
    private val promptCooldownMs: Long = DEFAULT_PROMPT_COOLDOWN_MS,
    private val immediatePriorityThreshold: Int = IMMEDIATE_PRIORITY_THRESHOLD,
    private val immediateStalenessDaysThreshold: Int = IMMEDIATE_STALENESS_DAYS_THRESHOLD
) {
    private val appPackageName: String = context.applicationContext.packageName

    private val _state = MutableStateFlow(PlayUpdateUiState())
    val state: StateFlow<PlayUpdateUiState> = _state.asStateFlow()

    private var listenerRegistered = false

    private val installStateListener = InstallStateUpdatedListener { installState ->
        when (installState.installStatus()) {
            InstallStatus.PENDING -> {
                _state.update {
                    it.copy(
                        isDownloadingFlexible = true,
                        isUpdateDownloaded = false,
                        downloadProgressPercent = 0,
                        lastErrorMessage = null
                    )
                }
            }
            InstallStatus.DOWNLOADING -> {
                val total = installState.totalBytesToDownload()
                val downloaded = installState.bytesDownloaded()
                val percent = if (total > 0L) {
                    ((downloaded * 100L) / total).toInt().coerceIn(0, 100)
                } else {
                    0
                }
                _state.update {
                    it.copy(
                        isDownloadingFlexible = true,
                        isUpdateDownloaded = false,
                        downloadProgressPercent = percent
                    )
                }
            }
            InstallStatus.DOWNLOADED -> {
                _state.update {
                    it.copy(
                        isDownloadingFlexible = false,
                        isUpdateDownloaded = true,
                        downloadProgressPercent = 100,
                        lastErrorMessage = null
                    )
                }
            }
            InstallStatus.INSTALLING -> {
                _state.update {
                    it.copy(
                        isDownloadingFlexible = false,
                        isUpdateDownloaded = false
                    )
                }
            }
            InstallStatus.INSTALLED -> {
                _state.update { PlayUpdateUiState() }
            }
            InstallStatus.FAILED, InstallStatus.CANCELED -> {
                _state.update {
                    it.copy(
                        isDownloadingFlexible = false,
                        isUpdateDownloaded = false,
                        activeUpdateType = null
                    )
                }
            }
            else -> Unit
        }
    }

    fun registerListener() {
        if (listenerRegistered) return
        try {
            appUpdateManager.registerListener(installStateListener)
            listenerRegistered = true
        } catch (_: Exception) {
            // Gracefully ignore when Play Core listener cannot bind (e.g., side-loaded / non-Play devices)
        }
    }

    fun unregisterListener() {
        if (!listenerRegistered) return
        try {
            appUpdateManager.unregisterListener(installStateListener)
        } catch (_: Exception) {
        } finally {
            listenerRegistered = false
        }
    }

    fun checkForUpdate(
        launcher: ActivityResultLauncher<IntentSenderRequest>,
        preferredUpdateType: Int? = null,
        ignoreCooldown: Boolean = false
    ) {
        if (appPackageName.isBlank()) return
        if (!ignoreCooldown && isWithinPromptCooldown()) return

        _state.update { it.copy(isChecking = true, lastErrorMessage = null) }
        try {
            appUpdateManager.appUpdateInfo
                .addOnSuccessListener { info ->
                    handleAppUpdateInfo(
                        info = info,
                        launcher = launcher,
                        preferredUpdateType = preferredUpdateType,
                        ignoreCooldown = ignoreCooldown
                    )
                }
                .addOnFailureListener { error ->
                    _state.update {
                        it.copy(
                            isChecking = false,
                            isUpdateAvailable = false,
                            lastErrorMessage = error.localizedMessage
                        )
                    }
                }
        } catch (e: Exception) {
            _state.update {
                it.copy(
                    isChecking = false,
                    isUpdateAvailable = false,
                    lastErrorMessage = e.localizedMessage
                )
            }
        }
    }

    /**
     * Checks on Activity resume whether an Immediate update was interrupted or a Flexible update
     * has finished downloading while the user was away.
     */
    fun resumeUpdateIfNeeded(launcher: ActivityResultLauncher<IntentSenderRequest>) {
        try {
            appUpdateManager.appUpdateInfo
                .addOnSuccessListener { info ->
                    when {
                        info.installStatus() == InstallStatus.DOWNLOADED -> {
                            _state.update {
                                it.copy(
                                    isChecking = false,
                                    isUpdateAvailable = true,
                                    isDownloadingFlexible = false,
                                    isUpdateDownloaded = true,
                                    downloadProgressPercent = 100,
                                    availableVersionCode = info.availableVersionCode()
                                )
                            }
                        }
                        info.updateAvailability() == UpdateAvailability.DEVELOPER_TRIGGERED_UPDATE_IN_PROGRESS -> {
                            startUpdateFlowSafely(info, AppUpdateType.IMMEDIATE, launcher)
                        }
                    }
                }
                .addOnFailureListener {
                    // Gracefully ignore when Play Store is unavailable or offline
                }
        } catch (_: Exception) {
        }
    }

    /**
     * Installs a downloaded Flexible update. Should be invoked after the user confirms restart.
     */
    fun completeFlexibleUpdate(): Boolean {
        return try {
            appUpdateManager.completeUpdate()
            _state.update { it.copy(isUpdateDownloaded = false, isDownloadingFlexible = false) }
            true
        } catch (e: Exception) {
            _state.update { it.copy(lastErrorMessage = e.localizedMessage) }
            false
        }
    }

    fun onUpdateFlowResult(resultCode: Int) {
        if (resultCode != Activity.RESULT_OK) {
            // User canceled or flow failed; respect cooldown so we do not repeatedly nag
            recordPromptShown()
            _state.update {
                it.copy(
                    isChecking = false,
                    activeUpdateType = null
                )
            }
        }
    }

    fun dismissDownloadedPrompt() {
        _state.update { it.copy(isUpdateDownloaded = false) }
    }

    internal fun chooseUpdateType(
        info: AppUpdateInfo,
        preferredUpdateType: Int? = null
    ): Int? {
        if (preferredUpdateType != null) {
            return if (info.isUpdateTypeAllowed(preferredUpdateType)) preferredUpdateType else null
        }
        val priority = info.updatePriority()
        val stalenessDays = info.clientVersionStalenessDays() ?: 0
        val shouldPreferImmediate = priority >= immediatePriorityThreshold ||
            stalenessDays >= immediateStalenessDaysThreshold

        return when {
            shouldPreferImmediate && info.isUpdateTypeAllowed(AppUpdateType.IMMEDIATE) -> AppUpdateType.IMMEDIATE
            info.isUpdateTypeAllowed(AppUpdateType.FLEXIBLE) -> AppUpdateType.FLEXIBLE
            info.isUpdateTypeAllowed(AppUpdateType.IMMEDIATE) -> AppUpdateType.IMMEDIATE
            else -> null
        }
    }

    internal fun isWithinPromptCooldown(): Boolean {
        val lastPromptMs = prefs.getLong(KEY_LAST_PROMPT_MS, 0L)
        if (lastPromptMs <= 0L) return false
        return (clockMs() - lastPromptMs) < promptCooldownMs
    }

    private fun recordPromptShown() {
        prefs.edit().putLong(KEY_LAST_PROMPT_MS, clockMs()).apply()
    }

    private fun handleAppUpdateInfo(
        info: AppUpdateInfo,
        launcher: ActivityResultLauncher<IntentSenderRequest>,
        preferredUpdateType: Int?,
        ignoreCooldown: Boolean
    ) {
        if (info.installStatus() == InstallStatus.DOWNLOADED) {
            _state.update {
                it.copy(
                    isChecking = false,
                    isUpdateAvailable = true,
                    isDownloadingFlexible = false,
                    isUpdateDownloaded = true,
                    downloadProgressPercent = 100,
                    availableVersionCode = info.availableVersionCode()
                )
            }
            return
        }

        if (info.updateAvailability() == UpdateAvailability.DEVELOPER_TRIGGERED_UPDATE_IN_PROGRESS) {
            startUpdateFlowSafely(info, AppUpdateType.IMMEDIATE, launcher)
            return
        }

        val isAvailable = info.updateAvailability() == UpdateAvailability.UPDATE_AVAILABLE
        if (!isAvailable) {
            _state.update {
                it.copy(
                    isChecking = false,
                    isUpdateAvailable = false,
                    availableVersionCode = null
                )
            }
            return
        }

        val selectedType = chooseUpdateType(info, preferredUpdateType)
        _state.update {
            it.copy(
                isChecking = false,
                isUpdateAvailable = true,
                availableVersionCode = info.availableVersionCode(),
                activeUpdateType = selectedType
            )
        }

        if (selectedType == null) return
        if (!ignoreCooldown && isWithinPromptCooldown()) return

        startUpdateFlowSafely(info, selectedType, launcher)
    }

    private fun startUpdateFlowSafely(
        info: AppUpdateInfo,
        updateType: Int,
        launcher: ActivityResultLauncher<IntentSenderRequest>
    ) {
        try {
            val options = AppUpdateOptions.newBuilder(updateType).build()
            val started = appUpdateManager.startUpdateFlowForResult(info, launcher, options)
            if (started) {
                recordPromptShown()
                _state.update {
                    it.copy(
                        isChecking = false,
                        activeUpdateType = updateType
                    )
                }
            }
        } catch (e: Exception) {
            _state.update {
                it.copy(
                    isChecking = false,
                    activeUpdateType = null,
                    lastErrorMessage = e.localizedMessage
                )
            }
        }
    }

    companion object {
        private const val PREFS_NAME = "vidox_play_update_prefs"
        private const val KEY_LAST_PROMPT_MS = "last_update_prompt_ms"
        const val DEFAULT_PROMPT_COOLDOWN_MS = 24L * 60L * 60L * 1000L // 24 hours
        const val IMMEDIATE_PRIORITY_THRESHOLD = 4
        const val IMMEDIATE_STALENESS_DAYS_THRESHOLD = 30
    }
}
