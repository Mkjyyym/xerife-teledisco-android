package tech.xerife.teledisco

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import dagger.hilt.android.AndroidEntryPoint
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import tech.xerife.teledisco.data.prefs.ThemeMode
import tech.xerife.teledisco.tdlib.AuthState
import tech.xerife.teledisco.tdlib.TdLibClientManager
import tech.xerife.teledisco.ui.auth.AuthWizardScreen
import tech.xerife.teledisco.ui.explorer.ExplorerScreen
import tech.xerife.teledisco.ui.home.DashboardScreen
import tech.xerife.teledisco.ui.nav.Routes
import tech.xerife.teledisco.ui.player.MediaPlayerScreen
import tech.xerife.teledisco.ui.settings.SettingsScreen
import tech.xerife.teledisco.ui.theme.TeleDiscoTheme
import tech.xerife.teledisco.ui.transfers.TransfersScreen
import javax.inject.Inject

/** Resolves the start destination and the active theme for the activity. */
@HiltViewModel
class MainViewModel @Inject constructor(
    tdManager: TdLibClientManager,
    settingsRepository: tech.xerife.teledisco.data.prefs.SettingsRepository,
) : ViewModel() {

    val authState: StateFlow<AuthState> = tdManager.authState
        .stateIn(viewModelScope, SharingStarted.Eagerly, tdManager.authState.value)

    val themeMode: StateFlow<ThemeMode> = settingsRepository.settings
        .map { it.themeMode }
        .stateIn(viewModelScope, SharingStarted.Eagerly, ThemeMode.SYSTEM)
}

/**
 * Single-activity shell: Hilt, edge-to-edge, the Compose navigation graph and
 * the bottom bar shown only on the four main destinations.
 */
@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val viewModel: MainViewModel = hiltViewModel()
            val themeMode by viewModel.themeMode.collectAsState()
            TeleDiscoTheme(themeMode = themeMode) {
                TeleDiscoApp(authStateFlow = viewModel.authState)
            }
        }
    }
}

@Composable
fun TeleDiscoApp(authStateFlow: StateFlow<AuthState>) {
    val authState by authStateFlow.collectAsState()

    // Wait for TDLib to report a concrete state before building the graph so a
    // stored session lands directly on the dashboard.
    val startRoute = when (authState) {
        AuthState.Idle -> null
        AuthState.Ready -> Routes.DASHBOARD
        else -> Routes.AUTH
    }

    if (startRoute == null) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator()
        }
        return
    }

    val navController = rememberNavController()

    key(startRoute) {
        val navBackStackEntry by navController.currentBackStackEntryAsState()
        val currentRoute = navBackStackEntry?.destination?.route

        Scaffold(
            bottomBar = {
                if (currentRoute in BOTTOM_BAR_ROUTES) {
                    NavigationBar {
                        bottomBarItems().forEach { (route, iconRes, labelRes) ->
                            NavigationBarItem(
                                selected = currentRoute == route,
                                onClick = { navController.navigateTopLevel(route) },
                                icon = { Icon(imageVector = iconRes, contentDescription = stringResource(labelRes)) },
                                label = { Text(stringResource(labelRes)) },
                            )
                        }
                    }
                }
            },
        ) { padding ->
            Box(modifier = Modifier.fillMaxSize().padding(padding)) {
                NavHost(
                    navController = navController,
                    startDestination = startRoute,
                    modifier = Modifier.fillMaxSize(),
                ) {
                    composable(Routes.AUTH) {
                        AuthWizardScreen(
                            onAuthenticated = {
                                navController.navigate(Routes.DASHBOARD) {
                                    popUpTo(Routes.AUTH) { inclusive = true }
                                }
                            },
                        )
                    }
                    composable(Routes.DASHBOARD) {
                        DashboardScreen(onNavigate = { navController.navigateSingleTop(it) })
                    }
                    composable(Routes.EXPLORER) {
                        ExplorerScreen(
                            onPlay = { fileEntryId ->
                                navController.navigateSingleTop(Routes.player(fileEntryId))
                            },
                        )
                    }
                    composable(Routes.TRANSFERS) { TransfersScreen() }
                    composable(Routes.SETTINGS) {
                        SettingsScreen(onNavigate = { navController.navigateSingleTop(it) })
                    }
                    composable(
                        route = Routes.PLAYER,
                        arguments = listOf(navArgument("fileEntryId") { type = NavType.LongType }),
                    ) { entry ->
                        val fileEntryId = entry.arguments?.getLong("fileEntryId") ?: -1L
                        MediaPlayerScreen(
                            fileEntryId = fileEntryId,
                            onClose = { navController.popBackStack() },
                        )
                    }
                }
            }
        }
    }
}

/** Bottom-bar destinations with their icons and Arabic labels. */
private fun bottomBarItems(): List<Triple<String, androidx.compose.ui.graphics.vector.ImageVector, Int>> = listOf(
    Triple(Routes.DASHBOARD, Icons.Filled.Home, R.string.nav_home),
    Triple(Routes.EXPLORER, Icons.Filled.FolderOpen, R.string.nav_explorer),
    Triple(Routes.TRANSFERS, Icons.Filled.Speed, R.string.nav_transfers),
    Triple(Routes.SETTINGS, Icons.Filled.Settings, R.string.nav_settings),
)

private val BOTTOM_BAR_ROUTES = setOf(
    Routes.DASHBOARD,
    Routes.EXPLORER,
    Routes.TRANSFERS,
    Routes.SETTINGS,
)

/** Top-level navigation: single-top and popping the start destination. */
private fun NavHostController.navigateTopLevel(route: String) {
    navigate(route) {
        popUpTo(graph.findStartDestination().id) { saveState = true }
        launchSingleTop = true
        restoreState = true
    }
}

/** Plain single-top navigation for detail routes (player, auth hand-off). */
private fun NavHostController.navigateSingleTop(route: String) {
    navigate(route) { launchSingleTop = true }
}
