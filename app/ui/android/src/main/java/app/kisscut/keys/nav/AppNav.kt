package app.kisscut.keys.nav

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import app.kisscut.keys.common.AddActions
import app.kisscut.keys.collections.CollectionDetailScreen
import app.kisscut.keys.collections.CollectionDetailViewModel
import app.kisscut.keys.collections.CollectionTarget
import app.kisscut.keys.collections.CollectionsScreen
import app.kisscut.keys.collections.CollectionsViewModel
import app.kisscut.keys.common.LibraryBackend
import app.kisscut.keys.common.TopLevel
import app.kisscut.keys.library.LibraryScreen
import app.kisscut.keys.library.LibraryViewModel
import app.kisscut.keys.licenses.LicensesScreen
import app.kisscut.keys.licenses.LicensesViewModel
import app.kisscut.keys.settings.SettingsActions
import app.kisscut.keys.settings.SettingsPage
import app.kisscut.keys.settings.SettingsPages
import app.kisscut.keys.settings.SettingsUiState

object Routes {
    const val LIBRARY = "library"
    const val COLLECTIONS = "collections"
    const val SETTINGS = "settings"
    const val SETTINGS_PAGE = "settings/{page}"
    const val FAVORITES = "favorites"
    const val UNSORTED = "unsorted"
    const val COLLECTION = "collection/{id}"
    const val SETUP = "setup"
    const val LICENSES = "licenses"

    fun of(top: TopLevel) = when (top) {
        TopLevel.LIBRARY -> LIBRARY
        TopLevel.COLLECTIONS -> COLLECTIONS
        TopLevel.SETTINGS -> SETTINGS
    }

    fun of(page: SettingsPage) = if (page == SettingsPage.MAIN) SETTINGS else "settings/" + page.name.lowercase()

    fun of(target: CollectionTarget) = when (target) {
        is CollectionTarget.Collection -> "collection/${target.id}"
        CollectionTarget.Favorites -> FAVORITES
        CollectionTarget.Unsorted -> UNSORTED
    }
}

/**
 * Single-activity navigation (UI_SPEC): Library, Collections, Settings, Inside a collection, and Keyboard
 * setup. [setupScreen] draws the setup screen and calls its argument to leave; [startAtSetup] opens it first.
 */
@Composable
fun AppNav(
    backend: LibraryBackend,
    add: AddActions,
    nav: NavHostController = rememberNavController(),
    startAtSetup: Boolean = false,
    setupScreen: @Composable (onLeave: () -> Unit) -> Unit = {},
    /** The real Settings pages with their view models; tests may leave it out for plain ones. */
    settingsScreen: (@Composable (page: SettingsPage, links: SettingsLinks) -> Unit)? = null,
    /** Each increase opens Settings (the keyboard toolbar's Settings button). */
    settingsRequests: Int = 0,
) {
    fun go(top: TopLevel) = nav.navigate(Routes.of(top)) {
        popUpTo(Routes.LIBRARY) { saveState = true }
        launchSingleTop = true
        restoreState = true
    }

    fun open(target: CollectionTarget) = nav.navigate(Routes.of(target))

    fun toCollectionsRoot() {
        if (!nav.popBackStack(Routes.COLLECTIONS, inclusive = false)) {
            // Opened from elsewhere (no list below): replace the stack with a fresh list.
            nav.navigate(Routes.COLLECTIONS) {
                popUpTo(Routes.LIBRARY)
                launchSingleTop = true
            }
        }
    }

    @Composable
    fun Detail(target: CollectionTarget) {
        val vm = viewModel { CollectionDetailViewModel(backend, target) }
        CollectionDetailScreen(
            vm,
            onBack = { nav.popBackStack() },
            onOpen = ::open,
            onCollectionsRoot = ::toCollectionsRoot,
            // Collections is the active tab here: tapping it returns to the list, not this saved screen.
            onNavigate = { if (it == TopLevel.COLLECTIONS) toCollectionsRoot() else go(it) },
            add = add,
        )
    }

    LaunchedEffect(settingsRequests) {
        if (settingsRequests > 0) go(TopLevel.SETTINGS)
    }

    NavHost(nav, startDestination = if (startAtSetup) Routes.SETUP else Routes.LIBRARY) {
        composable(Routes.LIBRARY) {
            LibraryScreen(viewModel { LibraryViewModel(backend) }, onNavigate = ::go, add = add)
        }
        composable(Routes.COLLECTIONS) {
            CollectionsScreen(
                viewModel { CollectionsViewModel(backend) },
                onOpen = ::open,
                onNavigate = ::go,
                add = add,
            )
        }
        @Composable
        fun Settings(page: SettingsPage) {
            val links = SettingsLinks(
                onNavigate = ::go,
                onKeyboardSetup = { nav.navigate(Routes.SETUP) },
                onLicenses = { nav.navigate(Routes.LICENSES) },
                onOpen = { nav.navigate(Routes.of(it)) },
                onBack = { nav.popBackStack() },
            )
            if (settingsScreen != null) {
                settingsScreen(page, links)
            } else {
                SettingsPages(page, SettingsUiState(), links.into(SettingsActions()), links.onNavigate)
            }
        }
        composable(Routes.SETTINGS) { Settings(SettingsPage.MAIN) }
        composable(Routes.SETTINGS_PAGE, arguments = listOf(navArgument("page") { type = NavType.StringType })) {
            val name = it.arguments?.getString("page").orEmpty()
            Settings(SettingsPage.entries.firstOrNull { p -> Routes.of(p) == "settings/$name" } ?: SettingsPage.MAIN)
        }
        composable(Routes.LICENSES) {
            val assets = LocalContext.current.assets
            val vm = viewModel { LicensesViewModel(LicensesViewModel.assetReader(assets)) }
            val state by vm.state.collectAsState()
            LicensesScreen(state, onOpen = vm::open, onBack = { if (!vm.back()) nav.popBackStack() })
        }
        composable(Routes.SETUP) {
            setupScreen {
                // Leaving goes to the Library, whether setup was the start screen or opened from Settings.
                if (nav.previousBackStackEntry != null) {
                    nav.popBackStack()
                } else {
                    nav.navigate(Routes.LIBRARY) { popUpTo(Routes.SETUP) { inclusive = true } }
                }
            }
        }
        composable(Routes.FAVORITES) { Detail(CollectionTarget.Favorites) }
        composable(Routes.UNSORTED) { Detail(CollectionTarget.Unsorted) }
        composable(Routes.COLLECTION, arguments = listOf(navArgument("id") { type = NavType.LongType })) { entry ->
            Detail(CollectionTarget.Collection(entry.arguments?.getLong("id") ?: 0L))
        }
    }
}

/** Where the Settings pages lead: the tabs, Keyboard setup, the licenses, and between the Settings pages. */
data class SettingsLinks(
    val onNavigate: (TopLevel) -> Unit,
    val onKeyboardSetup: () -> Unit,
    val onLicenses: () -> Unit,
    val onOpen: (SettingsPage) -> Unit,
    val onBack: () -> Unit,
) {
    /** [actions] with these links filled in. */
    fun into(actions: SettingsActions) = actions.copy(
        onKeyboardSetup = onKeyboardSetup,
        onLicenses = onLicenses,
        onOpen = onOpen,
        onBack = onBack,
    )
}
