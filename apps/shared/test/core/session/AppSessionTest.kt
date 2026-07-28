package im.hikaru.ruoyi.client.core.session

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class AppSessionTest {
    @Test
    fun authenticationFollowsMemberAccessToken() {
        assertFalse(AppSession().isAuthenticated)
        assertTrue(AppSession(AppTokens(accessToken = "token")).isAuthenticated)
    }

    @Test
    fun managerPersistsOnlyAuthenticatedSessions() {
        val store = FakeSessionStore()
        val manager = AppSessionManager(store)

        manager.setSession(AppSession(AppTokens("access"), AppUser(9L)))
        assertEquals("access", store.value?.tokens?.accessToken)

        manager.clear()
        assertEquals(null, store.value)
    }

    private class FakeSessionStore : AppSessionStore {
        var value: AppSession? = null

        override fun read(): AppSession? = value

        override fun write(session: AppSession) {
            value = session
        }

        override fun clear() {
            value = null
        }
    }
}
