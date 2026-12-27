package com.patchrecovery.app.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.patchrecovery.app.domain.ImageType
import com.patchrecovery.app.domain.PatchRepository
import com.patchrecovery.app.domain.PatchResult
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class PatchUiState(
    val selectedUri: Uri? = null,
    val selectedFileName: String? = null,
    val selectedType: ImageType = ImageType.AUTO,
    val isPatching: Boolean = false,
    val currentStep: Int = 0,
    val totalSteps: Int = 6,
    val currentTitle: String = "",
    val logs: List<String> = emptyList(),
    val errorMessage: String? = null,
    val result: PatchResult? = null,
    val vbmetaExportMessage: String? = null
)

class PatchViewModel(application: Application) : AndroidViewModel(application) {

    private val repository = PatchRepository(application)
    private val _uiState = MutableStateFlow(PatchUiState())
    val uiState: StateFlow<PatchUiState> = _uiState.asStateFlow()

    private var activeJob: Job? = null

    fun onFileSelected(uri: Uri?, displayName: String?) {
        _uiState.update {
            it.copy(
                selectedUri = uri,
                selectedFileName = displayName ?: uri?.lastPathSegment,
                errorMessage = null,
                result = null,
                logs = emptyList(),
                currentStep = 0
            )
        }
    }

    fun onImageTypeSelected(type: ImageType) {
        _uiState.update { it.copy(selectedType = type) }
    }

    fun startPatching() {
        val uri = _uiState.value.selectedUri ?: return
        activeJob?.cancel()
        _uiState.update {
            it.copy(
                isPatching = true,
                errorMessage = null,
                result = null,
                logs = emptyList(),
                currentStep = 0,
                vbmetaExportMessage = null
            )
        }

        activeJob = viewModelScope.launch {
            try {
                repository.patchImage(uri, _uiState.value.selectedType).collect { progress ->
                    _uiState.update { state ->
                        state.copy(
                            currentStep = progress.stepIndex,
                            totalSteps = progress.totalSteps,
                            currentTitle = progress.title,
                            logs = state.logs + progress.logLine,
                            result = progress.result ?: state.result
                        )
                    }
                }
                _uiState.update { it.copy(isPatching = false) }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isPatching = false,
                        errorMessage = e.message ?: "Patching failed unexpectedly.",
                        logs = it.logs + "ERROR: ${e.message}"
                    )
                }
            }
        }
    }

    fun cancelPatching() {
        activeJob?.cancel()
        _uiState.update {
            it.copy(
                isPatching = false,
                logs = it.logs + "Cancelled by user."
            )
        }
    }

    fun exportVbmetaDisabled() {
        viewModelScope.launch {
            try {
                val (path, _) = repository.exportVbmetaDisabled()
                _uiState.update {
                    it.copy(vbmetaExportMessage = "Saved vbmeta_disabled_R.tar to $path")
                }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(vbmetaExportMessage = "Failed to export vbmeta: ${e.message}")
                }
            }
        }
    }
}
