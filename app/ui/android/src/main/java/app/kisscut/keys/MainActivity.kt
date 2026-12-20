package app.kisscut.keys

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts.OpenDocument
import androidx.activity.result.contract.ActivityResultContracts.OpenDocumentTree
import androidx.activity.viewModels
import androidx.activity.result.contract.ActivityResultContracts.PickMultipleVisualMedia
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.net.toUri
import androidx.core.view.WindowCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import app.kisscut.keys.backup.BackupDialogs
import app.kisscut.keys.backup.BackupViewModel
import app.kisscut.keys.backup.SafBackupFolder
import app.kisscut.keys.common.AddActions
import app.kisscut.keys.common.LocalThumbnails
import app.kisscut.keys.folder.AppFolderImportBackend
import app.kisscut.keys.folder.FolderImportActions
import app.kisscut.keys.folder.FolderImportScreen
import app.kisscut.keys.folder.FolderImportViewModel
import app.kisscut.keys.folder.SafFolderSource
import app.kisscut.keys.nav.AppNav
import app.kisscut.keys.nav.SettingsLinks
import app.kisscut.keys.save.AppSaveBackend
import app.kisscut.keys.save.SaveSheet
import app.kisscut.keys.save.SaveViewModel
import app.kisscut.keys.settings.SettingsActions
import app.kisscut.keys.settings.SettingsPage
import app.kisscut.keys.settings.SettingsPages
import app.kisscut.keys.settings.SettingsViewModel
import app.kisscut.keys.settings.ThemeMode
import app.kisscut.keys.setup.KeyboardSetupScreen
import app.kisscut.keys.setup.KeyboardSetupViewModel
import app.kisscut.keys.setup.SetupAction
import app.kisscut.keys.share.sharedImageUris
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import app.kisscut.keys.ui.theme.StickersTheme

/**
 * Single activity. Also the share target for `ACTION_SEND` / `ACTION_SEND_MULTIPLE` with any image type:
 * a share opens the Save sheet, and Done returns to the app that shared.
 */
class MainActivity : ComponentActivity() {
    /** URIs waiting in the Save sheet; empty = no sheet. */
    private var pending by mutableStateOf<List<String>>(emptyList())
    private var fromShare = false
    private var launchedByShare = false

    /** Bumped on every new Save request, so the same URIs picked again get a fresh ViewModel. */
    private var session by mutableIntStateOf(0)

    /** Bumped each time the keyboard's toolbar asks for the Settings screen ([EXTRA_OPEN_SETTINGS]). */
    private var settingsRequests by mutableIntStateOf(0)

    /** Collection the photo picker was opened from (Add > Photos inside a collection); null = Unsorted. */
    private var pickInto: Long? = null

    /** Where the open Save sheet starts; see [pickInto]. */
    private var saveInto: Long? = null

    private val pickImages = registerForActivityResult(PickMultipleVisualMedia(MAX_PICK)) { uris ->
        if (uris.isNotEmpty()) openSave(uris.map { it.toString() }, fromShare = false, into = pickInto)
    }

    /** The folder being imported (Add > Folder); null = no import screen. */
    private var importFolder by mutableStateOf<String?>(null)

    private val folderImportPicker = registerForActivityResult(OpenDocumentTree()) { uri ->
        if (uri != null) {
            session++
            importFolder = uri.toString()
        }
    }

    private val backups: BackupViewModel by viewModels {
        viewModelFactory {
            initializer {
                val c = (application as App).container
                BackupViewModel(c.packBackend, c.themeStore, c.collections.observeAll()) { progress ->
                    checkNotNull(c.autoBackup.run(force = true, onProgress = progress))
                }
            }
        }
    }

    /** Why the backup folder picker is open: what happens once a folder is picked. */
    private var folderPurpose = FolderPurpose.CHANGE

    /** Settings, Backup and sharing: the folder the automatic backups go to. */
    private val folderPicker = registerForActivityResult(OpenDocumentTree()) { uri ->
        if (uri != null) backupFolderPicked(uri)
    }

