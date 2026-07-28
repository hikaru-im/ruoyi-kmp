package im.hikaru.ruoyi.framework.websocket.core.session

import org.springframework.web.socket.CloseStatus
import org.springframework.web.socket.WebSocketHandler
import org.springframework.web.socket.WebSocketSession
import org.springframework.web.socket.handler.ConcurrentWebSocketSessionDecorator
import org.springframework.web.socket.handler.WebSocketHandlerDecorator

class WebSocketSessionHandlerDecorator(
    delegate: WebSocketHandler,
    private val sessionManager: WebSocketSessionManager,
) : WebSocketHandlerDecorator(delegate) {

    override fun afterConnectionEstablished(session: WebSocketSession) {
        val realSession = if (session is ConcurrentWebSocketSessionDecorator) session else session
        val decorated = ConcurrentWebSocketSessionDecorator(session, SEND_TIME_LIMIT, BUFFER_SIZE_LIMIT)
        sessionManager.addSession(decorated)
    }

    override fun afterConnectionClosed(session: WebSocketSession, closeStatus: CloseStatus) {
        sessionManager.removeSession(session)
    }

    companion object {
        private const val SEND_TIME_LIMIT = 1000 * 5
        private const val BUFFER_SIZE_LIMIT = 1024 * 100
    }
}
