package app.held.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import app.held.data.prefs.ThemeMode
import app.held.graph.AppGraph
import app.held.service.ListenerConnection
import app.held.ui.access.PermissionsScreen
import app.held.ui.access.listenerEnabled
import app.held.ui.ai.AiAgentScreen
import app.held.ui.ai.AiAgentViewModel
import app.held.ui.briefing.BriefingScreen
import app.held.ui.briefing.BriefingViewModel
import app.held.ui.components.HeldIcons
import app.held.ui.components.LiveDot
import app.held.ui.insights.InsightsScreen
import app.held.ui.insights.InsightsViewModel
import app.held.ui.library.LibraryScreen
import app.held.ui.library.LibraryViewModel
import app.held.ui.search.SearchScreen
import app.held.ui.search.SearchViewModel
import app.held.ui.settings.SettingsScreen
import app.held.ui.theme.HeldPalette
import app.held.ui.theme.HeldTheme
import app.held.ui.timeline.TimelineScreen
import app.held.ui.timeline.TimelineViewModel
import app.held.ui.todo.TodoScreen
import app.held.ui.todo.TodoViewModel
import kotlinx.coroutines.launch

private data class Tab(val route: String, val label: String, val icon: ImageVector)

private fun heldTabs(): List<Tab> = listOf(
    Tab("timeline", "Timeline", Icons.Filled.Notifications),
    Tab("todos", "To-dos", Icons.Filled.CheckCircle),
    Tab("insights", "Map", HeldIcons.RadarMap),
    Tab("library", "Rules", HeldIcons.BoltRules),
)

