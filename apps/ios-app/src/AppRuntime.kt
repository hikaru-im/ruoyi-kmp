import im.hikaru.ruoyi.client.di.IosClientRuntime
import im.hikaru.ruoyi.client.di.initializeIosKoin

private var clientRuntime: IosClientRuntime? = null

fun initializeIosClient(): IosClientRuntime = clientRuntime ?: initializeIosKoin().also {
    clientRuntime = it
}
