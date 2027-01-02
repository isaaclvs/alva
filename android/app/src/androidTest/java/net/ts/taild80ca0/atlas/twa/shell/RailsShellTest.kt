package net.ts.taild80ca0.atlas.twa.shell

import android.content.Intent
import android.view.View
import android.webkit.CookieManager
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import dev.hotwire.core.config.Hotwire
import dev.hotwire.core.turbo.webview.HotwireWebView
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import net.ts.taild80ca0.atlas.twa.BuildConfig
import net.ts.taild80ca0.atlas.twa.R
import net.ts.taild80ca0.atlas.twa.Shortcuts
import net.ts.taild80ca0.atlas.twa.access.AccessCredential
import net.ts.taild80ca0.atlas.twa.access.AccessGraph
import net.ts.taild80ca0.atlas.twa.access.AccessState
import net.ts.taild80ca0.atlas.twa.access.CredentialVault
import net.ts.taild80ca0.atlas.twa.access.HouseAccess
import net.ts.taild80ca0.atlas.twa.access.HttpHouseAccessApi
import net.ts.taild80ca0.atlas.twa.access.ServerEndpoint
import net.ts.taild80ca0.atlas.twa.access.StoredAccess
import net.ts.taild80ca0.atlas.twa.access.VaultRead
import net.ts.taild80ca0.atlas.twa.online.OnlineAccess
import net.ts.taild80ca0.atlas.twa.online.OnlineRepository
import net.ts.taild80ca0.atlas.twa.online.OnlineState
import net.ts.taild80ca0.atlas.twa.sync.HttpCommandTransport
import net.ts.taild80ca0.atlas.twa.sync.HttpSnapshotTransport
import net.ts.taild80ca0.atlas.twa.ui.InMemoryHouseholdBinding
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test

/**
 * The hybrid app over a REAL Rails: the device's web view, the real pages and their JavaScript, and a credential
 * that Rails issued. It runs only under `script/android_rails_shell_check`, which passes `railsUrl` and
 * `syncTokenA`; anywhere else it is skipped (and the script refuses a skipped run).
 *
 * What it does not prove: how it feels on a phone, the opening time, or the keyboard, which CI emulators may not show.
 */
class RailsShellTest {
    private val args = InstrumentationRegistry.getArguments()
    private val context = ApplicationProvider.getApplicationContext<android.content.Context>()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val productionWebView = Hotwire.config.makeCustomWebView
    private var scenario: ActivityScenario<ShellActivity>? = null
    private lateinit var access: HouseAccess
    private lateinit var repository: OnlineRepository
    private lateinit var endpoint: ServerEndpoint

    private class Vault(private var stored: StoredAccess) : CredentialVault {
        override fun read() = VaultRead.Found(stored)
        override fun write(access: StoredAccess) { stored = access }
    }

    @Before fun connect() {
        assumeTrue("needs script/android_rails_shell_check", args.getString("railsUrl") != null)
        endpoint = ServerEndpoint.parse(args.getString("railsUrl")!!)
        access = HouseAccess(Vault(StoredAccess(AccessCredential(1, args.getString("syncTokenA")!!))), HttpHouseAccessApi(endpoint), InMemoryHouseholdBinding())
        repository = OnlineRepository(OnlineAccess.of(access), HttpSnapshotTransport(endpoint), HttpCommandTransport(endpoint), scope)
        AccessGraph.install(access, online = repository)
        ShellActivity.endpoint = endpoint
        val cleared = CountDownLatch(1)
        InstrumentationRegistry.getInstrumentation().runOnMainSync { CookieManager.getInstance().removeAllCookies { cleared.countDown() } }
        assertTrue(cleared.await(10, TimeUnit.SECONDS))
        // Rails refuses browsers older than Chrome 120, and the emulator image is never updated like a phone is.
        // The pages themselves work there; only the version it declares is raised.
        Hotwire.config.makeCustomWebView = { activity ->
            HotwireWebView(activity, null).apply {
                settings.userAgentString = settings.userAgentString.replace(Regex("Chrome/(\\d+)")) {
                    "Chrome/${maxOf(it.groupValues[1].toInt(), 120)}"
                }
            }
        }
    }

    @After fun tearDown() {
        scenario?.close()
        AccessGraph.install(null)
        Hotwire.config.makeCustomWebView = productionWebView
        ShellActivity.endpoint = ServerEndpoint.parse(BuildConfig.SERVER_URL)
        scope.cancel()
    }

    private fun launch(intent: Intent = Intent(context, ShellActivity::class.java)) {
        scenario = ActivityScenario.launch(intent)
    }

