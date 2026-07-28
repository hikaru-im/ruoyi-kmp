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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import im.hikaru.ruoyi.client.app.sync.AppSyncIssuesSheet
import im.hikaru.ruoyi.client.app.sync.AppSyncStatusAction
import im.hikaru.ruoyi.client.app.sync.AppSyncStatusBar
import im.hikaru.ruoyi.client.app.sync.AppSyncStatusViewModel
import im.hikaru.ruoyi.client.app.sync.MEMBER_ADDRESS_SYNC_ISSUE_KEY
import im.hikaru.ruoyi.client.app.sync.MEMBER_PROFILE_SYNC_ISSUE_KEY
import im.hikaru.ruoyi.client.app.sync.MEMBER_SIGN_IN_SYNC_ISSUE_KEY
import im.hikaru.ruoyi.client.feature.member.presentation.MemberLevelRoute
import im.hikaru.ruoyi.client.feature.member.presentation.MemberAddressRoute
import im.hikaru.ruoyi.client.feature.member.presentation.MemberProfileRoute
import im.hikaru.ruoyi.client.feature.member.presentation.MemberBenefitsRoute
import im.hikaru.ruoyi.client.feature.member.presentation.auth.MemberAuthRoute
import im.hikaru.ruoyi.client.feature.member.presentation.auth.MemberAuthUiAction
import im.hikaru.ruoyi.client.feature.member.presentation.auth.MemberAuthViewModel
import im.hikaru.ruoyi.client.core.sync.SyncCoordinator
import org.koin.compose.koinInject
import org.koin.compose.viewmodel.koinViewModel

@Composable
fun RuoYiApp() {
    val syncCoordinator: SyncCoordinator = koinInject()
    LaunchedEffect(syncCoordinator) {
        syncCoordinator.start()
    }
    MaterialTheme {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = MaterialTheme.colorScheme.background,
        ) {
            val authViewModel: MemberAuthViewModel = koinViewModel()
            val authState by authViewModel.uiState.collectAsStateWithLifecycle()
            val syncStatusViewModel: AppSyncStatusViewModel = koinViewModel()
            val syncStatus by syncStatusViewModel.uiState.collectAsStateWithLifecycle()
            var destination by remember { mutableStateOf(MemberDestination.Profile) }
            var showSyncIssues by remember { mutableStateOf(false) }
            LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
                syncStatusViewModel.onAction(AppSyncStatusAction.RequestSync)
            }
            LaunchedEffect(authState.session.isAuthenticated) {
                if (!authState.session.isAuthenticated) {
                    destination = MemberDestination.Profile
                    showSyncIssues = false
                }
            }
            if (authState.session.isAuthenticated) {
                val onLogout = { authViewModel.onAction(MemberAuthUiAction.Logout) }
                Box(modifier = Modifier.fillMaxSize()) {
                    Column(modifier = Modifier.fillMaxSize()) {
                        AppSyncStatusBar(
                            state = syncStatus,
                            onOpenIssues = { showSyncIssues = true },
                            onRequestSync = {
                                syncStatusViewModel.onAction(AppSyncStatusAction.RequestSync)
                            },
                        )
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f),
                        ) {
                            when (destination) {
                                MemberDestination.Profile -> MemberProfileRoute(
                                    onOpenLevels = { destination = MemberDestination.Levels },
                                    onOpenAddresses = { destination = MemberDestination.Addresses },
                                    onOpenBenefits = { destination = MemberDestination.Benefits },
                                    onLogout = onLogout,
                                )

                                MemberDestination.Levels -> MemberLevelRoute(
                                    onBack = { destination = MemberDestination.Profile },
                                    onLogout = onLogout,
                                )

                                MemberDestination.Addresses -> MemberAddressRoute(
                                    onBack = { destination = MemberDestination.Profile },
                                )

                                MemberDestination.Benefits -> MemberBenefitsRoute(
                                    onBack = { destination = MemberDestination.Profile },
                                )
                            }
                        }
                    }
                    if (showSyncIssues) {
                        AppSyncIssuesSheet(
                            state = syncStatus,
                            onDismiss = { showSyncIssues = false },
                            onOpenIssue = { issueKey ->
                                val issueDestination = when (issueKey) {
                                    MEMBER_ADDRESS_SYNC_ISSUE_KEY -> MemberDestination.Addresses
                                    MEMBER_PROFILE_SYNC_ISSUE_KEY -> MemberDestination.Profile
                                    MEMBER_SIGN_IN_SYNC_ISSUE_KEY -> MemberDestination.Benefits
                                    else -> null
                                }
                                if (issueDestination != null) {
                                    showSyncIssues = false
                                    destination = issueDestination
                                }
                            },
                            onRequestSync = {
                                syncStatusViewModel.onAction(AppSyncStatusAction.RequestSync)
                            },
                        )
                    }
                }
            } else {
                MemberAuthRoute(viewModel = authViewModel)
            }
        }
    }
}

private enum class MemberDestination {
    Profile,
    Levels,
    Addresses,
    Benefits,
}
