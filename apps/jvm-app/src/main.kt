import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import androidx.compose.ui.unit.dp
import im.hikaru.ruoyi.client.app.RuoYiAppContent
import im.hikaru.ruoyi.client.app.theme.RuoYiTheme
import im.hikaru.ruoyi.client.di.initializeJvmKoin
import im.hikaru.ruoyi.client.jvm.DesktopTitleBarContent
import im.hikaru.ruoyi.client.jvm.desktopTitleBarStyle
import org.jetbrains.jewel.foundation.theme.JewelTheme
import org.jetbrains.jewel.intui.standalone.theme.IntUiTheme
import org.jetbrains.jewel.intui.standalone.theme.darkThemeDefinition
import org.jetbrains.jewel.intui.standalone.theme.lightThemeDefinition
import org.jetbrains.jewel.intui.window.decoratedWindow
import org.jetbrains.jewel.intui.window.styling.dark
import org.jetbrains.jewel.intui.window.styling.light
import org.jetbrains.jewel.ui.ComponentStyling
import org.jetbrains.jewel.window.DecoratedWindow
import org.jetbrains.jewel.window.TitleBar
import org.jetbrains.jewel.window.styling.TitleBarStyle

fun main() {
    val clientRuntime = initializeJvmKoin()
    try {
        application {
            val windowState = rememberWindowState(
                width = 1200.dp,
                height = 800.dp,
            )
            val useDark = isSystemInDarkTheme()

            RuoYiTheme(darkTheme = useDark) {
                IntUiTheme(
                    theme = if (useDark) {
                        JewelTheme.darkThemeDefinition()
                    } else {
                        JewelTheme.lightThemeDefinition()
                    },
                    styling = ComponentStyling.decoratedWindow(
                        titleBarStyle = if (useDark) {
                            TitleBarStyle.dark()
                        } else {
                            TitleBarStyle.light()
                        }
                    ),
                ) {
                    DecoratedWindow(
                        onCloseRequest = ::exitApplication,
                        state = windowState,
                        title = "若依管理系统",
                    ) {
                        TitleBar(style = desktopTitleBarStyle(MaterialTheme.colorScheme, useDark)) {
                            DesktopTitleBarContent()
                        }
                        RuoYiAppContent()
                    }
                }
            }
        }
    } finally {
        clientRuntime.shutdown()
    }
}