    /** Runs [script] in the page; null while there is no page yet. */
    private fun page(script: String): String? {
        val answered = CountDownLatch(1)
        var answer: String? = null
        scenario!!.onActivity { activity ->
            val web = activity.delegate.currentNavigator?.session?.webView
            if (web == null) answered.countDown()
            else web.evaluateJavascript(script) { answer = it; answered.countDown() }
        }
        answered.await(5, TimeUnit.SECONDS)
        return answer
    }

    private fun waitFor(what: String, condition: () -> Boolean) {
        val limit = System.currentTimeMillis() + 30_000
        while (!condition()) {
            if (System.currentTimeMillis() > limit) {
                throw AssertionError("never happened: $what\nurl: ${page("location.href")}\npage: ${page("document.body?.innerText.slice(0, 600)")}")
            }
            Thread.sleep(150)
        }
    }

    private fun waitForPage(what: String, script: String) = waitFor(what) { page(script) == "true" }

    /**
     * The page is ready when the shell says it is drawn (`alvaShellWatch`, left by `onVisitRendered`): until then the
     * library's loading view covers it, and a link clicked by the test can run before the app answers for the links.
     */
    private fun waitForTheHouse() =
        waitForPage("the list page, drawn and with its JavaScript", "document.getElementById('add_screen') !== null && window.Stimulus !== undefined && window.alvaShellWatch !== undefined")

    private fun accessCookie() = WebViewCookies(endpoint)[WebSession.COOKIE]

    private fun entryVisibility(): Int {
        var visibility = View.GONE
        scenario!!.onActivity { visibility = it.findViewById<View>(R.id.shell_entry).visibility }
        return visibility
    }

    @Test fun theCredentialOpensTheListWithoutThePasswordAndAnAddReachesTheServer() = runBlocking {
        launch()
        waitForTheHouse()
        assertEquals("\"/\"", page("location.pathname"))
        assertEquals(View.GONE, entryVisibility())
        assertNotNull(accessCookie())

        val name = "Casca " + (1..8).map { ('a'..'z').random() }.joinToString("")
        page("(() => { const field = document.getElementById('list_item_name'); field.value = '$name'; field.form.requestSubmit() })()")
        waitForPage("the answer of the add", "document.getElementById('recent_adds').innerText.includes('$name')")

        repository.refresh()
        assertTrue((repository.state.value as OnlineState.Ready).snapshot.listItems.any { it.name == name })
    }

    @Test fun theShoppingShortcutOpensTheChecklist() {
        // The front door's intent, as the launcher icon's long press sends it.
        launch(Shortcuts.intent(context, "alva-shortcut://shopping")!!)
        waitForTheHouse()
        waitForPage("the checklist", "document.documentElement.dataset.shoppingMode === 'on' && !document.getElementById('list_screen').hidden")
    }

    @Test fun anExpiredSessionIsOpenedAgainWithoutThePassword() {
        launch()
        waitForTheHouse()
        WebViewCookies(endpoint).remove(WebSession.COOKIE)
        waitFor("the cookie to be gone") { accessCookie() == null }

        page("window.Turbo.visit('/compras')")

        waitFor("a new session") { accessCookie() != null }
        waitForTheHouse()
        assertEquals(View.GONE, entryVisibility())
        assertEquals(AccessState.Connected, access.state.value)
    }

    @Test fun sairForgetsTheDeviceAndAsksForThePassword() {
        launch()
        waitForTheHouse()

        page("document.querySelector('form[action=\"/sair\"]').requestSubmit()")

        waitFor("the entry screen") { entryVisibility() == View.VISIBLE }
        assertNull(accessCookie())
        assertTrue(access.state.value != AccessState.Connected)
    }

    @Test fun theSystemBarsFollowTheThemeWithoutANewPage() {
        launch()
        waitForTheHouse()
        fun canvas(): Int { var color = 0; scenario!!.onActivity { color = it.canvas }; return color }
        // The app starts watching once the page is rendered.
        waitForPage("the app to watch the theme", "window.alvaShellWatch !== undefined")
        val before = canvas()

        page("document.querySelector('[data-controller=\"theme\"]').click()")
        waitFor("the other theme on the system bars") { canvas() != before }

        page("document.querySelector('[data-controller=\"theme\"]').click()")
        waitFor("the first theme back") { canvas() == before }
    }

    @Test fun theHistoryOpensOverTheListAndBackReturnsToIt() {
        launch()
        waitForTheHouse()
        page("document.querySelector('a[href=\"/compras\"]').click()")
        waitForPage("the history", "location.pathname === '/compras'")

        scenario!!.onActivity { it.onBackPressedDispatcher.onBackPressed() }

        waitForPage("the list again", "location.pathname === '/' && document.getElementById('add_screen') !== null")
    }
}
