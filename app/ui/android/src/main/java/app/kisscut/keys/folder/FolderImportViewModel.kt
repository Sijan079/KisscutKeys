package app.kisscut.keys.folder

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.kisscut.keys.shared.core.folder.FolderImportResult
import app.kisscut.keys.shared.core.folder.FolderScan
import app.kisscut.keys.shared.core.folder.PlannedFolder
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** What the import screen needs from a picked folder; [SafFolderSource] plus the shared importer in the app. */
interface FolderImportBackend {
    suspend fun folderName(): String

    suspend fun scan(onProgress: (Int) -> Unit): FolderScan

    suspend fun import(scan: FolderScan, deleteOriginals: Boolean, onProgress: (Int) -> Unit): FolderImportResult
}

enum class FolderImportPhase { SCANNING, READY, IMPORTING, DONE, ERROR }

data class FolderImportUiState(
    val phase: FolderImportPhase = FolderImportPhase.SCANNING,
    val folderName: String = "",
    /** Images read so far while scanning. */
    val scanned: Int = 0,
    val folders: List<PlannedFolder> = emptyList(),
    val newCount: Int = 0,
    val savedCount: Int = 0,
    val deleteOriginals: Boolean = true,
    /** Files imported so far, of [newCount] + [savedCount]. */
    val imported: Int = 0,
    val result: FolderImportResult? = null,
) {
    /** Nothing to do when nothing is new, unless the saved ones' originals are to be deleted. */
    val canImport: Boolean
        get() = phase == FolderImportPhase.READY && (newCount > 0 || (deleteOriginals && savedCount > 0))
}

/** Import a folder (UI_SPEC): reads the folder, shows what it becomes, imports on confirm. */
class FolderImportViewModel(private val backend: FolderImportBackend) : ViewModel() {
    private val _state = MutableStateFlow(FolderImportUiState())
    val state: StateFlow<FolderImportUiState> = _state.asStateFlow()

    private var scan: FolderScan? = null

    init {
        viewModelScope.launch {
            try {
                _state.update { it.copy(folderName = backend.folderName()) }
                val found = backend.scan { n -> _state.update { it.copy(scanned = n) } }
                scan = found
                _state.update {
                    it.copy(
                        phase = FolderImportPhase.READY,
                        folders = found.folders,
                        newCount = found.newCount,
                        savedCount = found.savedCount,
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(phase = FolderImportPhase.ERROR) }
            }
        }
    }

    fun setDeleteOriginals(on: Boolean) = _state.update { it.copy(deleteOriginals = on) }

    fun import() {
        val found = scan ?: return
        val s = _state.value
        if (!s.canImport) return
        _state.update { it.copy(phase = FolderImportPhase.IMPORTING) }
        viewModelScope.launch {
            try {
                val result = backend.import(found, s.deleteOriginals) { n -> _state.update { it.copy(imported = n) } }
                _state.update { it.copy(phase = FolderImportPhase.DONE, result = result) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(phase = FolderImportPhase.ERROR) }
            }
        }
    }
}
