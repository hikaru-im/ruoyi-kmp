package im.hikaru.ruoyi.client.app.navigation

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.ui.NavDisplay
import im.hikaru.ruoyi.client.feature.member.presentation.MemberAddressRoute
import im.hikaru.ruoyi.client.feature.member.presentation.MemberBenefitsRoute
import im.hikaru.ruoyi.client.feature.member.presentation.MemberLevelRoute
import im.hikaru.ruoyi.client.feature.member.presentation.MemberProfileRoute
import im.hikaru.ruoyi.client.feature.member.presentation.auth.MemberAuthRoute
import im.hikaru.ruoyi.client.feature.member.presentation.auth.MemberAuthViewModel

/**
 * 应用主导航显示
 * 使用 Navigation 3 的 NavDisplay + user-owned back stack
 */
@Composable
fun AppNavDisplay(
    backStack: MutableList<AppRoute>,
    authViewModel: MemberAuthViewModel,
    onLogout: () -> Unit,
    modifier: Modifier = Modifier,
) {
    NavDisplay(
        backStack = backStack,
        modifier = modifier,
        onBack = { backStack.removeLastOrNull() },
        entryProvider = entryProvider {
            entry<AppRoute.Auth> {
                MemberAuthRoute(viewModel = authViewModel)
            }

            entry<AppRoute.Profile> {
                MemberProfileRoute(
                    onOpenLevels = { backStack.add(AppRoute.Levels) },
                    onOpenAddresses = { backStack.add(AppRoute.Addresses) },
                    onOpenBenefits = { backStack.add(AppRoute.Benefits) },
                    onLogout = onLogout,
                )
            }

            entry<AppRoute.Levels> {
                MemberLevelRoute(
                    onBack = { backStack.removeLastOrNull() },
                    onLogout = onLogout,
                )
            }

            entry<AppRoute.Addresses> {
                MemberAddressRoute(
                    onBack = { backStack.removeLastOrNull() },
                )
            }

            entry<AppRoute.Benefits> {
                MemberBenefitsRoute(
                    onBack = { backStack.removeLastOrNull() },
                )
            }
        },
    )
}
