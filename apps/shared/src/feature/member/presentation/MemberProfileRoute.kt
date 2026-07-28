package im.hikaru.ruoyi.client.feature.member.presentation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.koin.compose.viewmodel.koinViewModel

@Composable
fun MemberProfileRoute(
    onOpenLevels: () -> Unit,
    onOpenAddresses: () -> Unit,
    onOpenBenefits: () -> Unit,
    onLogout: () -> Unit,
    viewModel: MemberProfileViewModel = koinViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    LaunchedEffect(viewModel) {
        viewModel.onAction(MemberProfileUiAction.ScreenStarted)
    }
    MemberProfileScreen(
        state = state,
        onAction = viewModel::onAction,
        onOpenLevels = onOpenLevels,
        onOpenAddresses = onOpenAddresses,
        onOpenBenefits = onOpenBenefits,
        onLogout = onLogout,
    )
}
