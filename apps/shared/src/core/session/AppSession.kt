package im.hikaru.ruoyi.client.core.session

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable

@Serializable
data class AppTokens(
    val accessToken: String,
    val refreshToken: String? = null,
    val expiresAt: Long? = null,
)

@Serializable
data class AppUser(
    val id: Long,
    val nickname: String? = null,
    val avatar: String? = null,
    val mobile: String? = null,
)

/** Member session state; it deliberately has no Admin roles, menus, or permissions. */
@Serializable
data class AppSession(
    val tokens: AppTokens? = null,
    val user: AppUser? = null,
) {
    val isAuthenticated: Boolean
        get() = !tokens?.accessToken.isNullOrBlank()
}

/** Platform implementations keep this value outside the Room business database. */
interface AppSessionStore {
    fun read(): AppSession?

    fun write(session: AppSession)

    fun clear()
}

class AppSessionManager(
    private val store: AppSessionStore,
) {
    private val mutableSession = MutableStateFlow(store.read() ?: AppSession())

    val session: StateFlow<AppSession> = mutableSession.asStateFlow()

    fun current(): AppSession = mutableSession.value

    fun setSession(session: AppSession) {
        mutableSession.value = session
        if (session.isAuthenticated) {
            store.write(session)
        } else {
            store.clear()
        }
    }

    fun updateTokens(tokens: AppTokens) {
        setSession(current().copy(tokens = tokens))
    }

    fun updateUser(user: AppUser?) {
        setSession(current().copy(user = user))
    }

    fun clear() {
        setSession(AppSession())
    }
}
