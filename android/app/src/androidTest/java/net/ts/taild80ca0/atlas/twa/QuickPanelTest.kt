package net.ts.taild80ca0.atlas.twa

import android.graphics.drawable.GradientDrawable
import androidx.compose.ui.graphics.toArgb
import net.ts.taild80ca0.atlas.twa.preferences.DevicePreferencesStore
import net.ts.taild80ca0.atlas.twa.ui.theme.AlvaColor
import net.ts.taild80ca0.atlas.twa.ui.theme.AlvaPalettes
import androidx.test.platform.app.InstrumentationRegistry
import android.widget.Button
import android.widget.EditText
import android.widget.TextView
import androidx.test.core.app.ActivityScenario
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.action.ViewActions.*
import androidx.test.espresso.assertion.ViewAssertions.matches
import androidx.test.espresso.matcher.ViewMatchers.*
import kotlinx.coroutines.*
import net.ts.taild80ca0.atlas.twa.access.*
import net.ts.taild80ca0.atlas.twa.data.matching.ItemNameSplitter
import net.ts.taild80ca0.atlas.twa.ui.InMemoryHouseholdBinding
import net.ts.taild80ca0.atlas.twa.online.*
import net.ts.taild80ca0.atlas.twa.sync.CommandOutcome
import net.ts.taild80ca0.atlas.twa.sync.CommandTransport
import org.junit.After
import org.junit.Assert.*
import org.junit.Test

class QuickPanelTest {
    private companion object { const val STILL_MILLIS = 500L }

    private val house = FakeHouse()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var scenario: ActivityScenario<QuickAddActivity>? = null
    private var stored: StoredAccess? = StoredAccess(AccessCredential(1, "test-only"))
    private lateinit var access: HouseAccess
    private fun launch(commands: CommandTransport = house, confirmationMillis: Long = QuickPanelModel.UNDO_MILLIS): OnlineRepository {
        val vault = object : CredentialVault {
            override fun read() = stored?.let { VaultRead.Found(it) } ?: VaultRead.Empty
            override fun write(access: StoredAccess) { stored = access }
        }
        val api = object : HouseAccessApi {
            override suspend fun pair(password: String, deviceName: String, previousToken: String?): ApiResult<AccessCredential> = error("No pairing inside widget")
            override suspend fun identifyHousehold(credential: AccessCredential): ApiResult<HouseholdIdentity> = error("No access HTTP")
        }
        access = HouseAccess(vault, api, InMemoryHouseholdBinding())
        val repository = OnlineRepository(OnlineAccess.of(access), house, commands, scope, pause = {})
        AccessGraph.install(access, online = repository)
        val intent = android.content.Intent(
            androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().targetContext, QuickAddActivity::class.java,
        ).putExtra(QuickAddActivity.EXTRA_CONFIRMATION_MILLIS, confirmationMillis)
        scenario = ActivityScenario.launch(intent)
        await { activity -> activity.findViewById<Button>(R.id.quick_add_submit).isEnabled }
        return repository
    }
    private fun await(condition: (QuickAddActivity) -> Boolean) {
        val deadline = System.currentTimeMillis() + 10_000
        var last = ""
        do {
            // The panel closes by itself after a confirmation: an expectation that was not met by then never will be.
            if (scenario!!.state == androidx.lifecycle.Lifecycle.State.DESTROYED) fail("Quick panel closed before the expected state (saw: $last)")
            var done = false
            scenario!!.onActivity {
                last = "${it.findViewById<TextView>(R.id.quick_add_success_message)?.text} / ${it.findViewById<TextView>(R.id.quick_add_status)?.text}"
                done = condition(it)
            }
            if (done) return
            Thread.sleep(50)
        } while (System.currentTimeMillis() < deadline)
        fail("Quick panel did not reach the expected state (saw: $last)")
    }
    /**
     * The panel sits at the bottom of the screen and slides down when the keyboard closes. A touch aimed while it is
     * still moving lands where the button was, so wait until the view has stayed in one place for a moment.
     */
    private fun awaitStill(viewId: Int) {
        var place: List<Int>? = null
        var since = 0L
        await {
            val view = it.findViewById<android.view.View>(viewId)
            val now = IntArray(2).also(view::getLocationOnScreen).toList() + view.height
            if (now != place || view.height == 0) { place = now; since = System.currentTimeMillis() }
            System.currentTimeMillis() - since >= STILL_MILLIS
        }
    }
    @After fun cleanup() {
        scenario?.close(); AccessGraph.install(null); scope.cancel()
        runBlocking { DevicePreferencesStore(InstrumentationRegistry.getInstrumentation().targetContext).reset() }
    }

