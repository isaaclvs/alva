package net.ts.taild80ca0.atlas.twa.shell

import java.net.URI
import java.net.URISyntaxException
import net.ts.taild80ca0.atlas.twa.access.ServerEndpoint

/** What an address inside the pages means for the app. Plain string parsing, tested without Android. */
enum class ShellRoute {
    /** A page of the house: it opens in the web view. */
    PAGE,

    /** The server asked for the password: the session is missing or over. */
    LOGIN,

    /** The login page right after "Sair". */
    SIGNED_OUT,

    /** The list as PDF, which a web view cannot show: the app downloads and shares it. */
    LIST_PDF,

    /** Another site. */
    OUTSIDE;

    companion object {
        fun of(location: String, endpoint: ServerEndpoint): ShellRoute {
            val uri = try {
                URI(location)
            } catch (_: URISyntaxException) {
                return OUTSIDE
            }
            val origin = ServerEndpoint.parseOrNull("${uri.scheme}://${uri.rawAuthority}")?.origin
            if (origin != endpoint.origin) return OUTSIDE
            return when (uri.path) {
                "/entrar" -> if (uri.rawQuery.orEmpty().split('&').contains("signed_out=1")) SIGNED_OUT else LOGIN
                "/lista.pdf" -> LIST_PDF
                else -> PAGE
            }
        }
    }
}
