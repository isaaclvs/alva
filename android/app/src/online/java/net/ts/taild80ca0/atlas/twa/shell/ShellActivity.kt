package net.ts.taild80ca0.atlas.twa.shell

import android.content.ActivityNotFoundException
import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.TextView
import android.widget.Toast
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.ComposeView
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isInvisible
import androidx.core.view.isVisible
import androidx.core.view.updatePadding
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.withStarted
import dev.hotwire.core.config.Hotwire
import dev.hotwire.core.turbo.visit.VisitProposal
import dev.hotwire.navigation.activities.HotwireActivity
import dev.hotwire.navigation.config.defaultFragmentDestination
import dev.hotwire.navigation.config.registerFragmentDestinations
import dev.hotwire.navigation.config.registerRouteDecisionHandlers
import dev.hotwire.navigation.navigator.NavigatorConfiguration
import dev.hotwire.navigation.navigator.NavigatorHost
import dev.hotwire.navigation.routing.AppNavigationRouteDecisionHandler
import dev.hotwire.navigation.routing.Router
import dev.hotwire.navigation.routing.SystemNavigationRouteDecisionHandler
import java.io.IOException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import net.ts.taild80ca0.atlas.twa.BuildConfig
import net.ts.taild80ca0.atlas.twa.R
import net.ts.taild80ca0.atlas.twa.access.AccessGraph
import net.ts.taild80ca0.atlas.twa.access.AccessScreen
import net.ts.taild80ca0.atlas.twa.access.AccessState
import net.ts.taild80ca0.atlas.twa.access.ServerEndpoint
import net.ts.taild80ca0.atlas.twa.online.OnlineAccess
import net.ts.taild80ca0.atlas.twa.online.PdfClient
import net.ts.taild80ca0.atlas.twa.online.PdfResult
import net.ts.taild80ca0.atlas.twa.preferences.DevicePreferencesStore
import net.ts.taild80ca0.atlas.twa.ui.PdfShare
import net.ts.taild80ca0.atlas.twa.ui.theme.AlvaColor
import net.ts.taild80ca0.atlas.twa.ui.theme.AlvaColors
import net.ts.taild80ca0.atlas.twa.ui.theme.AlvaPalettes
import net.ts.taild80ca0.atlas.twa.ui.theme.AlvaTheme
import net.ts.taild80ca0.atlas.twa.ui.theme.applyAlvaSystemBars
import net.ts.taild80ca0.atlas.twa.widgets.WidgetRuntime

/**
 * The hybrid app: the Rails pages in a Hotwire Native web view, and the native entry screen over them while
 * this device has no access (docs/adr/0002-android-hibrido-com-hotwire-native.md).
 *
 * The app needs nothing from the pages to work: it recognizes the login and PDF addresses ([ShellRoute]), and
 * shares with the server the cookies of [ShellPreferences]. A page that knows nothing about the app is enough.
 */
class ShellActivity : HotwireActivity() {
    private val access by lazy { AccessGraph.houseAccess(this) }
    private val online by lazy { OnlineAccess.of(access) }
    private val cookies by lazy { WebViewCookies(endpoint) }
    private val session by lazy { WebSession(endpoint, online, cookies) }
    private val preferences by lazy { ShellPreferences(cookies, DevicePreferencesStore(this)) }

    private lateinit var entry: ComposeView
    private lateinit var message: ViewGroup
    private lateinit var pages: ViewGroup
    private var palette by mutableStateOf(AlvaPalettes.TealDark)
    private var opening: Job? = null

    /** A session was just opened and no page came up yet: being asked for the password now is a fault, not an expiry. */
    private var unproven = false

    val canvas: Int get() = palette.canvas.toArgb()
    val accent: Int get() = palette.accent.toArgb()

    override fun navigatorConfigurations() =
        listOf(NavigatorConfiguration(name = "main", startLocation = endpoint.url("/"), navigatorHostId = R.id.shell_pages))

