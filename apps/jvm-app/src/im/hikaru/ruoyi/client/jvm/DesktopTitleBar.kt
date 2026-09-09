package im.hikaru.ruoyi.client.jvm

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.material3.ColorScheme
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import org.jetbrains.jewel.intui.window.styling.dark
import org.jetbrains.jewel.intui.window.styling.defaults
import org.jetbrains.jewel.intui.window.styling.light
import org.jetbrains.jewel.window.TitleBarScope
import org.jetbrains.jewel.window.styling.TitleBarColors
import org.jetbrains.jewel.window.styling.TitleBarMetrics
import org.jetbrains.jewel.window.styling.TitleBarStyle

private val desktopTitleBarHeight = 36.dp
private val desktopTitleBarButtonSize = DpSize(36.dp, 36.dp)

@Composable
fun TitleBarScope.DesktopTitleBarContent() {
    Row(
        modifier = Modifier
            .align(Alignment.Start)
            .fillMaxWidth()
            .height(desktopTitleBarHeight)
            .padding(start = 4.dp, end = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {}
}

@Composable
fun desktopTitleBarStyle(colorScheme: ColorScheme, useDark: Boolean): TitleBarStyle {
    // The title bar is part of the app canvas, so it must share the same
    // background token as the root Material surface instead of drawing a
    // separate panel with an outline separator.
    val backgroundColor = colorScheme.background
    val contentColor = colorScheme.onSurface
    val hoverBackground = colorScheme.surfaceVariant
    val pressedBackground = colorScheme.surfaceVariant
    val colors = if (useDark) {
        TitleBarColors.dark(
            backgroundColor = backgroundColor,
            inactiveBackground = backgroundColor,
            contentColor = contentColor,
            borderColor = backgroundColor,
            iconButtonHoveredBackground = hoverBackground,
            iconButtonPressedBackground = pressedBackground,
            dropdownHoveredBackground = hoverBackground,
            dropdownPressedBackground = pressedBackground,
        )
    } else {
        TitleBarColors.light(
            backgroundColor = backgroundColor,
            inactiveBackground = backgroundColor,
            contentColor = contentColor,
            borderColor = backgroundColor,
            iconButtonHoveredBackground = hoverBackground,
            iconButtonPressedBackground = pressedBackground,
            dropdownHoveredBackground = hoverBackground,
            dropdownPressedBackground = pressedBackground,
        )
    }
    val metrics = TitleBarMetrics.defaults(
        height = desktopTitleBarHeight,
        titlePaneButtonSize = desktopTitleBarButtonSize,
    )

    return if (useDark) TitleBarStyle.dark(colors = colors, metrics = metrics)
    else TitleBarStyle.light(colors = colors, metrics = metrics)
}
