package net.ts.taild80ca0.atlas.twa

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import net.ts.taild80ca0.atlas.twa.access.AccessCredential
import net.ts.taild80ca0.atlas.twa.access.AccessGraph
import net.ts.taild80ca0.atlas.twa.access.AccessMessages
import net.ts.taild80ca0.atlas.twa.access.ApiResult
import net.ts.taild80ca0.atlas.twa.access.CredentialVault
import net.ts.taild80ca0.atlas.twa.access.HouseAccess
import net.ts.taild80ca0.atlas.twa.access.HouseAccessApi
import net.ts.taild80ca0.atlas.twa.access.HouseholdIdentity
import net.ts.taild80ca0.atlas.twa.access.StoredAccess
import net.ts.taild80ca0.atlas.twa.access.VaultRead
import net.ts.taild80ca0.atlas.twa.online.FakeHouse
import net.ts.taild80ca0.atlas.twa.online.OnlineAccess
import net.ts.taild80ca0.atlas.twa.online.OnlineRepository
import net.ts.taild80ca0.atlas.twa.ui.InMemoryHouseholdBinding
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

/**
 * The three launcher shortcuts end to end (#158): the add shortcut opens the quick panel, and a device without the house lands on the entry screen instead of breaking.
 * With the house, the other two open the pages: `RailsShellTest` covers them.
 */
class ShortcutRoutingTest {
    @get:Rule val compose = createEmptyComposeRule()
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val house = FakeHouse()
    private var scenario: ActivityScenario<*>? = null
    private var stored: StoredAccess? = StoredAccess(AccessCredential(1, "shortcut-test-only"))
    private val noNetwork = object : HouseAccessApi {
        override suspend fun pair(password: String, deviceName: String, previousToken: String?): ApiResult<AccessCredential> =
            error("A shortcut must not pair")
        override suspend fun identifyHousehold(credential: AccessCredential): ApiResult<HouseholdIdentity> =
            error("A shortcut must not use HTTP")
    }

    private fun install() {
        val vault = object : CredentialVault {
            override fun read() = stored?.let { VaultRead.Found(it) } ?: VaultRead.Empty
            override fun write(access: StoredAccess) { stored = access }
        }
        val access = HouseAccess(vault, noNetwork, InMemoryHouseholdBinding())
        AccessGraph.install(access, online = OnlineRepository(OnlineAccess.of(access), house, house, pause = {}))
    }

    private fun follow(destination: String) {
        install()
        scenario = ActivityScenario.launch<android.app.Activity>(Shortcuts.intent(context, "alva-shortcut://$destination")!!)
    }

    private fun waitForText(text: String) = compose.waitUntil(10_000) {
        compose.onAllNodes(androidx.compose.ui.test.hasText(text)).fetchSemanticsNodes().isNotEmpty()
    }

    @Test fun theAddShortcutOpensTheQuickPanelWithTheFieldReady() {
        follow(Shortcuts.ADD_ITEM)
        compose.waitUntil(10_000) {
            scenario!!.let { launched ->
                var ready = false
                launched.onActivity { activity ->
                    ready = activity is QuickAddActivity &&
                        activity.findViewById<android.widget.EditText>(R.id.quick_add_product)?.isShown == true
                }
                ready
            }
        }
        val launched = mutableListOf<Class<*>>()
        scenario!!.onActivity { launched += it.javaClass }
        assertEquals(listOf<Class<*>>(QuickAddActivity::class.java), launched)
    }

    @Test fun anUnpairedDeviceLandsOnTheEntryScreenFromTheAddShortcut() {
        stored = null
        follow(Shortcuts.ADD_ITEM)
        waitForText(AccessMessages.TITLE)
        compose.onNodeWithTag("password").assertIsDisplayed()
    }

    @Test fun anUnpairedDeviceLandsOnTheEntryScreenFromTheListShortcut() {
        stored = null
        follow(Shortcuts.LIST)
        waitForText(AccessMessages.TITLE)
        compose.onNodeWithTag("password").assertIsDisplayed()
    }

    @After fun cleanup() {
        scenario?.close()
        AccessGraph.install(null)
    }
}