    override fun onCreate(savedInstanceState: Bundle?) {
        configureHotwire()
        // Nothing to restore: the open screen, the theme and the shopping mode are cookies, and the rest is the
        // server's. Restoring would also bring back a page before this device's access is known.
        super.onCreate(null)
        setContentView(R.layout.shell_activity)
        entry = findViewById(R.id.shell_entry)
        message = findViewById(R.id.shell_message)
        pages = findViewById(R.id.shell_pages)
        keepClearOfSystemBars()
        AccessGraph.onlineRepository(this) // the widgets follow the access through it
        lifecycleScope.launch {
            preferences.adoptSaved()
            applyRequestedScreen(intent)
            paint()
            entry.setContent { AlvaTheme(palette.dark, preferences.color) { AccessScreen(access, connected = {}) } }
            access.refresh()
            access.state.collect { state ->
                when (state) {
                    null -> Unit
                    AccessState.Connected -> enter()
                    else -> showEntry()
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (applyRequestedScreen(intent)) reload()
    }

    override fun onStop() {
        super.onStop()
        // Whatever changed on the pages reaches the home screen: the list, and the theme of the widgets.
        WidgetRuntime.launch(this) { preferences.save() }
        WidgetRuntime.refresh(this)
    }

    /** "Lista" and "Modo compras" (shortcuts and widgets) become the cookies the page is drawn from. */
    private fun applyRequestedScreen(intent: Intent): Boolean {
        val screen = intent.getStringExtra(EXTRA_SCREEN) ?: return false
        preferences.openOn(screen)
        if (intent.getBooleanExtra(EXTRA_START_SHOPPING, false)) preferences.startShopping()
        intent.removeExtra(EXTRA_SCREEN)
        intent.removeExtra(EXTRA_START_SHOPPING)
        return true
    }

    private fun showEntry() {
        opening?.cancel()
        cover(entry)
    }

    /** Shows [screen] over the pages (none: the pages themselves), which then leave TalkBack's reach too. */
    private fun cover(screen: View?) {
        entry.isVisible = screen === entry
        message.isVisible = screen === message
        pages.isInvisible = screen != null
    }

    private suspend fun enter() {
        if (entry.isVisible) WindowCompat.getInsetsController(window, entry).hide(WindowInsetsCompat.Type.ime())
        cover(null)
        if (!session.exists) return openSession()
        showPages()
        // The cookie lasts 30 days from the last opening, and a revoked device is noticed here.
        lifecycleScope.launch { session.open() }
    }

    private fun openSession() {
        if (opening?.isActive == true) return
        cover(null)
        opening = lifecycleScope.launch {
            when (val result = session.open()) {
                SessionResult.Opened -> {
                    unproven = true
                    if (pagesExist) reload() else showPages()
                }
                SessionResult.NoAccess -> Unit // access.state brings the entry screen
                is SessionResult.Failed -> showMessage(result.message)
            }
        }
    }

    private val pagesExist get() = supportFragmentManager.findFragmentById(R.id.shell_pages) != null

    private suspend fun showPages() {
        if (pagesExist) return
        lifecycle.withStarted {
            supportFragmentManager.beginTransaction().replace(R.id.shell_pages, NavigatorHost()).commitNow()
        }
    }

    private fun reload() {
        delegate.currentNavigator?.reset()
    }

    /** Handles an address that is not a page of the web view. Returns false for the ones that are. */
    fun follow(location: String): Boolean {
        when (ShellRoute.of(location, endpoint)) {
            ShellRoute.LOGIN -> if (opening?.isActive == true) Unit else if (unproven) {
                unproven = false
                showMessage(WebSession.UNEXPECTED)
            } else {
                session.forget()
                openSession()
            }
            ShellRoute.SIGNED_OUT -> lifecycleScope.launch {
                session.forget()
                if (!access.signOut()) showMessage("Não foi possível sair agora. Tente de novo.")
            }
            ShellRoute.LIST_PDF -> sharePdf()
            ShellRoute.PAGE, ShellRoute.OUTSIDE -> return false
        }
        return true
    }

    fun onPageShown() {
        unproven = false
        paint()
    }

    private fun sharePdf() {
        lifecycleScope.launch {
            val problem = when (val result = PdfClient(endpoint, online).download()) {
                is PdfResult.Failed -> result.message
                is PdfResult.Ready -> try {
                    startActivity(PdfShare.chooser(this@ShellActivity, result.bytes))
                    null
                } catch (_: IOException) {
                    "Não foi possível preparar o arquivo PDF. Tente de novo."
                } catch (_: ActivityNotFoundException) {
                    "Nenhum aplicativo disponível para abrir ou compartilhar o PDF."
                }
            }
            if (problem != null) Toast.makeText(this@ShellActivity, problem, Toast.LENGTH_LONG).show()
        }
    }

    private fun showMessage(text: String) {
        message.removeAllViews()
        message.addView(messageView(text) { openSession() })
        cover(message)
    }

    fun messageView(text: String, retry: () -> Unit): View {
        val colors: AlvaColors = palette
        return LayoutInflater.from(this).inflate(R.layout.shell_message, message, false).apply {
            setBackgroundColor(canvas)
            findViewById<TextView>(R.id.shell_message_text).apply { this.text = text; setTextColor(colors.ink.toArgb()) }
            findViewById<Button>(R.id.shell_message_retry).apply {
                setTextColor(colors.accentInk.toArgb())
                background.mutate().setTint(accent)
                setOnClickListener { retry() }
            }
        }
    }

    /** The system bars and the native screens take the theme of the pages: the saved one, or the one just picked. */
    fun paint(dark: Boolean = preferences.dark, color: AlvaColor = preferences.color) {
        palette = AlvaPalettes.of(dark, color)
        applyAlvaSystemBars(palette)
        findViewById<View>(R.id.shell_root).setBackgroundColor(canvas)
    }

    /** The pages know nothing about the status bar, the gesture bar or the keyboard, so the web view stays between them. */
    private fun keepClearOfSystemBars() {
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.shell_root)) { root, insets ->
            val edges = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout() or WindowInsetsCompat.Type.ime(),
            )
            root.updatePadding(edges.left, edges.top, edges.right, edges.bottom)
            WindowInsetsCompat.CONSUMED
        }
    }