@Composable
fun HeldRoot(graph: AppGraph, startRoute: String? = null, routeNonce: Int = 0) {
    val theme by graph.preferences.theme.collectAsStateWithLifecycle(ThemeMode.DARK)
    HeldTheme(theme) {
        val context = LocalContext.current
        var listenerOn by remember { mutableStateOf(context.listenerEnabled()) }
        val lifecycle = LocalLifecycleOwner.current.lifecycle
        DisposableEffect(lifecycle) {
            val observer = LifecycleEventObserver { _, event ->
                if (event == Lifecycle.Event.ON_RESUME) listenerOn = context.listenerEnabled()
            }
            lifecycle.addObserver(observer)
            onDispose { lifecycle.removeObserver(observer) }
        }
        val onboarded by graph.preferences.onboarded.collectAsStateWithLifecycle(false)
        val connected by ListenerConnection.state.collectAsStateWithLifecycle()
        val everConnected by ListenerConnection.everConnected.collectAsStateWithLifecycle()
        LaunchedEffect(connected) {
            if (connected) {
                listenerOn = true
            } else {
                listenerOn = context.listenerEnabled()
            }
        }
        if (!onboarded || !listenerOn) {
            PermissionsScreen(graph = graph, onFinished = {})
        } else {
            Column {
                if (listenerOn && everConnected && !connected) {
                    Surface(
                        color = MaterialTheme.colorScheme.tertiaryContainer,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                "Notification listener disconnected. Reconnect to keep holding alerts.",
                                modifier = Modifier.weight(1f),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onTertiaryContainer,
                            )
                            TextButton(onClick = { ListenerConnection.requestRebind(context) }) {
                                Text("Reconnect")
                            }
                        }
                    }
                }
                val validRoutes = setOf("timeline", "todos", "insights", "insights_flow", "insights_pulse", "insights_people", "briefing", "ai", "library", "search", "settings")
                val resolvedStart = startRoute?.takeIf { it in validRoutes } ?: "timeline"
                HeldScaffold(graph, resolvedStart, routeNonce)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun HeldScaffold(graph: AppGraph, startRoute: String, routeNonce: Int) {
    val nav = rememberNavController()
    val scope = rememberCoroutineScope()
    val tabs = remember { heldTabs() }
    val backStack by nav.currentBackStackEntryAsState()
    val route = backStack?.destination?.route ?: "timeline"
    val focusOn by graph.preferences.focusEnabled.collectAsStateWithLifecycle(false)
    val openTodoCount by graph.todos.observeAttentionCount().collectAsStateWithLifecycle(0)
    val listenerConnected by ListenerConnection.state.collectAsStateWithLifecycle()

    LaunchedEffect(startRoute, routeNonce) {
        if (startRoute != route && startRoute in setOf("timeline", "todos", "insights", "insights_flow", "insights_pulse", "insights_people", "briefing", "ai", "library", "search", "settings")) {
            nav.navigate(startRoute) {
                launchSingleTop = true
            }
        }
    }

    val title = when (route) {
        "todos" -> "Action Queue"
        "insights", "insights_flow", "insights_pulse", "insights_people" -> "Map & Intel"
        "briefing" -> "Catch-Up"
        "ai" -> "Notified AI"
        "library" -> "Rules & Apps"
        "search" -> "Search Vault"
        "settings" -> "Settings"
        "access" -> "Permissions"
        else -> "Notified"
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            val isSubRoute = route !in tabs.map { it.route } && !route.startsWith("insights_")
            TopAppBar(
                navigationIcon = {
                    if (isSubRoute) {
                        IconButton(onClick = {
                            if (!nav.popBackStack()) {
                                nav.navigate("timeline") { launchSingleTop = true }
                            }
                        }) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                        }
                    }
                },
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (route == "timeline") {
                            Image(
                                painter = painterResource(id = app.held.R.drawable.ic_notified_mark),
                                contentDescription = "Notified logo",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .size(28.dp)
                                    .clip(RoundedCornerShape(8.dp)),
                            )
                        }
                        Text(title, style = MaterialTheme.typography.headlineSmall)
                        if (route == "timeline") {
                            LiveDot(
                                color = if (listenerConnected) HeldPalette.Sage else HeldPalette.Amber,
                                size = 7.dp,
                            )
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                    titleContentColor = MaterialTheme.colorScheme.onBackground,
                ),
                actions = {
                    // 1-tap Shift / Driving Focus pill right in top bar
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = if (focusOn) HeldPalette.Sage.copy(alpha = 0.22f) else MaterialTheme.colorScheme.surfaceContainerHigh,
                        border = BorderStroke(
                            1.dp,
                            if (focusOn) HeldPalette.Sage.copy(alpha = 0.65f) else MaterialTheme.colorScheme.outlineVariant,
                        ),
                        modifier = Modifier
                            .padding(end = 4.dp)
                            .clickable {
                                scope.launch { graph.focus.toggle(triggerSource = "TOPBAR") }
                            },
                    ) {
                        Row(
                            Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            Icon(
                                HeldIcons.DriveShift,
                                contentDescription = "Toggle Shift Mode",
                                tint = if (focusOn) HeldPalette.Sage else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(14.dp),
                            )
                            Text(
                                if (focusOn) "Shift ON" else "Shift",
                                style = MaterialTheme.typography.labelMedium,
                                color = if (focusOn) HeldPalette.Sage else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    if (route != "ai") {
                        IconButton(onClick = { nav.navigate("ai") { launchSingleTop = true } }) {
                            Icon(HeldIcons.AiSpark, contentDescription = "Notified AI", tint = HeldPalette.Amber, modifier = Modifier.size(21.dp))
                        }
                    }
                    if (route != "search") {
                        IconButton(onClick = { nav.navigate("search") }) {
                            Icon(Icons.Filled.Search, contentDescription = "Search")
                        }
                    }
                    if (route != "settings") {
                        IconButton(onClick = { nav.navigate("settings") }) {
                            Icon(Icons.Filled.Settings, contentDescription = "Settings")
                        }
                    }
                },
            )
        },
        bottomBar = {
            if (route in tabs.map { it.route } || route.startsWith("insights_")) {
                NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainer) {
                    tabs.forEach { tab ->
                        NavigationBarItem(
                            selected = route == tab.route || (tab.route == "insights" && route.startsWith("insights_")),
                            onClick = {
                                nav.navigate(tab.route) {
                                    popUpTo(nav.graph.findStartDestination().id) { saveState = true }
                                    launchSingleTop = true
                                    restoreState = true
                                }
                            },
                            icon = {
                                if (tab.route == "todos" && openTodoCount > 0) {
                                    BadgedBox(
                                        badge = {
                                            Badge(containerColor = HeldPalette.Amber, contentColor = MaterialTheme.colorScheme.onPrimary) {
                                                Text(if (openTodoCount > 99) "99+" else "$openTodoCount")
                                            }
                                        },
                                    ) {
                                        Icon(tab.icon, contentDescription = tab.label, modifier = Modifier.size(22.dp))
                                    }
                                } else {
                                    Icon(tab.icon, contentDescription = tab.label, modifier = Modifier.size(22.dp))
                                }
                            },
                            label = { Text(tab.label, style = MaterialTheme.typography.labelSmall) },
                        )
                    }
                }
            }
        },
    ) { padding ->
        NavHost(nav, startDestination = startRoute, modifier = Modifier.padding(padding)) {
            composable("timeline") {
                val vm: TimelineViewModel = viewModel(factory = TimelineViewModel.factory(graph))
                val state by vm.state.collectAsStateWithLifecycle()
                TimelineScreen(state, vm, onOpenBriefing = { nav.navigate("briefing") })
            }
            composable("briefing") {
                val vm: BriefingViewModel = viewModel(factory = BriefingViewModel.factory(graph))
                val state by vm.state.collectAsStateWithLifecycle()
                BriefingScreen(
                    state,
                    vm,
                    onDone = { nav.popBackStack() },
                    onOpenAi = { nav.navigate("ai") { launchSingleTop = true } },
                )
            }
            composable("todos") {
                val vm: TodoViewModel = viewModel(factory = TodoViewModel.factory(graph))
                val state by vm.state.collectAsStateWithLifecycle()
                TodoScreen(state, vm, onOpenAi = { nav.navigate("ai") { launchSingleTop = true } })
            }
            composable("ai") {
                val vm: AiAgentViewModel = viewModel(factory = AiAgentViewModel.factory(graph))
                AiAgentScreen(graph, vm)
            }
            composable("insights") {
                val vm: InsightsViewModel = viewModel(factory = InsightsViewModel.factory(graph))
                val state by vm.state.collectAsStateWithLifecycle()
                InsightsScreen(
                    state = state,
                    vm = vm,
                    onJumpToTimeline = { pkg, tag ->
                        graph.packageName.value = pkg
                        graph.tagId.value = tag
                        nav.navigate("timeline") {
                            popUpTo(nav.graph.findStartDestination().id) { saveState = true }
                            launchSingleTop = true
                            restoreState = true
                        }
                    },
                )
            }
            composable("insights_flow") {
                val vm: InsightsViewModel = viewModel(factory = InsightsViewModel.factory(graph))
                val state by vm.state.collectAsStateWithLifecycle()
                InsightsScreen(
                    state = state,
                    vm = vm,
                    initialMapTab = 1,
                    onJumpToTimeline = { pkg, tag ->
                        graph.packageName.value = pkg
                        graph.tagId.value = tag
                        nav.navigate("timeline") {
                            popUpTo(nav.graph.findStartDestination().id) { saveState = true }
                            launchSingleTop = true
                            restoreState = true
                        }
                    },
                )
            }
            composable("insights_pulse") {
                val vm: InsightsViewModel = viewModel(factory = InsightsViewModel.factory(graph))
                val state by vm.state.collectAsStateWithLifecycle()
                InsightsScreen(
                    state = state,
                    vm = vm,
                    initialMapTab = 2,
                    onJumpToTimeline = { pkg, tag ->
                        graph.packageName.value = pkg
                        graph.tagId.value = tag
                        nav.navigate("timeline") {
                            popUpTo(nav.graph.findStartDestination().id) { saveState = true }
                            launchSingleTop = true
                            restoreState = true
                        }
                    },
                )
            }
            composable("insights_people") {
                val vm: InsightsViewModel = viewModel(factory = InsightsViewModel.factory(graph))
                val state by vm.state.collectAsStateWithLifecycle()
                InsightsScreen(
                    state = state,
                    vm = vm,
                    initialMapTab = 3,
                    onJumpToTimeline = { pkg, tag ->
                        graph.packageName.value = pkg
                        graph.tagId.value = tag
                        nav.navigate("timeline") {
                            popUpTo(nav.graph.findStartDestination().id) { saveState = true }
                            launchSingleTop = true
                            restoreState = true
                        }
                    },
                )
            }
            composable("library") {
                val vm: LibraryViewModel = viewModel(factory = LibraryViewModel.factory(graph))
                val state by vm.state.collectAsStateWithLifecycle()
                LibraryScreen(state, vm, onOpenAi = { nav.navigate("ai") { launchSingleTop = true } })
            }
            composable("search") {
                val vm: SearchViewModel = viewModel(factory = SearchViewModel.factory(graph))
                val query by vm.query.collectAsStateWithLifecycle()
                val parsed by vm.parsedQuery.collectAsStateWithLifecycle()
                val rows by vm.results.collectAsStateWithLifecycle()
                SearchScreen(
                    query,
                    parsed,
                    rows,
                    vm::setQuery,
                    vm::open,
                    vm::saveQueryAsRule,
                    onOpenAi = { nav.navigate("ai") { launchSingleTop = true } },
                )
            }
            composable("access") { PermissionsScreen(graph, onFinished = { nav.popBackStack() }) }
            composable("settings") {
                SettingsScreen(
                    graph = graph,
                    onOpenAccess = { nav.navigate("access") },
                    onOpenAi = { nav.navigate("ai") { launchSingleTop = true } },
                )
            }
        }
    }
}
