package com.stoxsim.app.ui

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.core.view.WindowCompat
import android.app.Activity
import com.stoxsim.app.AppState
import com.stoxsim.app.AppViewModel
import com.stoxsim.app.R

@Composable internal fun StoxSimApp(model: AppViewModel) {
    val state by model.state.collectAsStateWithLifecycle()
    val emailAction by model.emailLinkAction.collectAsStateWithLifecycle()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle, model) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_START) model.foreground(true)
            if (event == Lifecycle.Event.ON_STOP) model.foreground(false)
        }
        lifecycle.addObserver(observer)
        model.foreground(lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED))
        onDispose { lifecycle.removeObserver(observer); model.foreground(false) }
    }
    val context = LocalContext.current
    SideEffect {
        (context as? Activity)?.window?.let { window ->
            WindowCompat.getInsetsController(window, window.decorView).apply {
                isAppearanceLightStatusBars = !state.dark
                isAppearanceLightNavigationBars = !state.dark
            }
        }
    }
    var exportError by remember { mutableStateOf<String?>(null) }
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) try {
            context.contentResolver.openOutputStream(uri)?.use { it.write(state.export.orEmpty().toByteArray(Charsets.UTF_8)) }
                ?: error("No output stream")
            model.exportSaved()
        } catch (_: Exception) { exportError = "Could not save the export. Choose another location and try again." }
    }
    BackHandler(state.user != null && state.screen != "Home") { model.openScreen(parentScreen(state.screen)) }
    StoxSimTheme(state.dark) {
        if (emailAction != null) {
            key(emailAction!!.id) {
                EmailLinkScreen(emailAction!!.action, state.working, state.error, { model.completeEmailLink(it) }, model::dismissEmailLink, model::emailBrowserUrl)
            }
            return@StoxSimTheme
        }
        when {
            state.restoring || state.restoreFailed -> { LaunchScreen(state, model::restore); return@StoxSimTheme }
            state.user == null -> { WelcomeScreen(state, model::authenticate, model::forgot, model::clearMessage,
                google = { name, accepted -> model.googleAuthenticate(context, name, accepted) }); return@StoxSimTheme }
        }
        AppFrame(state, model::openScreen, model::refresh, model::search) {
            LaunchedEffect(state.user?.id, state.screen) {
                if (state.user != null && state.screen in listOf("Home", "Stock", "Orders")) {
                    while (true) {
                        kotlinx.coroutines.delay(15_000)
                        model.refreshJourney()
                    }
                }
            }
            Message(state.error, state.notice)
            FeatureWalkthrough(state, model::openScreen)
            when (state.screen) {
                "Home" -> LearnerHome(state, model)
                "Learn" -> { GuidedJourney(state, model::openScreen, model::onboarding, showLinks = false); LearnHub(state, model::openScreen) }
                "Learner profile" -> LearnerProfileScreen(state, model::saveLearnerProfile)
                "Notifications" -> NotificationsScreen(state, model::notificationRead, model::notificationsReadAll, model::notificationPreference)
                "Reflections" -> ReflectionsScreen(state, model::saveReflection, model::deleteReflection, model::linkStrategyOrder, model::reflectionAssistance, { model.clearData("reflectionAssistance") }, model::reportFinwizAnswer)
                "F&O" -> DerivativesScreen(state.derivatives, state.working, model::derivativeMarket, model::derivativeTicket, model::derivativeBasket, model::derivativeReview, model::derivativeAcknowledge, model::derivativeSubmit, model::derivativeDiscardUncertain, state.error, model, state.user!!.id)
                "Markets" -> MarketsScreen(state, model)
                "Stock" -> StockScreen(state, model)
                "Watchlist" -> WatchlistScreen(state, model)
                "Portfolio" -> PortfolioScreen(state, model)
                "Portfolio analysis" -> PortfolioAnalysisScreen(state, model::history)
                "Orders" -> { OrdersScreen(state, model); TextButton({ model.openScreen("Reflections") }) { Text("Review in strategy journal") } }
                "Explore" -> ExploreScreen(model::openScreen)
                "Scenario Lab" -> ScenarioScreen(state, model)
                "Learning path" -> LearningScreen(state, model)
                "Competitions" -> { CompetitionScreen(state, model); TextButton({ model.openScreen("Campus") }) { Text("Campus competitions") } }
                "Campus" -> CampusScreen(state, model)
                "Finwiz" -> FinwizHub(state, model::openLesson, model::newChat, model::openChat, model::deleteChat, model::openScreen, model::startChatWithQuestion, initialTab = "Chats", stop = model::stopFinwiz, report = model::reportFinwizAnswer)
                "Finwiz lesson" -> FinwizLesson(state, model::markLessonRead, { model.newChat(it) })
                "Finwiz chat" -> FinwizChatScreen(state, model::askChat, { model.newChat() }, model::stopFinwiz, model::reportFinwizAnswer)
                "Account" -> AccountHub(state, model::openScreen, model::changeRegion, model::selectAccount, model::setDark, model::logout)
                "Profile & security" -> SettingsScreen(state, model)
                "Subscriptions" -> SubscriptionScreen(state, model::createSandbox, model::purchase, model::restorePurchases, model::refreshBillingStatus, model::cancelWebsiteRenewal)
                "Rewards" -> RewardsScreen(state, model::createReferralCode, model::openScreen)
                "Wallet" -> WalletScreen(state, model::selectAccount, model::openScreen)
                "Weekly reports" -> ReportsScreen(state, model)
            }
            if (state.export != null) Panel(title = "Your account export") {
                Text("Save your account data as a JSON file to a location you choose.")
                Message(exportError)
                Button({ export.launch("stoxsim-account-export.json") }) { Text("Save export") }
            }
        }
    }
}

