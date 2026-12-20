package app.kisscut.keys.folder

import app.kisscut.keys.shared.core.folder.FileStatus
import app.kisscut.keys.shared.core.folder.FolderFile
import app.kisscut.keys.shared.core.folder.FolderImportResult
import app.kisscut.keys.shared.core.folder.FolderScan
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Before
import org.junit.Test
import java.io.IOException
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class FolderImportViewModelTest {
    private val dispatcher = StandardTestDispatcher()

    private class FakeBackend(var scan: FolderScan) : FolderImportBackend {
        var failScan = false
        var deleteAsked: Boolean? = null

        override suspend fun folderName() = "Telegram stickers"

        override suspend fun scan(onProgress: (Int) -> Unit): FolderScan {
            if (failScan) throw IOException("gone")
            onProgress(scan.files.size)
            return scan
        }

        override suspend fun import(
            scan: FolderScan,
            deleteOriginals: Boolean,
            onProgress: (Int) -> Unit,
        ): FolderImportResult {
            deleteAsked = deleteOriginals
            onProgress(scan.files.size)
            return FolderImportResult(added = scan.newCount, alreadySaved = scan.savedCount, failed = 0, notDeleted = 0)
        }
    }

    private fun file(id: String, status: FileStatus, vararg path: String) =
        FolderFile(id, listOf("Telegram stickers") + path, status)

    @Before
    fun setUp() = Dispatchers.setMain(dispatcher)

    @After
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun scansThenShowsThePlan() = runTest(dispatcher) {
        val backend = FakeBackend(
            FolderScan(
                listOf(
                    file("a", FileStatus.NEW),
                    file("b", FileStatus.NEW, "Cats"),
                    file("c", FileStatus.SAVED, "Cats"),
                ),
            ),
        )
        val vm = FolderImportViewModel(backend)
        assertEquals(FolderImportPhase.SCANNING, vm.state.value.phase)

        advanceUntilIdle()

        with(vm.state.value) {
            assertEquals(FolderImportPhase.READY, phase)
            assertEquals("Telegram stickers", folderName)
            assertEquals(2, newCount)
            assertEquals(1, savedCount)
            assertEquals(listOf("Telegram stickers", "Cats"), folders.map { it.name })
            assertTrue(canImport)
            assertTrue(deleteOriginals)
        }
    }

    @Test
    fun importsWithTheSwitchSettingAndShowsTheResult() = runTest(dispatcher) {
        val backend = FakeBackend(FolderScan(listOf(file("a", FileStatus.NEW))))
        val vm = FolderImportViewModel(backend)
        advanceUntilIdle()

        vm.setDeleteOriginals(false)
        vm.import()
        advanceUntilIdle()

        assertEquals(false, backend.deleteAsked)
        assertEquals(FolderImportPhase.DONE, vm.state.value.phase)
        assertEquals(1, vm.state.value.result?.added)
    }

    @Test
    fun nothingNewOnlyImportsWhenDeletingSavedOriginals() = runTest(dispatcher) {
        val vm = FolderImportViewModel(FakeBackend(FolderScan(listOf(file("a", FileStatus.SAVED)))))
        advanceUntilIdle()
        assertTrue(vm.state.value.canImport)

        vm.setDeleteOriginals(false)

        assertFalse(vm.state.value.canImport)
        vm.import()
        advanceUntilIdle()
        assertEquals(FolderImportPhase.READY, vm.state.value.phase)
    }

    @Test
    fun anUnreadableFolderShowsTheError() = runTest(dispatcher) {
        val backend = FakeBackend(FolderScan(emptyList())).apply { failScan = true }
        val vm = FolderImportViewModel(backend)

        advanceUntilIdle()

        assertEquals(FolderImportPhase.ERROR, vm.state.value.phase)
        assertFalse(vm.state.value.canImport)
    }
}
