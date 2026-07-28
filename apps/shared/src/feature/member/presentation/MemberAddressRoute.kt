package im.hikaru.ruoyi.client.feature.member.presentation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.koin.compose.viewmodel.koinViewModel

@Composable
fun MemberAddressRoute(
    onBack: () -> Unit,
    viewModel: MemberAddressViewModel = koinViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    LaunchedEffect(viewModel) {
        viewModel.onAction(MemberAddressUiAction.ScreenStarted)
    }
    MemberAddressScreen(
        state = state,
        onAction = viewModel::onAction,
        onBack = onBack,
    )
}
