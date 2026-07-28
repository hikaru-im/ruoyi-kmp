package im.hikaru.ruoyi.client.core.session

import kotlinx.serialization.json.Json
import platform.Foundation.NSData
import platform.Foundation.NSString
import platform.Foundation.NSUTF8StringEncoding
import platform.Foundation.NSUserDefaults
import platform.Foundation.create
import platform.Security.SecItemAdd
import platform.Security.SecItemCopyMatching
import platform.Security.SecItemDelete
import platform.Security.SecItemUpdate
import platform.Security.errSecItemNotFound
import platform.Security.errSecSuccess
import platform.Security.kSecAttrAccount
import platform.Security.kSecAttrService
import platform.Security.kSecClass
import platform.Security.kSecClassGenericPassword
import platform.Security.kSecMatchLimit
import platform.Security.kSecMatchLimitOne
import platform.Security.kSecReturnData
import platform.Security.kSecValueData
import platform.Foundation.NSMutableDictionary
import kotlinx.cinterop.CFTypeRefVar
import kotlinx.cinterop.alloc
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr

private const val SESSION_ACCOUNT = "member-session"
private const val SESSION_SERVICE = "im.hikaru.ruoyi.client"
private const val TENANT_KEY = "ruoyi-kmp.tenant-id"

private val sessionJson = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
}

class IosAppSessionStore : AppSessionStore {
    override fun read(): AppSession? = runCatching {
        readKeychain()?.let { sessionJson.decodeFromString<AppSession>(it) }
    }.getOrNull()

    override fun write(session: AppSession) {
        writeKeychain(sessionJson.encodeToString(session))
    }

    override fun clear() {
        val status = SecItemDelete(baseQuery())
        check(status == errSecSuccess || status == errSecItemNotFound)
    }

    private fun readKeychain(): String? = memScoped {
        val query = baseQuery().apply {
            setObject(kSecReturnData, forKey = kSecReturnData)
            setObject(kSecMatchLimitOne, forKey = kSecMatchLimit)
        }
        val result = alloc<CFTypeRefVar>()
        val status = SecItemCopyMatching(query, result.ptr)
        if (status != errSecSuccess) return@memScoped null
        (result.value as? NSData)?.let { data ->
            NSString.create(data = data, encoding = NSUTF8StringEncoding)?.toString()
        }
    }

    private fun writeKeychain(value: String) {
        val data = value.toNSData()
        val query = baseQuery()
        val attributes = NSMutableDictionary().apply {
            setObject(data, forKey = kSecValueData)
        }
        when (SecItemUpdate(query, attributes)) {
            errSecSuccess -> Unit
            errSecItemNotFound -> {
                query.setObject(data, forKey = kSecValueData)
                check(SecItemAdd(query, null) == errSecSuccess)
            }
            else -> error("Unable to store the member session in Keychain")
        }
    }

    private fun baseQuery() = NSMutableDictionary().apply {
        setObject(kSecClassGenericPassword, forKey = kSecClass)
        setObject(SESSION_SERVICE, forKey = kSecAttrService)
        setObject(SESSION_ACCOUNT, forKey = kSecAttrAccount)
    }
}

class IosAppTenantStore : AppTenantStore {
    private val defaults = NSUserDefaults.standardUserDefaults

    override fun read(): Long? = defaults.stringForKey(TENANT_KEY)?.toLongOrNull()?.takeIf { it > 0L }

    override fun write(tenantId: Long?) {
        if (tenantId == null) defaults.removeObjectForKey(TENANT_KEY)
        else defaults.setObject(tenantId.toString(), forKey = TENANT_KEY)
    }
}

private fun String.toNSData(): NSData = memScoped {
    val bytes = encodeToByteArray()
    bytes.usePinned { pinned ->
        NSData.create(bytes = pinned.addressOf(0), length = bytes.size.toULong())
    }
}