    @Test fun panelFollowsTheDeviceThemeAndAccent() {
        val preferences = DevicePreferencesStore(InstrumentationRegistry.getInstrumentation().targetContext)
        runBlocking { preferences.dark(false); preferences.color(AlvaColor.Pink) }
        launch()
        val palette = AlvaPalettes.PinkLight
        await { it.findViewById<EditText>(R.id.quick_add_product).currentTextColor == palette.ink.toArgb() }
        scenario!!.onActivity {
            val submit = it.findViewById<Button>(R.id.quick_add_submit)
            assertEquals(palette.accentInk.toArgb(), submit.currentTextColor)
            assertEquals(palette.accent.toArgb(), (submit.background as GradientDrawable).color!!.defaultColor)
            assertEquals(palette.surface.toArgb(), (it.findViewById<android.view.View>(R.id.quick_add_panel).background as GradientDrawable).color!!.defaultColor)
        }
        runBlocking { preferences.dark(true); preferences.color(AlvaColor.Teal) }
        await { it.findViewById<EditText>(R.id.quick_add_product).currentTextColor == AlvaPalettes.TealDark.ink.toArgb() }
    }

    @Test fun noAccessOffersTheMainAppWithoutPasswordOrTyping() {
        stored = null
        launch()
        onView(withId(R.id.quick_add_password)).check(matches(withEffectiveVisibility(Visibility.GONE)))
        onView(withId(R.id.quick_add_product)).check(matches(withEffectiveVisibility(Visibility.GONE)))
        onView(withId(R.id.quick_add_submit)).check(matches(withText("Abrir app")))
    }
    @Test fun networkFailureKeepsDraftAndRecreationAllowsRetry() {
        launch()
        onView(withId(R.id.quick_add_product)).check(matches(hasFocus()))
        house.commandSteps.addAll(List(3) { FakeHouse.Step.NetworkDown })
        // Include every retry configured by the repository.
        house.commandSteps += FakeHouse.Step.NetworkDown
        onView(withId(R.id.quick_add_product)).perform(replaceText("Leite, Pão"))
        onView(withId(R.id.quick_add_product)).perform(closeSoftKeyboard())
        onView(withId(R.id.quick_add_submit)).perform(scrollTo(), click())
        await { it.findViewById<TextView>(R.id.quick_add_status).text.contains("Sem conexão") }
        onView(withId(R.id.quick_add_product)).check(matches(withText("Leite, Pão")))
        scenario!!.recreate()
        await { it.findViewById<Button>(R.id.quick_add_submit).isEnabled }
        onView(withId(R.id.quick_add_product)).check(matches(withText("Leite, Pão")))
        house.commandSteps.clear()
        onView(withId(R.id.quick_add_product)).perform(pressImeActionButton())
        await { it.findViewById<TextView>(R.id.quick_add_success_message).text == "2 itens adicionados" }
        assertEquals(listOf("Leite", "Pão"), house.rows.map { it.name })
    }
    @Test fun rotationRetainsTheInFlightSendAndRejectsAnotherImeSubmission() {
        val release = CompletableDeferred<Unit>()
        val calls = java.util.concurrent.atomic.AtomicInteger()
        val transport = object : CommandTransport {
            override suspend fun send(credential: AccessCredential, commandId: String, document: String): CommandOutcome {
                calls.incrementAndGet(); release.await(); return house.send(credential, commandId, document)
            }
        }
        launch(transport)
        onView(withId(R.id.quick_add_product)).perform(replaceText("Café; Ovos"), pressImeActionButton())
        await { calls.get() == 1 }
        scenario!!.recreate()
        scenario!!.onActivity {
            assertFalse(it.findViewById<Button>(R.id.quick_add_submit).isEnabled)
            it.findViewById<EditText>(R.id.quick_add_product).onEditorAction(android.view.inputmethod.EditorInfo.IME_ACTION_DONE)
        }
        assertEquals(1, calls.get())
        release.complete(Unit)
        await { it.findViewById<TextView>(R.id.quick_add_success_message).text == "2 itens adicionados" }
        assertEquals(2, house.rows.size)
    }
    @Test fun revokedAccessKeepsTheDraftAndReauthorizationRestoresThePanel() {
        launch()
        house.commandSteps += FakeHouse.Step.Unauthorized
        onView(withId(R.id.quick_add_product)).perform(replaceText("Leite"), pressImeActionButton())
        await { it.findViewById<Button>(R.id.quick_add_submit).text == "Abrir app" }
        onView(withId(R.id.quick_add_product)).check(matches(withEffectiveVisibility(Visibility.GONE)))
        onView(withId(R.id.quick_add_password)).check(matches(withEffectiveVisibility(Visibility.GONE)))
        stored = StoredAccess(AccessCredential(1, "reauthorized-test-only"))
        scenario!!.moveToState(androidx.lifecycle.Lifecycle.State.CREATED)
        scenario!!.moveToState(androidx.lifecycle.Lifecycle.State.RESUMED)
        await { it.findViewById<EditText>(R.id.quick_add_product).isShown }
        onView(withId(R.id.quick_add_product)).check(matches(withText("Leite")))
        onView(withId(R.id.quick_add_product)).perform(closeSoftKeyboard())
        onView(withId(R.id.quick_add_submit)).perform(scrollTo(), click())
        await { it.findViewById<TextView>(R.id.quick_add_success_message).text == "Leite adicionado em Laticínios" }
        assertEquals(1, house.rows.size)
    }

