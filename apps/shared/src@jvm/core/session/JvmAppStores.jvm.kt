package im.hikaru.ruoyi.client.core.session

import java.io.File
import java.nio.charset.StandardCharsets
import kotlinx.serialization.json.Json

private val sessionJson = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
}

class JvmAppSessionStore(
    private val directory: File,
) : AppSessionStore {
    private val file = File(directory, "member-session.json")

    init {
        directory.mkdirs()
    }

    override fun read(): AppSession? = runCatching {
        if (!file.isFile) return@runCatching null
        sessionJson.decodeFromString<AppSession>(file.readText(StandardCharsets.UTF_8))
    }.getOrNull()

    override fun write(session: AppSession) {
        directory.mkdirs()
        val temporary = File(directory, "member-session.json.tmp")
        temporary.writeText(sessionJson.encodeToString(session), StandardCharsets.UTF_8)
        if (!temporary.renameTo(file)) {
            temporary.copyTo(file, overwrite = true)
            temporary.delete()
        }
        file.setReadable(false, false)
        file.setReadable(true, true)
        file.setWritable(false, false)
        file.setWritable(true, true)
    }

    override fun clear() {
        file.delete()
    }
}

class JvmAppTenantStore(
    private val directory: File,
) : AppTenantStore {
    private val file = File(directory, "tenant-id.txt")

    init {
        directory.mkdirs()
    }

    override fun read(): Long? = runCatching {
        if (!file.isFile) return@runCatching null
        file.readText(StandardCharsets.UTF_8).trim().toLongOrNull()?.takeIf { it > 0L }
    }.getOrNull()

    override fun write(tenantId: Long?) {
        if (tenantId == null) {
            file.delete()
        } else {
            directory.mkdirs()
            file.writeText(tenantId.toString(), StandardCharsets.UTF_8)
        }
    }
}
