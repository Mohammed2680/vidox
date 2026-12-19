package com.example.ui

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.data.local.AppLanguage
import com.example.data.local.PreferencesRepository
import com.example.data.whatsapp.WhatsAppSource
import com.example.data.whatsapp.WhatsAppStatusItem
import com.example.data.whatsapp.WhatsAppStatusRepository
import com.example.data.whatsapp.WhatsAppStatusUiState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

class WhatsAppStatusViewModel(
    private val repository: WhatsAppStatusRepository,
    private val preferencesRepository: PreferencesRepository,
    private val onStatusMessage: (String) -> Unit = {},
    private val onStatusSavedSuccessfully: (Int) -> Unit = {}
) : ViewModel() {

    private val _state = MutableStateFlow(WhatsAppStatusUiState())
    val state: StateFlow<WhatsAppStatusUiState> = _state.asStateFlow()

    val requiresSafPermission: Boolean get() = repository.requiresSafPermission()

    fun buildOpenDocumentTreeIntent(source: WhatsAppSource) =
        repository.buildOpenDocumentTreeIntent(source)

    fun refresh() {
        viewModelScope.launch {
            loadAllInternal()
        }
    }

    fun selectSource(source: WhatsAppSource) {
        if (_state.value.selectedSource == source) return
        _state.update {
            it.copy(
                selectedSource = source,
                selectedIds = emptySet(),
                errorMessage = null
            )
        }
        refresh()
    }

    fun selectTab(showingSaved: Boolean) {
        _state.update {
            it.copy(
                showingSavedTab = showingSaved,
                selectedIds = emptySet()
            )
        }
        refresh()
    }

    fun onFolderTreeSelected(source: WhatsAppSource, treeUri: Uri?) {
        if (treeUri == null) return
        viewModelScope.launch {
            val isBusiness = source == WhatsAppSource.WHATSAPP_BUSINESS
            repository.persistTreePermission(treeUri)
            preferencesRepository.setWhatsAppTreeUri(isBusiness, treeUri.toString())
            _state.update {
                if (isBusiness) {
                    it.copy(whatsappBusinessTreeUri = treeUri.toString(), needsFolderPermission = false)
                } else {
                    it.copy(whatsappTreeUri = treeUri.toString(), needsFolderPermission = false)
                }
            }
            loadAllInternal()
        }
    }

    fun toggleSelect(id: String) {
        _state.update { current ->
            val updated = if (current.selectedIds.contains(id)) {
                current.selectedIds - id
            } else {
                current.selectedIds + id
            }
            current.copy(selectedIds = updated)
        }
    }

    fun clearSelection() {
        _state.update { it.copy(selectedIds = emptySet()) }
    }

    fun saveSingle(item: WhatsAppStatusItem) {
        saveItems(listOf(item))
    }

    fun saveSelected() {
        val ids = _state.value.selectedIds
        if (ids.isEmpty()) return
        val targets = _state.value.availableStatuses.filter { it.id in ids }
        saveItems(targets)
    }

    private fun saveItems(targets: List<WhatsAppStatusItem>) {
        if (targets.isEmpty() || _state.value.isSaving) return
        viewModelScope.launch {
            val isArabic = preferencesRepository.preferencesFlow.first().language == AppLanguage.ARABIC
            _state.update { it.copy(isSaving = true) }
            val result = repository.saveStatuses(targets)
            _state.update { it.copy(isSaving = false, selectedIds = emptySet()) }

            val msg = when {
                result.savedCount > 0 && result.failedCount == 0 -> {
                    onStatusSavedSuccessfully(result.savedCount)
                    if (isArabic) {
                        "تم حفظ ${result.savedCount} حالة في VIDOX/WhatsApp Statuses"
                    } else {
                        "Saved ${result.savedCount} status(es) to VIDOX/WhatsApp Statuses"
                    }
                }
                result.savedCount == 0 && result.skippedDuplicateCount > 0 && result.failedCount == 0 -> {
                    if (isArabic) "الحالات المحددة محفوظة مسبقاً" else "Selected statuses are already saved"
                }
                result.savedCount > 0 -> {
                    onStatusSavedSuccessfully(result.savedCount)
                    if (isArabic) {
                        "تم حفظ ${result.savedCount} وفشل ${result.failedCount}"
                    } else {
                        "Saved ${result.savedCount}, failed ${result.failedCount}"
                    }
                }
                else -> {
                    if (isArabic) {
                        "تعذر حفظ الحالة: ${result.errorMessage.orEmpty()}"
                    } else {
                        "Failed to save status: ${result.errorMessage.orEmpty()}"
                    }
                }
            }
            onStatusMessage(msg)
            loadAllInternal()
        }
    }

    fun deleteSaved(item: WhatsAppStatusItem) {
        viewModelScope.launch {
            val isArabic = preferencesRepository.preferencesFlow.first().language == AppLanguage.ARABIC
            val deleted = repository.deleteSavedStatus(item)
            val msg = if (deleted) {
                if (isArabic) "تم حذف الحالة المحفوظة" else "Saved status deleted"
            } else {
                if (isArabic) "تعذر حذف الحالة" else "Unable to delete status"
            }
            onStatusMessage(msg)
            loadAllInternal()
        }
    }

    private suspend fun loadAllInternal() {
        _state.update { it.copy(isLoading = true, errorMessage = null) }
        val prefs = preferencesRepository.preferencesFlow.first()
        val current = _state.value
        val saved = repository.loadSavedStatuses()
        val savedKeys = saved.map { it.displayName }.toSet()
        val treeUri = if (current.selectedSource == WhatsAppSource.WHATSAPP_BUSINESS) {
            prefs.whatsappBusinessTreeUri
        } else {
            prefs.whatsappTreeUri
        }
        val availableResult = repository.loadAvailableStatuses(
            source = current.selectedSource,
            persistedTreeUri = treeUri,
            savedFileNames = savedKeys
        )
        _state.update {
            it.copy(
                isLoading = false,
                availableStatuses = availableResult.statuses,
                savedStatuses = saved,
                needsFolderPermission = availableResult.needsFolderPermission,
                errorMessage = availableResult.errorMessage,
                whatsappTreeUri = prefs.whatsappTreeUri,
                whatsappBusinessTreeUri = prefs.whatsappBusinessTreeUri
            )
        }
    }

    class Factory(
        private val repository: WhatsAppStatusRepository,
        private val preferencesRepository: PreferencesRepository,
        private val onStatusMessage: (String) -> Unit = {},
        private val onStatusSavedSuccessfully: (Int) -> Unit = {}
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return WhatsAppStatusViewModel(
                repository = repository,
                preferencesRepository = preferencesRepository,
                onStatusMessage = onStatusMessage,
                onStatusSavedSuccessfully = onStatusSavedSuccessfully
            ) as T
        }
    }
}