    @Test fun aSingleNewNameIsConfirmedWithItsCategoryAndCanBeUndone() {
        // The confirmation is on screen for only a few seconds: on a loaded machine looking at it and pressing
        // "Desfazer" can take longer than that, so this run gets a window it can act in (the panel's own delay,
        // only longer). The real 3 s are the model's default and are covered by the JVM tests.
        launch(confirmationMillis = 30_000)
        onView(withId(R.id.quick_add_product)).perform(replaceText("Leite"), pressImeActionButton())
        await { it.findViewById<TextView>(R.id.quick_add_success_message).text == "Leite adicionado em Laticínios" }
        onView(withId(R.id.quick_add_success_undo)).check(matches(withEffectiveVisibility(Visibility.VISIBLE)))
        awaitStill(R.id.quick_add_success_undo)
        onView(withId(R.id.quick_add_success_undo)).perform(scrollTo(), click())
        await { house.rows.isEmpty() }
        // The field is back, empty, for the name that was meant.
        await { it.findViewById<EditText>(R.id.quick_add_product).isShown }
        onView(withId(R.id.quick_add_product)).check(matches(withText("")))
        onView(withId(R.id.quick_add_success_undo)).check(matches(withEffectiveVisibility(Visibility.GONE)))
        assertEquals(listOf("add_items", "remove_item"), house.sent.map { org.json.JSONObject(it.second).getString("type") })
    }

    @Test fun theUndoIsNotOfferedForARevivedOrAlreadyThereName() {
        house.seed("Leite", status = "purchased")
        launch()
        onView(withId(R.id.quick_add_product)).perform(replaceText("Leite"), pressImeActionButton())
        await { it.findViewById<TextView>(R.id.quick_add_success_message).text == "Leite voltou para a lista" }
        onView(withId(R.id.quick_add_success_undo)).check(matches(withEffectiveVisibility(Visibility.GONE)))
        assertEquals(1, house.rows.size)
    }

    @Test fun namesPastTheThirtiethKeepThePanelOpenWithThemInTheField() {
        launch()
        onView(withId(R.id.quick_add_product)).perform(replaceText((1..31).joinToString(", ") { "item $it" }), pressImeActionButton())
        await {
            it.findViewById<TextView>(R.id.quick_add_status).text == "30 itens adicionados · 1 ficou no campo para adicionar em seguida" &&
                it.findViewById<EditText>(R.id.quick_add_product).text.toString() == "item 31"
        }
        assertEquals(30, house.rows.size)
        // The second send finishes the text, and the panel confirms and closes as usual.
        await { it.findViewById<Button>(R.id.quick_add_submit).isEnabled }
        onView(withId(R.id.quick_add_product)).perform(pressImeActionButton())
        await { it.findViewById<TextView>(R.id.quick_add_success_message).text.startsWith("item 31 adicionado") }
        assertEquals(31, house.rows.size)
    }

    @Test fun aNameStopsAtTheLimitInTheFieldBeforeItIsSent() {
        launch()
        onView(withId(R.id.quick_add_product)).perform(replaceText("x".repeat(140)))
        onView(withId(R.id.quick_add_product)).check(matches(withText("x".repeat(ItemNameSplitter.MAX_NAME_LENGTH))))

        // The second name keeps its own budget after a name at the limit.
        onView(withId(R.id.quick_add_product)).perform(replaceText("x".repeat(140) + ", pão"))
        onView(withId(R.id.quick_add_product)).check(matches(withText("x".repeat(ItemNameSplitter.MAX_NAME_LENGTH) + ", pão")))
        onView(withId(R.id.quick_add_product)).perform(pressImeActionButton())

        await { it.findViewById<TextView>(R.id.quick_add_success_message).text == "2 itens adicionados" }
        assertEquals(listOf("x".repeat(ItemNameSplitter.MAX_NAME_LENGTH), "pão"), house.rows.map { it.name })
    }

    @Test fun duplicateConfirmsAndClosesAfterAFewSeconds() {
        house.seed("Leite")
        launch()
        onView(withId(R.id.quick_add_product)).perform(replaceText("Leite"), pressImeActionButton())
        await { it.findViewById<TextView>(R.id.quick_add_success_message).text == "Leite já está na lista" }
        onView(withId(R.id.quick_add_success_undo)).check(matches(withEffectiveVisibility(Visibility.GONE)))
        val deadline = System.currentTimeMillis() + 4_000
        while (scenario!!.state != androidx.lifecycle.Lifecycle.State.DESTROYED && System.currentTimeMillis() < deadline) Thread.sleep(50)
        assertEquals(androidx.lifecycle.Lifecycle.State.DESTROYED, scenario!!.state)
        assertEquals(1, house.rows.size)
    }
}
