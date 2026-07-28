package im.hikaru.ruoyi.client.core.session

interface AppTokenRefresher {
    suspend fun refresh(refreshToken: String): AppTokens?
}
