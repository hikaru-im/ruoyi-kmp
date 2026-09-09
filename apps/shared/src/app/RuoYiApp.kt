package im.hikaru.ruoyi.client.app

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import im.hikaru.ruoyi.client.app.navigation.AppNavDisplay
import im.hikaru.ruoyi.client.app.navigation.AppRoute
import im.hikaru.ruoyi.client.app.sync.AppSyncIssuesSheet
import im.hikaru.ruoyi.client.app.sync.AppSyncStatusAction
import im.hikaru.ruoyi.client.app.sync.AppSyncStatusBar
import im.hikaru.ruoyi.client.app.sync.AppSyncStatusViewModel
import im.hikaru.ruoyi.client.app.sync.MEMBER_ADDRESS_SYNC_ISSUE_KEY
import im.hikaru.ruoyi.client.app.sync.MEMBER_PROFILE_SYNC_ISSUE_KEY
import im.hikaru.ruoyi.client.app.theme.RuoYiTheme
import im.hikaru.ruoyi.client.feature.member.presentation.auth.MemberAuthUiAction
import im.hikaru.ruoyi.client.feature.member.presentation.auth.MemberAuthViewModel
import im.hikaru.ruoyi.client.core.sync.SyncCoordinator
import org.koin.compose.koinInject
import org.koin.compose.viewmodel.koinViewModel

@Composable
fun RuoYiApp() {
    RuoYiTheme {
        RuoYiAppContent()
    }
}

@Composable
fun RuoYiAppContent() {
    val syncCoordinator: SyncCoordinator = koinInject()
    LaunchedEffect(syncCoordinator) {
        syncCoordinator.start()
    }
    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background,
    ) {
            val authViewModel: MemberAuthViewModel = koinViewModel()
            val authState by authViewModel.uiState.collectAsStateWithLifecycle()
            val syncStatusViewModel: AppSyncStatusViewModel = koinViewModel()
            val syncStatus by syncStatusViewModel.uiState.collectAsStateWithLifecycle()

            val backStack = remember {
                mutableStateListOf(
                    if (authState.session.isAuthenticated) AppRoute.Profile else AppRoute.Auth,
                )
            }

            var showSyncIssues by remember { mutableStateOf(false) }

            LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
                syncStatusViewModel.onAction(AppSyncStatusAction.RequestSync)
            }

            // 登录状态变化时重置导航
            LaunchedEffect(authState.session.isAuthenticated) {
                if (authState.session.isAuthenticated) {
                    // 登录后，清空栈并跳转到 Profile
                    backStack.clear()
                    backStack.add(AppRoute.Profile)
                } else {
                    // 登出后，清空栈并跳转到 Auth
                    backStack.clear()
                    backStack.add(AppRoute.Auth)
                    showSyncIssues = false
                }
            }

            val onLogout = { authViewModel.onAction(MemberAuthUiAction.Logout) }

            Box(modifier = Modifier.fillMaxSize()) {
                Column(modifier = Modifier.fillMaxSize()) {
                    if (authState.session.isAuthenticated) {
                        AppSyncStatusBar(
                            state = syncStatus,
                            onOpenIssues = { showSyncIssues = true },
                            onRequestSync = {
                                syncStatusViewModel.onAction(AppSyncStatusAction.RequestSync)
                            },
                        )
                    }
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                    ) {
                        AppNavDisplay(
                            backStack = backStack,
                            authViewModel = authViewModel,
                            onLogout = onLogout,
                        )
                    }
                }
                if (authState.session.isAuthenticated && showSyncIssues) {
                    AppSyncIssuesSheet(
                        state = syncStatus,
                        onDismiss = { showSyncIssues = false },
                        onOpenIssue = { issueKey ->
                            val route = when (issueKey) {
                                MEMBER_ADDRESS_SYNC_ISSUE_KEY -> AppRoute.Addresses
                                MEMBER_PROFILE_SYNC_ISSUE_KEY -> AppRoute.Profile
                                else -> null
                            }
                            if (route != null) {
                                showSyncIssues = false
                                backStack.add(route)
                            }
                        },
                        onRequestSync = {
                            syncStatusViewModel.onAction(AppSyncStatusAction.RequestSync)
                        },
                    )
                }
            }
    }
}
