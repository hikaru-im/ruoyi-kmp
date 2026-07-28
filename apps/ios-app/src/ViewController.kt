import androidx.compose.ui.window.ComposeUIViewController
import im.hikaru.ruoyi.client.app.RuoYiApp
import platform.UIKit.UIViewController

fun ViewController(): UIViewController {
    initializeIosClient()
    return ComposeUIViewController { RuoYiApp() }
}
