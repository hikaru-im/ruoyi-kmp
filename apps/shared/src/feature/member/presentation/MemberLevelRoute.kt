package im.hikaru.ruoyi.client.feature.member.presentation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.koin.compose.viewmodel.koinViewModel

@Composable
fun MemberLevelRoute(
    onBack: (() -> Unit)? = null,
    onLogout: () -> Unit = {},
    viewModel: MemberLevelViewModel = koinViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    LaunchedEffect(viewModel) {
        viewModel.onAction(MemberLevelUiAction.ScreenStarted)
    }
    MemberLevelScreen(
        state = state,
        onAction = viewModel::onAction,
        onBack = onBack,
        onLogout = onLogout,
    )
}
