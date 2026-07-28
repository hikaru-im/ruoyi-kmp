package im.hikaru.ruoyi.client.feature.member.presentation.auth

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.koin.compose.viewmodel.koinViewModel

@Composable
fun MemberAuthRoute(
    viewModel: MemberAuthViewModel = koinViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    MemberAuthScreen(state = state, onAction = viewModel::onAction)
}
