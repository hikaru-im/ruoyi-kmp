import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import im.hikaru.ruoyi.client.app.RuoYiApp
import im.hikaru.ruoyi.client.di.initializeJvmKoin

fun main() {
    val clientRuntime = initializeJvmKoin()
    try {
        application {
            Window(onCloseRequest = ::exitApplication) {
                RuoYiApp()
            }
        }
    } finally {
        clientRuntime.shutdown()
    }
}
