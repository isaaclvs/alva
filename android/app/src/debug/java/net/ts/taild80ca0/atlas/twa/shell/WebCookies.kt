package net.ts.taild80ca0.atlas.twa.shell

import android.webkit.CookieManager
import kotlinx.coroutines.flow.first
import net.ts.taild80ca0.atlas.twa.access.ServerEndpoint
import net.ts.taild80ca0.atlas.twa.preferences.DevicePreferencesStore
import net.ts.taild80ca0.atlas.twa.ui.theme.AlvaColor

/** The cookies the pages and the server read. An interface so [WebSession] is tested without a web view. */
interface WebCookies {
    operator fun get(name: String): String?

    /** Stores a `Set-Cookie` header exactly as the server sent it, with its protections and lifetime. */
    fun store(header: String)

    fun remove(name: String)
}

/** The web view's own cookie jar, for the house's server only. */
class WebViewCookies(private val endpoint: ServerEndpoint) : WebCookies {
    private val jar get() = CookieManager.getInstance()

    override fun get(name: String): String? =
        jar.getCookie(endpoint.origin)?.split("; ")?.firstOrNull { it.startsWith("$name=") }?.substringAfter('=')

    override fun store(header: String) {
        jar.setCookie(endpoint.origin, header)
        jar.flush()
    }

    override fun remove(name: String) = store("$name=; Max-Age=0; Path=/")
}

/**
 * The choices of this device (theme, color, open screen, shopping mode) live in the cookies the PWA already
 * uses, so the server draws the right page at once. [DevicePreferencesStore] keeps a copy of theme and color
 * for what stays native: the widgets, the quick panel and the entry screen.
 */
class ShellPreferences(private val cookies: WebCookies, private val store: DevicePreferencesStore) {
    val dark: Boolean get() = cookies["theme"] != "light"
    val color: AlvaColor get() = if (cookies["color"] == "pink") AlvaColor.Pink else AlvaColor.Teal

    /** The first opening over the Compose app keeps what was chosen there. */
    suspend fun adoptSaved() {
        if (cookies["theme"] != null) return
        val saved = store.values.first()
        put("theme", if (saved.dark) "dark" else "light")
        if (cookies["color"] == null) put("color", if (saved.color == AlvaColor.Pink) "pink" else "teal")
        if (cookies["screen"] == null) openOn(saved.screen)
    }

    suspend fun save() {
        if (cookies["theme"] == null) return // closed before [adoptSaved]: there is nothing to copy back
        val saved = store.values.first()
        if (saved.dark != dark) store.dark(dark)
        if (saved.color != color) store.color(color)
    }

    /** What screen_controller.js writes when a tab is tapped. */
    fun openOn(screen: String) = put("screen", if (screen == "list") "list" else "add")

    /** What shopping_controller.js writes on "Iniciar compras": one day. */
    fun startShopping() = put("shopping_mode", "on", 24 * 60 * 60)

    private fun put(name: String, value: String, seconds: Int = 365 * 24 * 60 * 60) =
        cookies.store("$name=$value; Max-Age=$seconds; Path=/; SameSite=Lax")
}