    /** Settings "Import a pack". Any file type: packs arrive typed as zip, octet-stream or nothing. */
    private val openPack = registerForActivityResult(OpenDocument()) { uri ->
        uri?.let { backups.import(it.toString()) }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) {
            takeShare(intent)
            launchedByShare = pending.isNotEmpty() || takePack(intent) || takeSettings(intent)
        } else {
            pending = savedInstanceState.getStringArrayList(KEY_PENDING).orEmpty()
            fromShare = savedInstanceState.getBoolean(KEY_FROM_SHARE)
            session = savedInstanceState.getInt(KEY_SESSION)
            folderPurpose = FolderPurpose.entries[savedInstanceState.getInt(KEY_FOLDER_PURPOSE)]
            pickInto = savedInstanceState.getLongOrNull(KEY_PICK_INTO)
            saveInto = savedInstanceState.getLongOrNull(KEY_SAVE_INTO)
            importFolder = savedInstanceState.getString(KEY_IMPORT_FOLDER)
        }
        val container = (application as App).container
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) { backups.shareRequests.collect(::sharePack) }
        }
        setContent {
            val theme by container.themeStore.theme.collectAsState(initial = null)
            val dark = (theme ?: ThemeMode.SYSTEM).isDark(isSystemInDarkTheme())
            // Status and navigation bar icons follow the app theme, not the system one.
            SideEffect {
                WindowCompat.getInsetsController(window, window.decorView).apply {
                    isAppearanceLightStatusBars = !dark
                    isAppearanceLightNavigationBars = !dark
                }
            }
            StickersTheme(dark = dark) {
                val pickPhotos = { into: Long? ->
                    pickInto = into
                    pickImages.launch(PickVisualMediaRequest(PickVisualMedia.ImageOnly))
                }
                val addStickers = { pickPhotos(null) }
                // Keyboard setup opens first until it is finished or skipped, except when a share started us.
                val dismissed by container.setupStore.dismissed.collectAsState(initial = null)
                var startAtSetup by rememberSaveable { mutableStateOf<Boolean?>(null) }
                if (startAtSetup == null) dismissed?.let { startAtSetup = !it && !launchedByShare }
                val start = startAtSetup
                if (start == null || theme == null) {
                    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background))
                } else {
                    CompositionLocalProvider(LocalThumbnails provides container::thumbnailOf) {
                        // The folder import screen covers the app while it is open.
                        Box(Modifier.fillMaxSize()) {
                            // Hidden from TalkBack while the import screen covers it.
                            val hidden = if (importFolder != null) Modifier.clearAndSetSemantics {} else Modifier
                            Box(Modifier.fillMaxSize().then(hidden)) {
                                AppNav(
                                    backend = container.libraryBackend,
                                    add = AddActions(
                                        onPhotos = pickPhotos,
                                        onFolder = { folderImportPicker.launch(null) },
                                    ),
                                    startAtSetup = start,
                                    setupScreen = { leave -> Setup(container, addStickers, leave) },
                                    settingsScreen = { page, links ->
                                        Settings(container, page, links)
                                    },
                                    settingsRequests = settingsRequests,
                                )
                            }
                            importFolder?.let { FolderImport(container, it) }
                        }
                    }
                }
                val uris = pending
                if (uris.isNotEmpty()) {
                    val vm: SaveViewModel = viewModel(
                        key = "save:$session",
                        factory = viewModelFactory {
                            initializer {
                                SaveViewModel(
                                    AppSaveBackend(contentResolver, container.collections, container.importer),
                                    uris,
                                    into = saveInto,
                                )
                            }
                        },
                    )
                    SaveSheet(vm, onFinished = ::finishSave)
                }
                BackupDialogs(backups)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        takeShare(intent)
        takePack(intent)
        takeSettings(intent)
    }

    private fun takeSettings(intent: Intent): Boolean {
        if (!intent.getBooleanExtra(EXTRA_OPEN_SETTINGS, false)) return false
        intent.removeExtra(EXTRA_OPEN_SETTINGS)
        settingsRequests++
        return true
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putStringArrayList(KEY_PENDING, ArrayList(pending))
        outState.putBoolean(KEY_FROM_SHARE, fromShare)
        outState.putInt(KEY_SESSION, session)
        outState.putInt(KEY_FOLDER_PURPOSE, folderPurpose.ordinal)
        pickInto?.let { outState.putLong(KEY_PICK_INTO, it) }
        saveInto?.let { outState.putLong(KEY_SAVE_INTO, it) }
        outState.putString(KEY_IMPORT_FOLDER, importFolder)
    }

    private fun Bundle.getLongOrNull(key: String): Long? = if (containsKey(key)) getLong(key) else null

    private fun takeShare(intent: Intent) {
        val uris = intent.sharedImageUris()
        if (uris.isNotEmpty()) openSave(uris.map { it.toString() }, fromShare = true)
    }

    /** A sticker pack opened from another app (Files, a chat): import it. True when there was one. */
    private fun takePack(intent: Intent): Boolean {
        val uri = intent.data?.takeIf { intent.action == Intent.ACTION_VIEW } ?: return false
        backups.import(uri.toString())
        return true
    }

    private fun sharePack(uri: String) {
        val send = Intent(Intent.ACTION_SEND)
            .setType(PACK_MIME)
            .putExtra(Intent.EXTRA_STREAM, uri.toUri())
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        startActivity(Intent.createChooser(send, null))
    }

    @Composable
    private fun Settings(container: AppContainer, page: SettingsPage, links: SettingsLinks) {
        val vm: SettingsViewModel = viewModel(
            factory = viewModelFactory {
                initializer {
                    SettingsViewModel(
                        container.themeStore,
                        container.keyboardSettingsStore,
                        container.stickers.observeAll().map { it.size },
                        learnedCount = container.learnedWords.words.map { it.known.size },
                        forgetLearned = container.learnedWords::clear,
                        storageBytes = container::storageBytes,
                        autoBackup = container.autoBackupStore,
                        folderOk = container.backupFolder::hasAccess,
                    )
                }
            },
        )
        val state by vm.state.collectAsState()
        SettingsPages(
            page,
            state,
            links.into(
                SettingsActions(
                    onTheme = vm::setTheme,
                    onKeyboard = vm::setKeyboard,
                    onClearLearned = vm::askClearLearned,
                    onConfirmClearLearned = vm::clearLearned,
                    onDismissClearLearned = vm::dismissClearLearned,
                    onAutoBackup = { on ->
                        if (on && !state.backupFolderOk) {
                            pickBackupFolder(FolderPurpose.TURN_ON)
                        } else {
                            vm.setAutoBackup(on)
                        }
                    },
                    onBackupFrequency = vm::setBackupFrequency,
                    onPickBackupFolder = { pickBackupFolder(FolderPurpose.CHANGE) },
                    onBackUpNow = {
                        if (state.backupFolderOk) backups.backUpNow() else pickBackupFolder(FolderPurpose.BACK_UP)
                    },
                    onShare = backups::chooseCollectionToShare,
                    onImport = { openPack.launch(arrayOf("*/*")) },
                ),
            ),
            onNavigate = links.onNavigate,
            version = container.appVersion,
        )
    }

    private fun pickBackupFolder(purpose: FolderPurpose) {
        folderPurpose = purpose
        folderPicker.launch(null)
    }

    /**
     * Keeps access to the picked folder and stores it, giving back the old one. Then turns automatic backup on or
     * backs up, if that is what the picker was opened for.
     */
    private fun backupFolderPicked(uri: Uri) {
        val container = (application as App).container
        val purpose = folderPurpose
        container.backupFolder.keepAccess(uri)
        val folder = uri.toString()
        lifecycleScope.launch {
            var old: String? = null
            container.autoBackupStore.update {
                old = it.folder
                it.withFolder(folder, turnOn = purpose == FolderPurpose.TURN_ON)
            }
            old?.takeIf { it != folder }?.let(container.backupFolder::releaseAccess)
            if (purpose == FolderPurpose.BACK_UP) backups.backUpNow()
        }
    }

    private enum class FolderPurpose { TURN_ON, CHANGE, BACK_UP }

    /** Opens a new Save sheet for [uris]. Shares finish the activity on Done; picks stay in the app. */
    internal fun openSave(uris: List<String>, fromShare: Boolean, into: Long? = null) {
        session++
        pending = uris
        saveInto = into
        this.fromShare = fromShare
    }

    /** Add > Folder: the import screen over the app, for the folder [uri] picked. */
    @Composable
    private fun FolderImport(container: AppContainer, uri: String) {
        val vm: FolderImportViewModel = viewModel(
            key = "folder:$session",
            factory = viewModelFactory {
                initializer {
                    val source = SafFolderSource(contentResolver, uri.toUri())
                    FolderImportViewModel(AppFolderImportBackend(source, container.folderImporter))
                }
            },
        )
        val state by vm.state.collectAsState()
        FolderImportScreen(
            state,
            FolderImportActions(
                onBack = { importFolder = null },
                onChange = { folderImportPicker.launch(null) },
                onDeleteOriginals = vm::setDeleteOriginals,
                onImport = vm::import,
            ),
        )
    }

    @Composable
    private fun Setup(container: AppContainer, addStickers: () -> Unit, leave: () -> Unit) {
        val vm: KeyboardSetupViewModel = viewModel(
            factory = viewModelFactory {
                initializer {
                    KeyboardSetupViewModel(
                        container.keyboardStatus,
                        container.stickers.observeAll().map { it.size },
                        container.setupStore,
                    )
                }
            },
        )
        KeyboardSetupScreen(
            vm,
            onAction = { action ->
                when (action) {
                    SetupAction.OPEN_SETTINGS -> container.keyboardStatus.openSettings()
                    SetupAction.PICK_KEYBOARD -> container.keyboardStatus.showPicker()
                    SetupAction.ADD_STICKERS -> addStickers()
                    SetupAction.DONE -> leave()
                }
            },
            onLeave = leave,
        )
    }

    private fun finishSave() {
        pending = emptyList()
        if (fromShare) finish()
    }

    companion object {
        /** Opens the app on its Settings screen (the keyboard toolbar's Settings button). */
        const val EXTRA_OPEN_SETTINGS = "app.kisscut.keys.OPEN_SETTINGS"

        private const val MAX_PICK = 50

        /** Packs have no registered type; other apps see a generic file. */
        private const val PACK_MIME = SafBackupFolder.PACK_MIME

        private const val KEY_PENDING = "pending_uris"
        private const val KEY_FROM_SHARE = "from_share"
        private const val KEY_SESSION = "save_session"
        private const val KEY_FOLDER_PURPOSE = "backup_folder_purpose"
        private const val KEY_PICK_INTO = "pick_into"
        private const val KEY_SAVE_INTO = "save_into"
        private const val KEY_IMPORT_FOLDER = "import_folder"
    }
}