internal fun parentScreen(screen: String) = when (screen) {
    "Portfolio analysis" -> "Portfolio"
    "Finwiz lesson", "Finwiz chat" -> "Finwiz"
    "Finwiz" -> "Home"
    "Learning path", "Scenario Lab", "Reflections", "Learn", "Competitions", "Explore" -> "Account"
    "F&O", "Stock", "Watchlist" -> "Markets"
    "Orders" -> "Portfolio"
    "Campus" -> "Competitions"
    "Profile & security", "Subscriptions", "Wallet", "Rewards", "Weekly reports", "Learner profile", "Notifications" -> "Account"
    else -> "Home"
}
internal fun productTab(screen: String) = when (screen) {
    "Markets", "F&O", "Stock", "Watchlist" -> "Markets"
    "Portfolio", "Orders", "Portfolio analysis" -> "Portfolio"
    "Finwiz", "Finwiz chat" -> "Finwiz"
    "Learn", "Finwiz lesson", "Learning path", "Scenario Lab", "Reflections", "Explore", "Competitions", "Campus", "Account", "Profile & security", "Subscriptions", "Wallet", "Rewards", "Weekly reports", "Learner profile", "Notifications" -> "Account"
    else -> "Home"
}

@Composable internal fun AppFrame(state: AppState, navigate: (String) -> Unit, refresh: () -> Unit,
    search: (String) -> Unit = { navigate("Markets") }, content: @Composable ColumnScope.() -> Unit) {
    val signedIn = state.user != null
    val focus = LocalFocusManager.current
    var query by rememberSaveable(state.region, state.user?.email, state.accountId) { mutableStateOf(state.searchQuery) }
    val stockPages = listOf("Markets", "Portfolio", "Orders", "Watchlist")
    val main = stockPages + listOf("Home", "Account")
    val chat = state.screen == "Finwiz chat"
    val finwiz = state.screen in listOf("Finwiz", "Finwiz chat")
    Scaffold(containerColor = MaterialTheme.colorScheme.background, topBar = {
        Column(Modifier.statusBarsPadding().fillMaxWidth()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (signedIn && finwiz) {
                    IconButton({ navigate(parentScreen(state.screen)) }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") }
                    Text(if (chat) "Conversation" else "StoxSim", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
                    if (chat) TextButton({ navigate("Finwiz") }) { Text("History") }
                } else if (signedIn && state.screen == "Portfolio analysis") {
                    IconButton({ navigate("Portfolio") }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") }
                    Text("Portfolio analysis", Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                    IconButton(refresh, enabled = !state.working) { Icon(Icons.Default.Refresh, "Refresh portfolio analysis") }
                } else if (signedIn) {
                    if (state.screen !in main) IconButton({ navigate(parentScreen(state.screen)) }, Modifier.size(48.dp)) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") }
                    OutlinedTextField(query, { query = it.take(100); search(query) }, placeholder = { Text("Search stocks & ETFs", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        singleLine = true, enabled = !state.working, shape = RoundedCornerShape(28.dp), textStyle = MaterialTheme.typography.bodyMedium,
                        colors = OutlinedTextFieldDefaults.colors(unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant,
                            unfocusedContainerColor = MaterialTheme.colorScheme.surface, focusedContainerColor = MaterialTheme.colorScheme.surface),
                        modifier = Modifier.weight(1f).semantics { contentDescription = "Stock and ETF search" },
                        leadingIcon = { IconButton({ focus.clearFocus(); if (query.isBlank()) navigate("Markets") else search(query) }, enabled = !state.working) { Icon(Icons.Default.Search, "Search stocks and ETFs") } },
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search), keyboardActions = KeyboardActions(onSearch = {
                            if (!state.working && query.isNotBlank()) { focus.clearFocus(); search(query) }
                        }))
                    Surface(onClick = { focus.clearFocus(); navigate("Account") }, shape = CircleShape, color = MaterialTheme.colorScheme.surfaceContainerHighest,
                        modifier = Modifier.size(48.dp).semantics { contentDescription = "Account settings" }, border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)) {
                        Box(contentAlignment = Alignment.Center) { Text(state.user?.displayName?.trim()?.take(1)?.uppercase().orEmpty(), color = MaterialTheme.colorScheme.onSurface, fontWeight = FontWeight.Bold) }
                    }
                } else {
                    Image(painterResource(R.drawable.stoxsim_logo), null, Modifier.size(34.dp))
                    Text("StoxSim", color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                }
            }
            if (signedIn && state.screen in stockPages) StocksTabs(state.screen, navigate)
            if (state.working) LinearProgressIndicator(Modifier.fillMaxWidth().height(2.dp))
        }
    }, bottomBar = {
        if (signedIn && !finwiz) Surface(shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)) {
            ProductNavigation(state.screen) { route -> focus.clearFocus(); navigate(route) }

        }
    }) { padding ->
        Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.TopCenter) {
            val base = Modifier.widthIn(max = 640.dp).fillMaxWidth().imePadding()
            Column((if (chat) base.fillMaxSize() else base.verticalScroll(key(state.screen) { rememberScrollState() }))
                .padding(horizontal = 16.dp, vertical = if (chat) 8.dp else 16.dp), verticalArrangement = Arrangement.spacedBy(if (chat || state.screen == "Home") 8.dp else if (state.screen == "Finwiz") 12.dp else 16.dp)) {
                if (signedIn && state.screen !in stockPages && !chat && state.screen !in listOf("Finwiz", "Scenario Lab", "Portfolio analysis", "Reflections")) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        if (state.screen == "Home") Image(painterResource(R.drawable.stoxsim_logo), "StoxSim", Modifier.size(28.dp).padding(end = 4.dp))
                        Text(if (state.screen == "Finwiz lesson") "Learn with Finwiz" else if (state.screen == "Account") "More" else if (state.screen == "Home") "Overview" else state.screen, Modifier.weight(1f), style = MaterialTheme.typography.headlineSmall)
                        IconButton(refresh, enabled = !state.working) { Icon(Icons.Default.Refresh, "Refresh ${state.screen}") }
                    }
                }
                content()
                if (signedIn && !chat) Muted("Educational simulator • No real-money trading")
            }
        }
    }
}
/** Let the navigation grow vertically for accessibility font sizes instead of clipping wrapped labels. */
@Composable private fun ProductNavigation(screen: String, navigate: (String) -> Unit) {
    val items = listOf(
        Triple("Home", "Home", Icons.Default.Home),
        Triple("Markets", "Markets", Icons.Default.Search),
        Triple("Finwiz", "Finwiz AI", Icons.Default.Star),
        Triple("Portfolio", "Portfolio", Icons.AutoMirrored.Filled.List),
        Triple("Account", "More", Icons.Default.MoreVert)
    )
    val labelStyle = MaterialTheme.typography.labelSmall.copy(letterSpacing = 0.sp)
    if (LocalDensity.current.fontScale > 1.3f) {
        Row(Modifier.fillMaxWidth().navigationBarsPadding().height(IntrinsicSize.Min).selectableGroup()) {
            items.forEach { (route, label, icon) ->
                val selected = productTab(screen) == route
                Column(Modifier.weight(when (route) { "Portfolio" -> 1.25f; "Markets" -> 1.1f; "Finwiz" -> 1.1f; "Home" -> 0.8f; else -> 0.75f }).fillMaxHeight().heightIn(min = 80.dp)
                    .selectable(selected = selected, role = Role.Tab, onClick = { navigate(route) })
                    .semantics { contentDescription = "Open $label" }
                    .padding(horizontal = 2.dp, vertical = 6.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.Top)) {
                    if (route == "Finwiz") Surface(shape = CircleShape, color = MaterialTheme.colorScheme.primary, modifier = Modifier.size(36.dp)) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(painterResource(R.drawable.ic_nav_finwiz), null, Modifier.size(23.dp), tint = MaterialTheme.colorScheme.onPrimary)
                        }
                    } else Surface(shape = CircleShape, color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface, modifier = Modifier.size(36.dp)) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(icon, null, Modifier.size(23.dp), tint = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    Text(label, style = labelStyle, textAlign = TextAlign.Center, color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    } else NavigationBar(containerColor = MaterialTheme.colorScheme.surface, tonalElevation = 0.dp) {
        items.forEach { (route, label, icon) -> NavigationBarItem(selected = productTab(screen) == route,
            onClick = { navigate(route) }, modifier = Modifier.semantics { contentDescription = "Open $label" },
            icon = { if (route == "Finwiz") Surface(shape = CircleShape, color = MaterialTheme.colorScheme.primary, modifier = Modifier.size(36.dp)) {
                Box(contentAlignment = Alignment.Center) { Icon(painterResource(R.drawable.ic_nav_finwiz), null, Modifier.size(23.dp), tint = MaterialTheme.colorScheme.onPrimary) }
            } else Icon(icon, null, Modifier.size(23.dp)) },
            colors = NavigationBarItemDefaults.colors(selectedIconColor = MaterialTheme.colorScheme.primary,
                selectedTextColor = MaterialTheme.colorScheme.primary, indicatorColor = MaterialTheme.colorScheme.primaryContainer),
            label = { Text(label, style = labelStyle, textAlign = TextAlign.Center) })
        }
    }
}

@Composable internal fun StocksTabs(screen: String, navigate: (String) -> Unit) {
    val items = listOf("Markets" to "Explore", "Portfolio" to "Holdings", "Orders" to "Orders", "Watchlist" to "Watchlist")
    val index = items.indexOfFirst { it.first == screen }.coerceAtLeast(0)
    val largeText = LocalDensity.current.fontScale > 1.3f
    val rowModifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)
    Row(if (largeText) rowModifier.horizontalScroll(rememberScrollState()) else rowModifier, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        items.forEach { (route, label) ->
            val selected = route == items[index].first
            val itemModifier = if (largeText) Modifier.widthIn(min = 88.dp) else Modifier.weight(1f)
            Surface(itemModifier.heightIn(min = 44.dp).clip(RoundedCornerShape(50)).selectable(selected, role = Role.Tab, onClick = { navigate(route) }),
                shape = RoundedCornerShape(50), color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.background,
                border = BorderStroke(1.dp, if (selected) MaterialTheme.colorScheme.onSurface.copy(alpha = 0.22f) else MaterialTheme.colorScheme.outlineVariant)) {
                Text(label, Modifier.padding(horizontal = if (largeText) 12.dp else 2.dp, vertical = 12.dp), style = MaterialTheme.typography.labelMedium, textAlign = TextAlign.Center, softWrap = !largeText)
            }
        }
    }
}