    companion object {
        /** Which screen to open on, for the launcher shortcuts and the widgets. */
        const val EXTRA_SCREEN = "widget_screen"
        const val SCREEN_LIST = "list"
        const val EXTRA_START_SHOPPING = "start_shopping"

        /** Instrumented tests point it at their own server before launching. */
        internal var endpoint: ServerEndpoint = ServerEndpoint.parse(BuildConfig.SERVER_URL)

        private fun configureHotwire() {
            Hotwire.defaultFragmentDestination = ShellWebFragment::class
            Hotwire.registerFragmentDestinations(ShellWebFragment::class)
            Hotwire.registerRouteDecisionHandlers(ShellRouteHandler, AppNavigationRouteDecisionHandler(), SystemNavigationRouteDecisionHandler())
            Hotwire.config.webViewDebuggingEnabled = BuildConfig.DEBUG
        }
    }
}

/** Sends the addresses of [ShellActivity.follow] to it, before they are opened as pages. */
private object ShellRouteHandler : Router.RouteDecisionHandler {
    override val name = "alva-shell"

    override fun matches(proposal: VisitProposal, configuration: NavigatorConfiguration): Boolean =
        ShellRoute.of(proposal.location, ShellActivity.endpoint).let { it != ShellRoute.PAGE && it != ShellRoute.OUTSIDE }

    override fun handle(proposal: VisitProposal, configuration: NavigatorConfiguration, activity: HotwireActivity): Router.Decision {
        (activity as ShellActivity).follow(proposal.location)
        return Router.Decision.CANCEL
    }
}
