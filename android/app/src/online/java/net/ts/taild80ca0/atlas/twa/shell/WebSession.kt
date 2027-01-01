package net.ts.taild80ca0.atlas.twa.shell

import net.ts.taild80ca0.atlas.twa.access.HttpExchange
import net.ts.taild80ca0.atlas.twa.access.HttpFailure
import net.ts.taild80ca0.atlas.twa.access.HttpResult
import net.ts.taild80ca0.atlas.twa.access.ServerEndpoint
import net.ts.taild80ca0.atlas.twa.online.OnlineAccess

sealed interface SessionResult {
    data object Opened : SessionResult

    /** No usable credential: [OnlineAccess] already knows, and the entry screen asks for the password. */
    data object NoAccess : SessionResult

    /** Nothing changed; [message] says why and trying again is safe. */
    data class Failed(val message: String) : SessionResult
}

/**
 * Trades the credential of the vault for the cookie the pages need (`POST /api/v1/web_session`), so the
 * password is never asked again inside the web view. The credential goes only in the header of this one
 * request: no page, and no JavaScript, ever sees it.
 */
class WebSession(endpoint: ServerEndpoint, private val access: OnlineAccess, private val cookies: WebCookies) {
    private val exchange = HttpExchange(endpoint, 10_000, 20_000, 64 * 1024)

    /** There is a cookie. The server decides whether it is still good. */
    val exists: Boolean get() = cookies[COOKIE] != null

    suspend fun open(): SessionResult {
        val credential = access.credential() ?: return SessionResult.NoAccess
        return when (val result = exchange.execute("POST", PATH, credential.token, ByteArray(0))) {
            is HttpResult.Failed -> SessionResult.Failed(
                if (result.failure == HttpFailure.NETWORK || result.failure == HttpFailure.TIMEOUT) NO_CONNECTION else UNEXPECTED,
            )
            is HttpResult.Received -> when (result.status) {
                204 -> {
                    val header = result.cookies.firstOrNull { it.startsWith("$COOKIE=") }
                    if (header == null) SessionResult.Failed(UNEXPECTED) else {
                        cookies.store(header)
                        SessionResult.Opened
                    }
                }
                401, 403 -> {
                    access.reportUnauthorized(credential)
                    SessionResult.NoAccess
                }
                else -> SessionResult.Failed(UNEXPECTED)
            }
        }
    }

    fun forget() = cookies.remove(COOKIE)

    companion object {
        const val PATH = "/api/v1/web_session"
        const val COOKIE = "alva_access"
        const val NO_CONNECTION = "Sem conexão com a casa. Confira a internet e tente de novo."
        const val UNEXPECTED = "Não foi possível abrir a lista agora. Tente de novo."
    }
}
