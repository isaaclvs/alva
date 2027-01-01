package net.ts.taild80ca0.atlas.twa.ui

import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import net.ts.taild80ca0.atlas.twa.MainActivity
import net.ts.taild80ca0.atlas.twa.access.*
import net.ts.taild80ca0.atlas.twa.online.FakeHouse
import net.ts.taild80ca0.atlas.twa.online.FakeHouse.Step
import net.ts.taild80ca0.atlas.twa.online.OnlineAccess
import net.ts.taild80ca0.atlas.twa.online.OnlineRepository
import net.ts.taild80ca0.atlas.twa.online.OnlineState
import net.ts.taild80ca0.atlas.twa.ui.theme.AlvaTheme
import net.ts.taild80ca0.atlas.twa.sync.CableConnector
import net.ts.taild80ca0.atlas.twa.sync.CableEvent
import net.ts.taild80ca0.atlas.twa.sync.CableSocket
import net.ts.taild80ca0.atlas.twa.sync.CommandOutcome
import net.ts.taild80ca0.atlas.twa.sync.CommandTransport
import net.ts.taild80ca0.atlas.twa.sync.ForegroundInvalidation
import net.ts.taild80ca0.atlas.twa.sync.SnapshotFixtures
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

/** The installed Compose app over the online repository, with a server in memory standing in for Rails. */
class ShoppingScreensTest {
    @org.junit.Before fun resetDevicePreferences() = kotlinx.coroutines.runBlocking {
        net.ts.taild80ca0.atlas.twa.preferences.DevicePreferencesStore(
            androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().targetContext).reset()
    }
    @get:Rule val compose = createEmptyComposeRule()
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val house = FakeHouse()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var scenario: ActivityScenario<MainActivity>? = null
    private val noNetwork = object : HouseAccessApi {
        override suspend fun pair(password: String, deviceName: String, previousToken: String?): ApiResult<AccessCredential> = error("UI must not pair")
        override suspend fun identifyHousehold(credential: AccessCredential): ApiResult<HouseholdIdentity> = error("UI must not use HTTP")
    }

    @org.junit.Before fun clearShoppingMode() { context.getSharedPreferences(SHOPPING_PREFERENCES, 0).edit().clear().commit() }

    private fun press(tag: String) = compose.onNodeWithTag(tag).performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick) { it() }

    @Test fun shoppingModeHidesControlsKeepsTheScreenAwakeAndSurvivesRecreationAndRefresh() {
        val item = house.seed("Leite")
        val repository = launch()
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("nav-list").fetchSemanticsNodes().isNotEmpty() }
        press("nav-list")
        press("start-shopping")
        compose.onNodeWithTag("list-title").assertTextEquals("Em compras")
        compose.onNodeWithTag("nav-add").assertDoesNotExist()
        compose.onNodeWithTag("house-menu").assertDoesNotExist()
        compose.onNodeWithTag("edit-${item.id}").assertDoesNotExist()
        // The search field is behind the magnifier and the bought items are out of the way, said by the chip.
        compose.onNodeWithTag("list-search").assertDoesNotExist()
        compose.onNodeWithTag("shopping-search-toggle").assertExists()
        compose.onNodeWithTag("pending-only").assertDoesNotExist()
        compose.onNodeWithTag("shopping-bought-toggle").assertDoesNotExist()
        compose.onNodeWithText("1 restante").assertExists()
        fun awake(view: android.view.View): Boolean = view.keepScreenOn || (view is android.view.ViewGroup && (0 until view.childCount).any { awake(view.getChildAt(it)) })
        scenario!!.onActivity { assertTrue(awake(it.window.decorView)) }
        assertTrue(context.getSharedPreferences(SHOPPING_PREFERENCES, 0).getLong("until", 0) > System.currentTimeMillis())
        scenario!!.recreate()
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("exit-shopping").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("add-input").assertDoesNotExist()
        kotlinx.coroutines.runBlocking { repository.refresh() }
        compose.onNodeWithTag("edit-${item.id}").assertDoesNotExist()
        compose.onNodeWithTag("item-${item.id}").performTouchInput { swipeLeft() }
        assertEquals(1, house.rows.size)
        press("item-${item.id}")
        waitForText("toast-message", "Leite marcado")
        compose.onNodeWithText("tudo pego").assertExists()
        compose.onNodeWithTag("shopping-progress").assertExists()
        press("exit-shopping")
        compose.onNodeWithTag("nav-add").assertExists()
        scenario!!.onActivity { assertFalse(awake(it.window.decorView)) }
        assertEquals("purchased", house.rows.single().status)
    }

    @Test fun shoppingModeHidesBoughtBehindACHipAndSearchBehindTheMagnifier() {
        val milk = house.seed("Leite")
        val bread = house.seed("Pão integral")
        val boughtBread = house.seed("Pão doce", status = "purchased")
        val repository = launch()
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("nav-list").fetchSemanticsNodes().isNotEmpty() }
        press("nav-list")
        press("start-shopping")
        compose.onNodeWithTag("list-title").assertTextEquals("Em compras")
        compose.onNodeWithTag("nav-add").assertDoesNotExist()
        // Neither the search field nor the switch take room: the magnifier opens the field and the chip says how
        // many bought items are out of the way.
        compose.onNodeWithTag("list-search").assertDoesNotExist()
        compose.onNodeWithTag("pending-only").assertDoesNotExist()
        compose.onNodeWithTag("shopping-search-toggle").assertExists()
        compose.onNodeWithTag("item-${boughtBread.id}").assertDoesNotExist()
        compose.onNodeWithTag("shopping-bought-toggle").assertTextEquals("Mostrar comprados (1)")
        // The footer controls keep the 48dp touch target of the rest of the app (#145).
        compose.onNodeWithTag("shopping-search-toggle").assertHeightIsAtLeast(androidx.compose.ui.unit.Dp(48f))
        compose.onNodeWithTag("shopping-bought-toggle").assertHeightIsAtLeast(androidx.compose.ui.unit.Dp(48f))
        fun assertWholeSnapshotCounts() {
            compose.onNodeWithTag("list-summary").assertTextEquals("2 pendentes · 1 comprado")
            compose.onNodeWithTag("shopping-progress").assert(SemanticsMatcher("1 of 3 bought") {
                val range = it.config[androidx.compose.ui.semantics.SemanticsProperties.ProgressBarRangeInfo]
                range.current == 1f && range.range.endInclusive == 3f
            })
        }
        assertWholeSnapshotCounts()
        assertTrue(house.sent.isEmpty())

        // The chip brings the bought items back, and takes them away again.
        press("shopping-bought-toggle")
        compose.onNodeWithTag("item-${boughtBread.id}").assertExists()
        compose.onNodeWithTag("shopping-bought-toggle").assertTextEquals("Só pendentes")
        press("shopping-bought-toggle")
        compose.onNodeWithTag("item-${boughtBread.id}").assertDoesNotExist()

        // The magnifier opens the search field; it filters only on what is on screen.
        press("shopping-search-toggle")
        compose.onNodeWithTag("list-search").assertIsDisplayed().performTextInput("PAO")
        compose.onNodeWithTag("list-search").performImeAction()
        compose.onNodeWithTag("item-${milk.id}").assertDoesNotExist()
        compose.onNodeWithTag("item-${bread.id}").assertExists()
        compose.onNodeWithTag("item-${boughtBread.id}").assertDoesNotExist()
        assertWholeSnapshotCounts()

        // A refresh that brings a new matching item keeps the query and the bought items out of the way.
        val newBread = house.seed("Pão francês")
        kotlinx.coroutines.runBlocking { repository.refresh() }
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("item-${newBread.id}").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("list-search").assertTextContains("PAO")
        compose.onNodeWithTag("item-${boughtBread.id}").assertDoesNotExist()
        compose.onNodeWithTag("list-summary").assertTextEquals("3 pendentes · 1 comprado")

        // Marking with the filter on removes the row from view; the undo brings it back.
        press("item-${bread.id}")
        waitForText("toast-message", "Pão integral marcado")
        compose.onNodeWithTag("item-${bread.id}").assertDoesNotExist()
        press("toast-undo")
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("item-${bread.id}").fetchSemanticsNodes().isNotEmpty() }
        assertEquals(listOf("set_item_state", "undo_item_state"), commandTypes())

        // The magnifier closes the field again; a query stays in place, so it keeps the accent.
        press("shopping-search-toggle")
        compose.onNodeWithTag("list-search").assertDoesNotExist()
        compose.onNodeWithTag("shopping-search-toggle").assertExists()

        press("exit-shopping")
        compose.onNodeWithTag("nav-add").assertExists()
        press("nav-list")
        compose.onNodeWithTag("pending-only").assertIsOff()
        compose.onNodeWithTag("list-search").assert(SemanticsMatcher("search cleared") {
            it.config[androidx.compose.ui.semantics.SemanticsProperties.EditableText].text.isEmpty()
        })
        assertEquals(2, house.sent.size)
    }

    @Test fun aSectionWhoseItemsAreAllBoughtStillSaysTudoPegoWhileShopping() {
        house.seed("Leite", status = "purchased")
        house.categories = listOf(
            SnapshotFixtures.category(SnapshotFixtures.DAIRY, "Laticínios", 2),
            SnapshotFixtures.category(fruit, "Hortifruti", 1),
        )
        house.seed("Maçã", category = fruit)
        openList()
        press("start-shopping")
        compose.onNodeWithTag("item-${house.named("Maçã").single().id}").assertExists()
        compose.onNodeWithTag("category-Laticínios").assertExists()
        compose.onNodeWithText("tudo pego").assertExists()
        compose.onNodeWithTag("item-${house.named("Leite").single().id}").assertDoesNotExist()
    }

    @Test fun editingBlocksShoppingWithoutLosingTheDraftAndExitClearsSearch() {
        val item = house.seed("Leite")
        openList()
        press("edit-${item.id}")
        compose.onNodeWithTag("edit-name").performTextReplacement("Rascunho")
        compose.onNodeWithTag("start-shopping").assertIsNotEnabled()
        press("start-shopping")
        compose.onNodeWithTag("edit-name").assertTextEquals("Rascunho").assertIsFocused()
        compose.onNodeWithTag("exit-shopping").assertDoesNotExist()
        press("edit-cancel")
        compose.onNodeWithTag("list-search").performTextInput("Leite")
        press("start-shopping")
        press("exit-shopping")
        compose.onNodeWithTag("list-search").assert(SemanticsMatcher("search cleared") {
            it.config[androidx.compose.ui.semantics.SemanticsProperties.EditableText].text.isEmpty()
        })
    }

    @Test fun aSavedModeStartsDirectlyOnTheListAndAnExpiredOneDoesNot() {
        house.seed("Leite", status = "purchased")
        context.getSharedPreferences(SHOPPING_PREFERENCES, 0).edit().putLong("until", System.currentTimeMillis() + 60_000).commit()
        launch()
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("exit-shopping").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("add-input").assertDoesNotExist()
        compose.onNodeWithText("tudo pego").assertExists()
        press("exit-shopping")
        context.getSharedPreferences(SHOPPING_PREFERENCES, 0).edit().putLong("until", System.currentTimeMillis() - 1).commit()
        scenario!!.close()
        scenario = ActivityScenario.launch(MainActivity::class.java)
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("add-input").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("exit-shopping").assertDoesNotExist()
        press("nav-list")
        compose.onNodeWithTag("start-shopping").assertExists()
    }

    @Test fun onlyASuccessfulShoppingTickRequestsHapticFeedback() {
        val item = house.seed("Leite")
        val repository = launch()
        val ticks = java.util.concurrent.atomic.AtomicInteger()
        val haptic = object : androidx.compose.ui.hapticfeedback.HapticFeedback {
            override fun performHapticFeedback(hapticFeedbackType: androidx.compose.ui.hapticfeedback.HapticFeedbackType) { ticks.incrementAndGet() }
        }
        scenario!!.onActivity { activity -> activity.setContent {
            androidx.compose.runtime.CompositionLocalProvider(androidx.compose.ui.platform.LocalHapticFeedback provides haptic) {
                AlvaTheme { ShoppingScreens(repository) }
            }
        } }
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("nav-list").fetchSemanticsNodes().isNotEmpty() }
        press("nav-list")
        press("start-shopping")
        house.commandSteps += Step.ServerError
        press("item-${item.id}")
        waitForText("feedback-message", "O servidor não está disponível agora")
        assertEquals(0, ticks.get())
        press("item-${item.id}")
        waitForText("toast-message", "Leite marcado")
        assertEquals(1, ticks.get())
    }

    private fun finishPurchase() {
        compose.onNode(hasScrollToNodeAction()).performScrollToNode(hasTestTag("finish-shopping"))
        press("finish-shopping")
    }

    @Test fun finishingArchivesPurchasedLeavesPendingAndOffersLocalUndo() {
        val bought = house.seed("Leite", status = "purchased")
        val pending = house.seed("Pão")
        openList()
        finishPurchase()
        waitForText("toast-message", "Compra guardada no histórico")
        val layout = ArrayList<androidx.compose.ui.text.TextLayoutResult>()
        compose.onNodeWithTag("toast-message").performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.GetTextLayoutResult) { it(layout) }
        assertFalse("the toast is not cut", layout.single().isLineEllipsized(layout.single().lineCount - 1))
        assertEquals(listOf(pending.id), house.rows.map { it.id })
        assertEquals(bought.id, house.trips.values.single().single().id)
        compose.onNodeWithTag("finish-shopping").assertDoesNotExist()
        press("toast-undo")
        compose.waitUntil(10_000) { house.trips.isEmpty() }
        compose.onNode(hasScrollToNodeAction()).performScrollToNode(hasTestTag("item-${bought.id}"))
        compose.onNodeWithTag("item-${bought.id}").assertIsOn()
        assertEquals("pending", pending.status)
        assertEquals(listOf("finish_shopping", "undo_shopping"), commandTypes())
    }

    @Test fun finishingAndUndoKeepShoppingModeAndTheButtonAppearsOnlyOnce() {
        house.seed("Leite", status = "purchased")
        openList()
        press("start-shopping")
        compose.onAllNodesWithTag("finish-shopping").assertCountEquals(1)
        compose.onNodeWithText("Guarda", substring = true).assertDoesNotExist()
        press("finish-shopping")
        waitForText("toast-message", "Compra guardada no histórico")
        compose.onNodeWithTag("exit-shopping").assertExists()
        compose.onNodeWithTag("finish-shopping").assertDoesNotExist()
        press("toast-undo")
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("finish-shopping").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("exit-shopping").assertExists()
        compose.onNodeWithTag("nav-add").assertDoesNotExist()
    }

    @Test fun compraFeitaStaysOnOneLineBesideTheOtherFooterControls() {
        house.seed("Leite")
        repeat(12) { house.seed("Comprado $it", status = "purchased") }
        openList()
        press("start-shopping")
        compose.onNodeWithTag("shopping-bought-toggle").assertTextEquals("Mostrar comprados (12)")
        val layout = ArrayList<androidx.compose.ui.text.TextLayoutResult>()
        compose.onNodeWithTag("finish-shopping").assertIsDisplayed()
            .performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.GetTextLayoutResult) { it(layout) }
        assertEquals(1, layout.single().lineCount)
        val line = layout.single().getLineRight(0) - layout.single().getLineLeft(0)
        assertTrue("the label is not cut", line <= layout.single().size.width + 1)
    }

    private fun waitForTag(tag: String) = compose.waitUntil(10_000) { compose.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty() }

    @Test fun buyingEverythingPointsToCompraFeitaAndFinishingSaysTheListIsClean() {
        val milk = house.seed("Leite")
        openList()
        press("start-shopping")
        compose.onNodeWithTag("shopping-all-taken").assertDoesNotExist()
        press("item-${milk.id}")
        waitForTag("shopping-all-taken")
        compose.onNodeWithTag("shopping-all-taken").assertIsDisplayed()
            .assertTextEquals("Tudo pego. Toque em Compra feita para fechar.")
        compose.onNodeWithTag("filter-empty").assertDoesNotExist()
        // With the bought items on screen there is nothing hidden to explain.
        press("shopping-bought-toggle")
        compose.onNodeWithTag("shopping-all-taken").assertDoesNotExist()
        press("shopping-bought-toggle")

        press("finish-shopping")
        waitForTag("shopping-done")
        compose.onNodeWithTag("shopping-done-message").assertIsDisplayed().assertTextEquals("Tudo comprado. A lista está limpa.")
        compose.onNodeWithTag("shopping-all-taken").assertDoesNotExist()
        compose.onNodeWithTag("filter-empty").assertDoesNotExist()
        compose.onNodeWithTag("nav-add").assertDoesNotExist()
        compose.onNodeWithTag("shopping-done-exit").assertTextEquals("Sair das compras").assertHeightIsAtLeast(androidx.compose.ui.unit.Dp(48f))

        press("shopping-done-exit")
        compose.onNodeWithTag("nav-add").assertExists()
        compose.onNodeWithTag("shopping-done").assertDoesNotExist()
        compose.onNodeWithTag("list-empty").assertExists()
    }

    @Test fun undoingTheFinishAndANewItemTakeTheCleanListMessageAway() {
        house.seed("Leite", status = "purchased")
        val repository = launch()
        waitForTag("nav-list")
        press("nav-list")
        press("start-shopping")
        press("finish-shopping")
        waitForTag("shopping-done")
        press("toast-undo")
        waitForTag("shopping-all-taken")
        compose.onNodeWithTag("shopping-done").assertDoesNotExist()

        press("finish-shopping")
        waitForTag("shopping-done")
        val bread = house.seed("Pão") // the other phone
        kotlinx.coroutines.runBlocking { repository.refresh() }
        waitForTag("item-${bread.id}")
        compose.onNodeWithTag("shopping-done").assertDoesNotExist()
        compose.onNodeWithTag("shopping-all-taken").assertDoesNotExist()
        compose.onNodeWithTag("exit-shopping").assertExists()
    }

    @Test fun aSearchWithoutResultsWhileShoppingStillSaysNothingWasFound() {
        house.seed("Leite", status = "purchased")
        openList()
        press("start-shopping")
        press("shopping-search-toggle")
        compose.onNodeWithTag("list-search").performTextInput("arroz")
        waitForTag("filter-empty")
        compose.onNodeWithTag("filter-empty").assertTextEquals("Nenhum item encontrado.")
        compose.onNodeWithTag("shopping-all-taken").assertDoesNotExist()
        press("finish-shopping")
        waitForText("list-summary", "Nada na lista")
        compose.onNodeWithTag("filter-empty").assertExists()
        compose.onNodeWithTag("shopping-done").assertDoesNotExist()
        press("clear-search")
        waitForTag("shopping-done")
    }

    @Test fun aRefusedFinishShowsTheConflictWithoutPartialArchiving() {
        house.seed("Leite", status = "purchased")
        house.seed("Pão", status = "purchased")
        openList()
        house.commandSteps += Step.Refuse(409, "precondition_failed")
        finishPurchase()
        waitForText("feedback-message", "A lista mudou em outro aparelho")
        assertEquals(2, house.rows.size)
        assertTrue(house.trips.isEmpty())
        compose.onNodeWithTag("toast-undo").assertDoesNotExist()
    }

    @Test fun noPurchasedItemsHideTheFinishButton() {
        house.seed("Leite")
        openList()
        compose.onNodeWithTag("finish-shopping").assertDoesNotExist()
        press("start-shopping")
        compose.onNodeWithTag("finish-shopping").assertDoesNotExist()
    }

    @Test fun aFinishInFlightDisablesAnotherSubmission() {
        house.seed("Leite", status = "purchased")
        val release = CompletableDeferred<Unit>()
        val calls = java.util.concurrent.atomic.AtomicInteger()
        val transport = object : CommandTransport {
            override suspend fun send(credential: AccessCredential, commandId: String, document: String): CommandOutcome {
                calls.incrementAndGet()
                release.await()
                return house.send(credential, commandId, document)
            }
        }
        launch(commands = transport)
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("nav-list").fetchSemanticsNodes().isNotEmpty() }
        press("nav-list")
        finishPurchase()
        compose.waitUntil(10_000) { calls.get() == 1 }
        compose.onNodeWithTag("finish-shopping").assertIsNotEnabled()
        press("finish-shopping")
        assertEquals(1, calls.get())
        release.complete(Unit)
        waitForText("toast-message", "Compra guardada no histórico")
        assertEquals(1, house.trips.size)
    }

    @Test fun menuPreferencesSurviveANewActivityAndRestoreTheLastScreen() {
        house.seed("Leite")
        launchLoaded()
        press("house-menu")
        compose.onNodeWithTag("export-pdf").assertDoesNotExist()
        press("toggle-theme")
        val store = net.ts.taild80ca0.atlas.twa.preferences.DevicePreferencesStore(context)
        compose.waitUntil(10_000) { kotlinx.coroutines.runBlocking { !store.values.first().dark } }
        press("house-menu")
        compose.onNodeWithText("Tema escuro").assertExists()
        press("color-Pink")
        compose.waitUntil(10_000) { kotlinx.coroutines.runBlocking { store.values.first().color == net.ts.taild80ca0.atlas.twa.ui.theme.AlvaColor.Pink } }
        press("nav-list")
        compose.waitUntil(10_000) { kotlinx.coroutines.runBlocking { store.values.first().screen == "list" } }
        scenario!!.close()
        scenario = ActivityScenario.launch(MainActivity::class.java)
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("list-title").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("add-input").assertDoesNotExist()
        press("house-menu")
        compose.onNodeWithText("Tema escuro").assertExists()
        compose.onNodeWithTag("color-Pink").assertIsSelected()
        compose.onNodeWithTag("export-pdf").assertExists()
    }

    @Test fun savedShoppingModeForcesListWithoutOverwritingTheSavedScreen() {
        house.seed("Leite")
        val store = net.ts.taild80ca0.atlas.twa.preferences.DevicePreferencesStore(context)
        kotlinx.coroutines.runBlocking { store.screen("add") }
        context.getSharedPreferences(SHOPPING_PREFERENCES, 0).edit().putLong("until", System.currentTimeMillis() + 60_000).commit()
        launch()
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("exit-shopping").fetchSemanticsNodes().isNotEmpty() }
        assertEquals("add", kotlinx.coroutines.runBlocking { store.values.first().screen })
        compose.onNodeWithTag("house-menu").assertDoesNotExist()
        compose.onNodeWithTag("add-input").assertDoesNotExist()
    }

    private fun launch(
        commands: CommandTransport = house,
        foreground: ((HouseAccess, OnlineRepository) -> ForegroundInvalidation)? = null,
    ): OnlineRepository {
        val vault = object : CredentialVault {
            override fun read() = VaultRead.Found(StoredAccess(AccessCredential(1, "test-only")))
            override fun write(access: StoredAccess) = error("opening must not write credentials")
        }
        val access = HouseAccess(vault, noNetwork, InMemoryHouseholdBinding())
        val repository = OnlineRepository(OnlineAccess.of(access), house, commands, scope, pause = {})
        AccessGraph.install(access, online = repository, foreground = foreground?.invoke(access, repository))
        scenario = ActivityScenario.launch(MainActivity::class.java)
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("shopping-home").fetchSemanticsNodes().isNotEmpty() }
        return repository
    }

    private fun launchLoaded() {
        launch()
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("add-input").fetchSemanticsNodes().isNotEmpty() }
    }

    @After fun cleanup() {
        scenario?.close()
        context.getSharedPreferences(SHOPPING_PREFERENCES, 0).edit().clear().commit()
        AccessGraph.install(null)
        scope.cancel()
    }

    private fun waitForText(tag: String, text: String) {
        compose.waitUntil(10_000) {
            compose.onAllNodes(hasTestTag(tag) and hasText(text, substring = true)).fetchSemanticsNodes().isNotEmpty()
        }
    }

    private fun assertMarked(id: String, checked: Boolean) {
        val value = if (checked) androidx.compose.ui.state.ToggleableState.On else androidx.compose.ui.state.ToggleableState.Off
        compose.waitUntil(10_000) {
            compose.onAllNodes(hasTestTag("item-$id") and SemanticsMatcher.expectValue(
                androidx.compose.ui.semantics.SemanticsProperties.ToggleableState, value,
            )).fetchSemanticsNodes().isNotEmpty()
        }
    }

    /**
     * Waits until the bounds of [tag] stop changing. Switching screens hides the keyboard and the content moves while
     * it slides away, so a real touch injected at that moment lands somewhere else. Tests that click through the
     * semantics action do not depend on this; the ones that must prove a real touch does call it first.
     */
    private fun settle(tag: String) {
        var last = compose.onNodeWithTag(tag).getUnclippedBoundsInRoot()
        var steady = 0
        val deadline = System.currentTimeMillis() + 10_000
        while (steady < 4) {
            check(System.currentTimeMillis() < deadline) { "the layout never settled: $tag at $last" }
            Thread.sleep(50)
            compose.waitForIdle()
            val now = compose.onNodeWithTag(tag).getUnclippedBoundsInRoot()
            steady = if (now == last) steady + 1 else 0
            last = now
        }
    }

    /**
     * Scrolls the Lista to the row. A notice card above the list takes room from it, and on a small phone that leaves
     * the row out of view, where the LazyColumn does not compose it at all.
     */
    private fun showRow(id: String) {
        compose.onNode(hasScrollToNodeAction()).performScrollToNode(hasTestTag("item-$id"))
    }

    /** A real touch on the row, once its layout stopped moving: what a thumb does, without a tap at stale coordinates. */
    private fun tap(id: String) {
        settle("item-$id")
        compose.onNodeWithTag("item-$id").performTouchInput { click() }
    }

    /**
     * Waits for the Só pendentes switch to be [on] (or off) and asserts it there. The switch is toggled through an
     * action, which recomposes the screen afterwards, and a screen that was rebuilt (navigation, recreation, a
     * reload) only shows the filter once it exists: reading it without waiting reads the previous screen.
     */
    private fun assertPendingOnly(on: Boolean) {
        val value = if (on) androidx.compose.ui.state.ToggleableState.On else androidx.compose.ui.state.ToggleableState.Off
        compose.waitUntil(10_000) {
            compose.onAllNodes(hasTestTag("pending-only") and SemanticsMatcher.expectValue(
                androidx.compose.ui.semantics.SemanticsProperties.ToggleableState, value,
            )).fetchSemanticsNodes().isNotEmpty()
        }
        if (on) compose.onNodeWithTag("pending-only").assertIsOn() else compose.onNodeWithTag("pending-only").assertIsOff()
    }

    private val emptyInput = SemanticsMatcher("editable text is empty") {
        it.config[androidx.compose.ui.semantics.SemanticsProperties.EditableText].text.isEmpty()
    }

    private fun submit(text: String) {
        compose.onNodeWithTag("add-input").performTextInput(text)
        compose.onNodeWithTag("save-add").assertIsDisplayed()
        // Exercise the real Done action without racing IME/layout animation coordinates.
        compose.onNodeWithTag("add-input").performImeAction()
    }

    @Test fun addsMultipleNamesThroughTheServerThenMarksAndUnmarks() {
        launchLoaded()
        compose.onNodeWithTag("add-input").assertIsFocused()
        submit("Leite, Pão; Ovos\nLeite")
        waitForText("feedback", "3 itens adicionados")
        compose.waitUntil(10_000) { compose.onAllNodes(hasTestTag("add-input") and emptyInput).fetchSemanticsNodes().isNotEmpty() }
        assertEquals(listOf("Leite", "Pão", "Ovos"), house.rows.map { it.name })
        compose.onNodeWithText("Alva").assertIsDisplayed()

        compose.onNodeWithTag("nav-list").performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick) { it() }
        waitForText("list-summary", "3 pendentes")
        val id = house.named("Leite").single().id
        compose.onNodeWithTag("item-$id").performClick()
        assertMarked(id, true)
        waitForText("list-summary", "2 pendentes · 1 comprado")
        assertEquals("purchased", house.named("Leite").single().status)

        compose.onNodeWithTag("item-$id").performClick()
        assertMarked(id, false)
        assertEquals("pending", house.named("Leite").single().status)
    }

    @Test fun openingReadsTheServersListGroupedByCategory() {
        house.seed("Leite")
        house.seed("Pão", status = "purchased")
        launch()
        compose.onNodeWithTag("nav-list").performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick) { it() }
        waitForText("list-summary", "1 pendente · 1 comprado")
        compose.onNodeWithText("Laticínios", substring = true).assertIsDisplayed()
        compose.onNodeWithTag("item-${house.named("Pão").single().id}").assertIsOn()
        assertEquals("the list was read from the server, not from a copy", 1, house.fetches)
    }

    @Test fun warnsAboutDuplicatesWhileTypingAndReportsWhatTheServerSaid() {
        house.seed("Leite")
        launch()
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("add-input").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("add-input").performTextInput("leite")
        waitForText("duplicate-hint", "Leite já está na lista")
        // The hint and the suggestion open under the field: they move the button and, on a short phone with the
        // keyboard up, scroll it out of view.
        settle("save-add")
        compose.onNodeWithTag("save-add").performScrollTo().performClick()
        waitForText("feedback", "Leite já está na lista")
        assertEquals(1, house.rows.size)
    }

    @Test fun withoutNetworkTheTextStaysAndNothingIsStoredForLater() {
        launchLoaded()
        house.commandSteps += listOf(Step.NetworkDown, Step.NetworkDown, Step.NetworkDown)
        compose.onNodeWithTag("add-input").performTextInput("Café")
        compose.onNodeWithTag("save-add").performClick()
        waitForText("feedback", "Sem conexão com o servidor")
        compose.onNodeWithTag("feedback").assertTextContains("Seu texto foi mantido", substring = true)
        compose.onNodeWithTag("add-input").assertTextContains("Café")
        assertTrue(house.rows.isEmpty())

        // Nothing was queued: only repeating the action adds it, once.
        compose.onNodeWithTag("save-add").performClick()
        waitForText("feedback", "Café adicionado em Outros")
        assertEquals(listOf("Café"), house.rows.map { it.name })
        assertEquals(4, house.sent.size)
    }

    @Test fun aServerErrorKeepsTheTextToo() {
        launchLoaded()
        house.commandSteps += Step.ServerError
        compose.onNodeWithTag("add-input").performTextInput("Café")
        compose.onNodeWithTag("save-add").performClick()
        waitForText("feedback", "O servidor não está disponível agora")
        compose.onNodeWithTag("add-input").assertTextContains("Café")
        assertTrue(house.rows.isEmpty())
    }

    @Test fun aMarkThatCannotBeSentSaysSoAndTheItemStaysAsItWas() {
        val leite = house.seed("Leite")
        launch()
        compose.onNodeWithTag("nav-list").performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick) { it() }
        waitForText("list-summary", "1 pendente")
        house.commandSteps += listOf(Step.NetworkDown, Step.NetworkDown, Step.NetworkDown)
        tap(leite.id)
        waitForText("feedback-message", "Sem conexão com o servidor")
        compose.onNodeWithTag("toast-undo").assertDoesNotExist()
        showRow(leite.id)
        assertMarked(leite.id, false)
        assertEquals("pending", leite.status)
    }

    @Test fun whenTheListCannotBeReadItSaysWhyAndReadsAgainOnRequest() {
        house.seed("Leite")
        house.snapshotSteps += Step.NetworkDown
        launch()
        waitForText("load-failed", "Sem conexão com o servidor")
        compose.onNodeWithTag("reload").performClick()
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("add-input").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("nav-list").performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick) { it() }
        waitForText("list-summary", "1 pendente")
    }

    @Test fun aFailedReloadKeepsTheListAndFlagsItAsPossiblyOutOfDate() {
        house.seed("Leite")
        launch()
        compose.onNodeWithTag("nav-list").performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick) { it() }
        waitForText("list-summary", "1 pendente")
        house.snapshotSteps += Step.NetworkDown
        scenario!!.moveToState(androidx.lifecycle.Lifecycle.State.CREATED)
        scenario!!.moveToState(androidx.lifecycle.Lifecycle.State.RESUMED)
        waitForText("connection-notice", "Sem conexão com o servidor")
        waitForText("list-summary", "1 pendente")
        compose.onNodeWithTag("reload").performClick()
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("connection-notice").fetchSemanticsNodes().isEmpty() }
        waitForText("list-summary", "1 pendente")
    }

    @Test fun resumingTheAppReadsTheListAgain() {
        launch()
        // The keyboard is still moving the navigation bar after the Add field takes focus.
        compose.onNodeWithTag("nav-list").performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick) { it() }
        waitForText("list-summary", "Nada na lista")
        scenario!!.moveToState(androidx.lifecycle.Lifecycle.State.CREATED)
        house.seed("Leite") // another phone added it while this app was in the background
        scenario!!.moveToState(androidx.lifecycle.Lifecycle.State.RESUMED)
        waitForText("list-summary", "1 pendente")
    }

    @Test fun theLiveSignalReadsTheListAgain() {
        val connections = java.util.concurrent.LinkedBlockingQueue<(CableEvent) -> Unit>()
        launch(foreground = { access, repository ->
            ForegroundInvalidation(
                access, ServerEndpoint.parse("http://127.0.0.1:3010"), repository, scope,
                CableConnector { _, _, receive -> connections.add(receive); CableSocket { } },
            )
        })
        val receive = connections.poll(10, java.util.concurrent.TimeUnit.SECONDS)!!
        compose.onNodeWithTag("nav-list").performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick) { it() }
        waitForText("list-summary", "Nada na lista")
        receive(CableEvent.Subscribed)
        house.seed("Leite") // the other phone adds
        receive(CableEvent.Invalidated(900, 0))
        waitForText("list-summary", "1 pendente")
    }

    @Test fun liveSubscriptionClosesWhenPausedAndReopensOnResume() {
        val opened = java.util.concurrent.atomic.AtomicInteger()
        val closed = java.util.concurrent.atomic.AtomicInteger()
        launch(foreground = { access, repository ->
            ForegroundInvalidation(
                access, ServerEndpoint.parse("http://127.0.0.1:3010"), repository, scope,
                CableConnector { _, _, _ -> opened.incrementAndGet(); CableSocket { closed.incrementAndGet() } },
            )
        })
        compose.waitUntil(10_000) { opened.get() == 1 }
        scenario!!.moveToState(androidx.lifecycle.Lifecycle.State.CREATED)
        compose.waitUntil(10_000) { closed.get() == 1 }
        scenario!!.moveToState(androidx.lifecycle.Lifecycle.State.RESUMED)
        compose.waitUntil(10_000) { opened.get() == 2 }
        assertEquals(1, closed.get())
    }

    @Test fun typingDuringTheRequestIsPreservedAndRotationKeepsDraftAndScreen() {
        val release = CompletableDeferred<Unit>()
        val entered = CompletableDeferred<Unit>()
        val slow = object : CommandTransport {
            override suspend fun send(credential: AccessCredential, commandId: String, document: String): CommandOutcome {
                entered.complete(Unit)
                release.await()
                return house.send(credential, commandId, document)
            }
        }
        launch(commands = slow)
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("add-input").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("add-input").performTextInput("Leite")
        compose.onNodeWithTag("save-add").performClick()
        compose.waitUntil(10_000) { entered.isCompleted }
        compose.onNodeWithTag("add-input").performTextReplacement("Pão")
        release.complete(Unit)
        waitForText("feedback", "Leite adicionado em Laticínios")
        compose.onNodeWithTag("add-input").assertTextContains("Pão")
        scenario!!.recreate()
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("add-input").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("add-input").assertTextContains("Pão")
        compose.onNodeWithTag("nav-list").performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick) { it() }
        scenario!!.recreate()
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("nav-list").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("nav-list").assertIsSelected()
        compose.onNodeWithText("Leite").assertIsDisplayed()
        compose.onNodeWithTag("add-input").assertDoesNotExist()
    }

    @Test fun repeatedNavigationOnlyFocusesTheAttachedAddField() {
        launchLoaded()
        repeat(10) {
            compose.onNodeWithTag("nav-list").performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick) { it() }
            compose.waitUntil(10_000) { compose.onAllNodesWithTag("add-input").fetchSemanticsNodes().isEmpty() }
            compose.onNodeWithTag("nav-list").assertIsSelected()
            compose.onNodeWithTag("nav-add").performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick) { it() }
            compose.waitUntil(10_000) {
                compose.onAllNodes(hasTestTag("add-input") and SemanticsMatcher.expectValue(
                    androidx.compose.ui.semantics.SemanticsProperties.Focused, true,
                )).fetchSemanticsNodes().isNotEmpty()
            }
        }
        assertTrue(house.sent.isEmpty())
    }

    @Test fun noOfflineMachineryIsOnScreen() {
        launchLoaded()
        compose.onNodeWithTag("nav-list").performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick) { it() }
        listOf("sync-status", "sync-now", "conflicts-expand").forEach { tag ->
            assertTrue(tag, compose.onAllNodesWithTag(tag).fetchSemanticsNodes().isEmpty())
        }
        compose.onNodeWithText("Aguardando", substring = true).assertDoesNotExist()
        compose.onNodeWithText("sem internet", substring = true).assertDoesNotExist()
        compose.onNodeWithText("Pronto para adicionar", substring = true).assertDoesNotExist()
    }

    // ---- Lista (#98) -------------------------------------------------------------------------------------

    private val fruit = "c0000000-0000-4000-8000-000000000003"

    private fun seedCategories() {
        house.categories = listOf(
            SnapshotFixtures.category(SnapshotFixtures.OTHERS, "Outros", 99),
            SnapshotFixtures.category(SnapshotFixtures.DAIRY, "Laticínios", 2),
            SnapshotFixtures.category(fruit, "Hortifruti", 1),
        )
    }

    private fun top(tag: String) = compose.onNodeWithTag(tag).getBoundsInRoot().top

    private fun openList() {
        launch()
        // The list is read before the first tap, so the tap is never lost to the screen still loading.
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("add-input").fetchSemanticsNodes().isNotEmpty() }
        // The semantics action, not a tap at the pill's coordinates: the keyboard of the Add screen is still
        // sliding in and moves the bar under a tap.
        compose.onNodeWithTag("nav-list").performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick) { it() }
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("list-summary").fetchSemanticsNodes().isNotEmpty() }
    }

    private fun commandTypes() = house.sent.map { JSONObject(it.second).getString("type") }

    @Test fun theInlineRemoveButtonUsesTheSameUndoAsSwipe() {
        val item = house.seed("Leite", status = "purchased")
        openList()
        compose.onNodeWithTag("edit-${item.id}").performClick()
        compose.onNodeWithTag("remove-item").performScrollTo().performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick) { it() }
        waitForText("toast-message", "Leite removido")
        compose.onNodeWithTag("edit-name").assertDoesNotExist()
        compose.onNodeWithTag("toast-undo").performClick()
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("item-${item.id}").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("item-${item.id}").assertIsOn()
        assertEquals(listOf("remove_item", "undo_remove"), commandTypes())
    }

    @Test fun editingRenamesInPlaceAndCancelKeepsTheOriginal() {
        val item = house.seed("Leite")
        openList()
        compose.onNodeWithTag("edit-${item.id}").performClick()
        compose.onNodeWithTag("edit-name").performTextReplacement("Café")
        compose.onNodeWithTag("edit-cancel").performScrollTo().performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick) { it() }
        compose.onNodeWithText("Leite").assertIsDisplayed()
        assertTrue(house.sent.isEmpty())
        compose.onNodeWithTag("edit-${item.id}").performClick()
        compose.onNodeWithTag("edit-name").performTextReplacement("Café")
        compose.onNodeWithTag("edit-category").performScrollTo().performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick) { it() }
        compose.onNodeWithTag("edit-category-Mercearia").performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick) { it() }
        compose.onNodeWithTag("edit-save").performScrollTo().performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick) { it() }
        compose.waitUntil(10_000) { house.rows.single().name == "Café" }
        assertEquals(FakeHouse.PANTRY, house.learned["café"])
        compose.onNodeWithTag("edit-name").assertDoesNotExist()
        assertEquals(listOf("correct_item"), commandTypes())
    }

    @Test fun aConflictKeepsTheDraftAndTheNextSaveUsesTheReviewedVersion() {
        val item = house.seed("Leite")
        val repository = launch()
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("add-input").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("nav-list").performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick) { it() }
        compose.onNodeWithTag("edit-${item.id}").performClick()
        compose.onNodeWithTag("edit-name").performTextReplacement("Café")
        item.lock++
        kotlinx.coroutines.runBlocking { repository.refresh() }
        compose.onNodeWithTag("edit-save").performScrollTo().performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick) { it() }
        waitForText("edit-error", "A lista mudou")
        compose.onNodeWithTag("edit-name").assertTextContains("Café")
        assertEquals("Leite", item.name)
        scenario!!.recreate()
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("edit-name").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("edit-name").assertTextContains("Café")
        compose.onNodeWithTag("edit-save").performScrollTo().performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick) { it() }
        compose.waitUntil(10_000) { item.name == "Café" }
    }

    @Test fun blankEditAndNetworkFailureKeepWhatWasTyped() {
        val item = house.seed("Leite")
        openList()
        compose.onNodeWithTag("edit-${item.id}").performClick()
        compose.onNodeWithTag("edit-name").performTextReplacement("")
        compose.onNodeWithTag("edit-save").performScrollTo().performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick) { it() }
        waitForText("edit-error", "Digite um nome")
        assertTrue(house.sent.isEmpty())
        // The reason is also the field's own error, read with it (the PWA's aria-describedby), and the form names what it removes.
        compose.onNodeWithTag("edit-name").assert(SemanticsMatcher("reports the error") {
            it.config.getOrNull(androidx.compose.ui.semantics.SemanticsProperties.Error)?.contains("Digite um nome") == true
        })
        compose.onNodeWithTag("remove-item").assertContentDescriptionEquals("Remover Leite")
        compose.onNodeWithTag("edit-name").assertHeightIsAtLeast(48.dp)
        compose.onNodeWithTag("edit-name").performTextReplacement("Café")
        house.commandSteps += Step.ServerError
        compose.onNodeWithTag("edit-save").performScrollTo().performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick) { it() }
        waitForText("edit-error", "Seu texto foi mantido")
        compose.onNodeWithTag("edit-name").assertTextContains("Café")
        assertEquals("Leite", item.name)
    }

    @Test fun searchAndPendingFilterCombineWithoutChangingCategoryCounts() {
        val pending = house.seed("Pão integral")
        val bought = house.seed("Pão doce", status = "purchased")
        openList()
        compose.onNodeWithTag("list-search").assertIsNotFocused().performTextInput("PAO")
        compose.onNodeWithTag("list-search").performImeAction()
        compose.onNode(hasScrollToNodeAction()).performScrollToNode(hasTestTag("item-${pending.id}"))
        compose.onNodeWithTag("item-${pending.id}").assertExists()
        compose.onNode(hasScrollToNodeAction()).performScrollToNode(hasTestTag("item-${bought.id}"))
        compose.onNodeWithTag("item-${bought.id}").assertExists()
        press("pending-only")
        compose.onNodeWithTag("item-${bought.id}").assertDoesNotExist()
        compose.onNodeWithTag("category-count-Laticínios").assertTextEquals("1/2")
        compose.onNodeWithTag("list-summary").assertTextEquals("1 pendente · 1 comprado")
        compose.onNodeWithTag("search-icon").performClick()
        compose.onNodeWithTag("list-search").assertIsFocused().assertTextContains("PAO")
        compose.onNodeWithTag("pending-only").assertIsOn()
    }

    @Test fun noResultsAndClearSearchKeepThePendingChoice() {
        house.seed("Leite")
        openList()
        press("pending-only")
        compose.onNodeWithTag("list-search").performTextInput("arroz")
        compose.onNodeWithTag("list-search").performImeAction()
        compose.onNode(hasScrollToNodeAction()).performScrollToNode(hasTestTag("filter-empty"))
        compose.onNodeWithTag("filter-empty").assertTextEquals("Nenhum item encontrado.")
        compose.onNodeWithTag("list-empty").assertDoesNotExist()
        compose.onNodeWithTag("clear-search").performClick()
        compose.onNodeWithTag("list-search").assertTextContains("").assertIsFocused()
        compose.onNodeWithTag("clear-search").assertDoesNotExist()
        compose.onNodeWithTag("pending-only").assertIsOn()
        compose.onNodeWithTag("filter-empty").assertDoesNotExist()
    }

    @Test fun filtersSurviveRefreshNavigationAndRecreation() {
        house.seed("Pão")
        val repository = launch()
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("add-input").fetchSemanticsNodes().isNotEmpty() }
        press("nav-list")
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("list-search").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("list-search").performTextInput("pao")
        compose.onNodeWithTag("list-search").performImeAction()
        compose.waitForIdle()
        // The search action hides the keyboard, and it slides away while the filters move. The switch is clicked by
        // its semantics action, which does not depend on that layout, and its new state is awaited right after the
        // click: a toggle that never happened has to fail here, next to the click, not later on.
        press("pending-only")
        assertPendingOnly(on = true)
        val new = house.seed("Pão integral")
        kotlinx.coroutines.runBlocking { repository.refresh() }
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("item-${new.id}").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("item-${new.id}").assertIsDisplayed()
        press("nav-add")
        press("nav-list")
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("list-search").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("list-search").assertTextContains("pao")
        assertPendingOnly(on = true)
        scenario!!.recreate()
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("list-search").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("list-search").assertTextContains("pao")
        assertPendingOnly(on = true)
    }

    @Test fun swipingLeftRemovesAndUndoRestoresOnlyOnThisDevice() {
        val item = house.seed("Leite", status = "purchased")
        openList()
        compose.onNodeWithTag("item-${item.id}").performTouchInput { swipeLeft() }
        waitForText("toast-message", "Leite removido")
        compose.onNodeWithTag("item-${item.id}").assertDoesNotExist()
        compose.onNodeWithTag("toast-undo").performClick()
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("item-${item.id}").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("item-${item.id}").assertIsOn()
        assertEquals(listOf("remove_item", "undo_remove"), commandTypes())
    }

    @Test fun swipingRightDoesNotRemoveOrMark() {
        val item = house.seed("Leite")
        openList()
        compose.onNodeWithTag("item-${item.id}").performTouchInput { swipeRight() }
        compose.onNodeWithTag("item-${item.id}").assertIsOff()
        assertTrue(house.sent.isEmpty())
    }

    @Test fun shoppingModeDisablesSwipeRemoval() {
        val item = house.seed("Leite")
        val repository = launch()
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("add-input").fetchSemanticsNodes().isNotEmpty() }
        val snapshot = (repository.state.value as OnlineState.Ready).snapshot
        scenario!!.onActivity { activity -> activity.setContent {
            AlvaTheme {
                ListScreen(repository, snapshot, onAddItems = {}, onFailure = { error(it) }, showToast = { error("unexpected removal") }, shoppingMode = true)
            }
        } }
        compose.onNodeWithTag("item-${item.id}").performTouchInput { swipeLeft() }
        compose.onNodeWithTag("item-${item.id}").assertIsOff()
        assertTrue(house.sent.isEmpty())
    }

    /** The checklist in a window of [height] (null: the whole one), as the keyboard or a phone on its side leaves it. */
    private fun shoppingListIn(height: androidx.compose.ui.unit.Dp?, rows: Int): List<FakeHouse.Row> {
        val items = (1..rows).map { house.seed("Item $it") }
        val repository = launch()
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("add-input").fetchSemanticsNodes().isNotEmpty() }
        val snapshot = (repository.state.value as OnlineState.Ready).snapshot
        scenario!!.onActivity { activity -> activity.setContent {
            AlvaTheme {
                Box(if (height == null) Modifier else Modifier.height(height)) {
                    ListScreen(repository, snapshot, onAddItems = {}, onFailure = { error(it) }, showToast = {}, shoppingMode = true)
                }
            }
        } }
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("shopping-footer").fetchSemanticsNodes().isNotEmpty() }
        return items
    }

    @Test fun aShortChecklistScrollsItsHeaderWithTheRowsAndKeepsTheFooterWithinReach() {
        val items = shoppingListIn(300.dp, rows = 14)
        compose.onNodeWithTag("list-title").assertIsDisplayed()
        compose.onNode(hasScrollToNodeAction()).performScrollToNode(hasTestTag("item-${items.last().id}"))

        assertTrue("the header left with the rows that scrolled", compose.onAllNodesWithTag("list-title").fetchSemanticsNodes().isEmpty())
        compose.onNodeWithTag("shopping-footer").assertIsDisplayed()
        compose.onNodeWithTag("item-${items.last().id}").assertIsDisplayed()
    }

    @Test fun aTallChecklistKeepsItsHeaderPinnedWhileTheRowsScroll() {
        val items = shoppingListIn(null, rows = 14)
        compose.onNode(hasScrollToNodeAction()).performScrollToNode(hasTestTag("item-${items.last().id}"))

        compose.onNodeWithTag("list-title").assertIsDisplayed()
        compose.onNodeWithTag("shopping-footer").assertIsDisplayed()
    }

    @Test fun theListComesBackToTheRowBeingReadAfterAVisitToAdicionar() {
        val items = (10..39).map { house.seed("Item $it") } // two digits, so the name order is the number order
        openList()
        compose.onNode(hasScrollToNodeAction()).performScrollToNode(hasTestTag("item-${items[24].id}"))
        compose.onNodeWithTag("item-${items[24].id}").assertIsDisplayed()

        // Not goToAddAndBack: it waits for the summary of the header, which has to be out of sight here.
        press("nav-add")
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("add-input").fetchSemanticsNodes().isNotEmpty() }
        press("nav-list")
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("item-${items[24].id}").fetchSemanticsNodes().isNotEmpty() }

        compose.onNodeWithTag("item-${items[24].id}").assertIsDisplayed()
    }

    private val heading = SemanticsMatcher.keyIsDefined(androidx.compose.ui.semantics.SemanticsProperties.Heading)

    @Test fun theHeaderButtonsAndTheUndoActionAreFortyEightDpTargets() {
        val milk = house.seed("Leite")
        openList()
        compose.onNodeWithTag("house-menu").assertHeightIsAtLeast(48.dp).assertWidthIsAtLeast(48.dp)
        compose.onNodeWithTag("search-icon").assertHeightIsAtLeast(48.dp).assertWidthIsAtLeast(48.dp)
        tap(milk.id)
        waitForText("toast-message", "marcado")
        compose.onNodeWithTag("toast-undo").assertHeightIsAtLeast(48.dp).assertWidthIsAtLeast(48.dp)
        // Announced when it appears: a polite live region around the message and its action.
        compose.onNode(hasAnyDescendant(hasTestTag("toast-undo")) and SemanticsMatcher.expectValue(
            androidx.compose.ui.semantics.SemanticsProperties.LiveRegion, androidx.compose.ui.semantics.LiveRegionMode.Polite)).assertExists()
    }

    @Test fun theColourOptionsOfTheMenuAreFortyEightDpTargets() {
        house.seed("Leite")
        openList()
        press("house-menu")
        for (tag in listOf("color-Teal", "color-Pink")) compose.onNodeWithTag(tag).assertHeightIsAtLeast(48.dp).assertWidthIsAtLeast(48.dp)
    }

    @Test fun openingACorrectionDoesNotMoveTheListDownForTheHint() {
        val milk = house.seed("Leite")
        openList()
        // From the title to the field under the button: the keyboard of the form may scroll the whole list. Both places
        // are read in one turn of the main thread, so that scroll never lands between the two reads.
        fun headerHeight(): Float {
            val title = compose.onNodeWithTag("list-title").fetchSemanticsNode()
            val search = compose.onNodeWithTag("list-search").fetchSemanticsNode()
            return compose.runOnIdle { (search.positionInRoot.y - title.positionInRoot.y) / title.layoutInfo.density.density }
        }
        val before = headerHeight()
        press("edit-${milk.id}")
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("shopping-edit-hint").fetchSemanticsNodes().isNotEmpty() }

        assertEquals("what is under the button stays where it was", before, headerHeight(), 1f)
    }

    @Test fun theListTitleAndEveryCategoryAreHeadings() {
        seedCategories()
        house.seed("Queijo")
        house.seed("Maçã", category = fruit)
        openList()
        waitForText("list-summary", "2 pendentes")

        compose.onNodeWithTag("list-title").assert(heading)
        compose.onNode(hasText("Laticínios") and heading).assertExists()
        compose.onNode(hasText("Hortifruti") and heading).assertExists()
    }

    /** The checklist with Laticínios on top and a long list under it, as one phone sees it before the other adds a section. */
    private fun shoppingWithOnlyDairy(rows: Int = 30): Pair<OnlineRepository, List<FakeHouse.Row>> {
        seedCategories()
        val items = (10 until 10 + rows).map { house.seed("Item $it") }
        val repository = launch()
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("nav-list").fetchSemanticsNodes().isNotEmpty() }
        press("nav-list")
        press("start-shopping")
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("category-Laticínios").fetchSemanticsNodes().isNotEmpty() }
        return repository to items
    }

    @Test fun aNewFirstSectionShowsAtTheTopOfAChecklistThatWasAtItsVeryTop() {
        val (repository, _) = shoppingWithOnlyDairy()
        compose.onNodeWithTag("category-Laticínios").assertIsDisplayed()

        // Another phone adds the first item of a category that comes before the one on screen.
        house.seed("Maçã", category = fruit)
        kotlinx.coroutines.runBlocking { repository.refresh() }

        compose.waitUntil(10_000) { compose.onAllNodesWithTag("category-Hortifruti").fetchSemanticsNodes().isNotEmpty() }
        compose.waitForIdle()
        compose.onNodeWithTag("category-Hortifruti").assertIsDisplayed()
        assertTrue("the new section is above the old first one", top("category-Hortifruti") < top("category-Laticínios"))
    }

    @Test fun aNewFirstSectionDoesNotMoveSomeoneHalfwayDownTheChecklist() {
        val (repository, items) = shoppingWithOnlyDairy()
        compose.onNode(hasScrollToNodeAction()).performScrollToNode(hasTestTag("item-${items[20].id}"))
        compose.onNodeWithTag("item-${items[20].id}").assertIsDisplayed()
        val before = top("item-${items[20].id}")

        house.seed("Maçã", category = fruit)
        kotlinx.coroutines.runBlocking { repository.refresh() }
        waitForText("list-summary", "${items.size + 1} pendentes")
        compose.waitForIdle()

        compose.onNodeWithTag("item-${items[20].id}").assertIsDisplayed()
        assertEquals("the row being read stays where it was", before.value, top("item-${items[20].id}").value, 1f)
    }

    @Test fun theLastRowScrollsAboveTheUndoToast() {
        // The marked row goes to the end of its section, which is the end of the list.
        val items = (10..21).map { house.seed("Item $it") }
        openList()
        tap(items.first().id)
        waitForText("toast-message", "marcado")
        compose.onNode(hasScrollToNodeAction()).performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.ScrollBy) { it(0f, 100_000f) }
        compose.waitForIdle()

        val lastRowBottom = compose.onNodeWithTag("item-${items.first().id}").getBoundsInRoot().bottom.value
        val toastTop = compose.onNodeWithTag("toast-undo").getBoundsInRoot().top.value
        assertTrue("the toast covers the last row ($lastRowBottom > $toastTop)", lastRowBottom <= toastTop + 1f)
    }

    @Test fun theListShowsSectionsInCategoryOrderWithXOfYCountsAndThePendingCounter() {
        seedCategories()
        val queijo = house.seed("Queijo")
        val leite = house.seed("Leite", status = "purchased")
        house.seed("Maçã", status = "purchased", category = fruit)
        house.seed("Sabão", category = SnapshotFixtures.OTHERS)
        house.seed("Antigo", category = null)
        openList()
        waitForText("list-summary", "3 pendentes · 2 comprados")

        compose.onNode(hasScrollToNodeAction()).performScrollToNode(hasTestTag("item-${leite.id}"))
        assertTrue("pending first inside a section", top("item-${queijo.id}") < top("item-${leite.id}"))
        compose.onNode(hasScrollToNodeAction()).performScrollToNode(hasTestTag("category-Hortifruti"))
        compose.onNodeWithTag("category-count-Hortifruti").assertTextEquals("1/1")
        compose.onNode(hasScrollToNodeAction()).performScrollToNode(hasTestTag("category-Laticínios"))
        compose.onNodeWithTag("category-count-Laticínios").assertTextEquals("1/2")
        assertTrue("no count until something is bought", compose.onAllNodesWithTag("category-count-Outros").fetchSemanticsNodes().isEmpty())
        compose.onNodeWithTag("list-counter", useUnmergedTree = true).assertContentDescriptionEquals("3 pendentes")
        compose.onNodeWithTag("nav-add").assertIsNotSelected()
        compose.onNodeWithTag("nav-list").assertIsSelected()
        compose.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Alva"))
        compose.onNodeWithText("Alva").assertIsDisplayed()
        compose.onNodeWithText("Nossa casa").assertIsDisplayed()
        compose.onNodeWithText("Lista de compras").assertIsDisplayed()
        // LazyColumn does not compose every section on a small viewport. Section ordering is
        // covered by ListGroupsTest; here verify that every heading can actually be reached.
        val list = compose.onNode(hasScrollToNodeAction())
        listOf("Hortifruti", "Laticínios", "Outros", "Sem categoria").forEach { label ->
            list.performScrollToNode(hasTestTag("category-$label"))
            compose.onNodeWithTag("category-$label").assertIsDisplayed()
        }
    }

    @Test fun anEmptyListSaysSoAndInvitesToAdd() {
        openList()
        waitForText("list-summary", "Nada na lista")
        compose.onNodeWithText("Nada na lista por enquanto.").assertIsDisplayed()
        compose.onNodeWithTag("empty-add").performClick()
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("add-input").fetchSemanticsNodes().isNotEmpty() }
    }

    @Test fun markingShowsTheUndoToastAndUndoPutsTheItemBackOnTheServer() {
        val leite = house.seed("Leite")
        openList()
        compose.onNodeWithTag("item-${leite.id}").performClick()
        assertMarked(leite.id, true)
        waitForText("toast-message", "Leite marcado")
        compose.onNodeWithTag("toast-undo").assertTextEquals("Desfazer")

        compose.onNodeWithTag("toast-undo").performClick()
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("toast-undo").fetchSemanticsNodes().isEmpty() }
        assertMarked(leite.id, false)
        assertEquals("pending", leite.status)
        assertEquals(listOf("set_item_state", "undo_item_state"), commandTypes())
        waitForText("list-summary", "1 pendente")
    }

    /** A server that answers only when the test lets it: what the screen shows while the answer is on its way. */
    private class HeldCommands(private val real: CommandTransport) : CommandTransport {
        val release = CompletableDeferred<Unit>()
        override suspend fun send(credential: AccessCredential, commandId: String, document: String): CommandOutcome {
            release.await()
            return real.send(credential, commandId, document)
        }
    }

    /**
     * Answers the held commands from the UI thread, where a real answer would resume the screen's coroutines. The
     * Compose test environment resumes them inline on whichever thread completes the deferred, so doing it from the
     * test thread ran the whole end of the operation (the failure message, then the row's "sending" hint going away)
     * on the instrumentation thread, and under load the row never recomposed.
     */
    private fun HeldCommands.letGo() = compose.runOnUiThread { release.complete(Unit) }

    private fun assertSending(id: String, sending: Boolean) {
        compose.onNodeWithTag("item-$id").let { node ->
            if (sending) node.assert(SemanticsMatcher("is shown as sending") {
                it.config.getOrNull(androidx.compose.ui.semantics.SemanticsProperties.StateDescription)?.endsWith("enviando") == true
            }) else node.assert(SemanticsMatcher("is not shown as sending") {
                it.config.getOrNull(androidx.compose.ui.semantics.SemanticsProperties.StateDescription) == null
            })
        }
    }

    @Test fun aRealTouchOnAnItemShowsTheNewStateAtOnceAsSendingAndConfirmsOnlyWhenTheServerAnswers() {
        val leite = house.seed("Leite")
        val held = HeldCommands(house)
        launch(commands = held)
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("add-input").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("nav-list").performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick) { it() }
        waitForText("list-summary", "1 pendente")

        tap(leite.id)

        // Nothing has reached the server, yet the person already sees what they asked for, marked as "sending".
        assertTrue(house.sent.isEmpty())
        assertMarked(leite.id, true)
        assertSending(leite.id, true)
        compose.onNodeWithTag("toast-message").assertDoesNotExist()
        compose.onNodeWithTag("list-summary").assertTextContains("1 pendente", substring = true)
        assertEquals("pending", leite.status)

        held.letGo()
        waitForText("toast-message", "Leite marcado")
        assertSending(leite.id, false)
        assertMarked(leite.id, true)
        waitForText("list-summary", "1 comprado")
        assertEquals("purchased", leite.status)
    }

    @Test fun aMarkTheServerCannotTakeGoesBackToWhatItWasAndSaysSo() {
        val leite = house.seed("Leite")
        val held = HeldCommands(house)
        launch(commands = held)
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("add-input").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("nav-list").performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick) { it() }
        waitForText("list-summary", "1 pendente")
        house.commandSteps += listOf(Step.NetworkDown, Step.NetworkDown, Step.NetworkDown)

        tap(leite.id)
        assertMarked(leite.id, true)
        assertSending(leite.id, true)

        held.letGo()
        waitForText("feedback-message", "Sem conexão com o servidor")
        assertMarked(leite.id, false)
        assertSending(leite.id, false)
        compose.onNodeWithTag("toast-message").assertDoesNotExist()
        assertEquals("pending", leite.status)
    }

    private fun markWhileHeld(leite: FakeHouse.Row, otherPhone: () -> Unit, afterAnswer: () -> Unit) {
        val held = HeldCommands(house)
        launch(commands = held)
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("add-input").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("nav-list").performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick) { it() }
        waitForText("list-summary", "1 pendente")

        tap(leite.id)
        assertMarked(leite.id, true)
        assertSending(leite.id, true)
        otherPhone()

        held.letGo()
        afterAnswer()
        assertSending(leite.id, false)
        assertEquals(listOf("set_item_state"), commandTypes())
    }

    @Test fun whenAnotherPhoneEditedTheItemFirstTheServerRefusesAndTheRowGoesBackToWhatItWas() {
        val leite = house.seed("Leite")
        markWhileHeld(leite, otherPhone = { leite.lock++ }, afterAnswer = {
            waitForText("feedback-message", "A lista mudou em outro aparelho")
            assertMarked(leite.id, false) // what was shown as sending was never true on the server
            compose.onNodeWithTag("toast-message").assertDoesNotExist()
            assertEquals("pending", leite.status)
        })
    }

    @Test fun whenAnotherPhoneMarkedTheItemFirstTheRowStaysMarkedWithNoToastHere() {
        val leite = house.seed("Leite")
        markWhileHeld(leite, otherPhone = { leite.status = "purchased"; leite.lock++ }, afterAnswer = {
            waitForText("list-summary", "1 comprado")
            assertMarked(leite.id, true) // the server said "already purchased" (noop): the list is the server's
            compose.onNodeWithTag("toast-message").assertDoesNotExist()
            compose.onNodeWithTag("feedback-message").assertDoesNotExist()
        })
    }

    @Test fun aMarkTheServerConfirmedStaysMarkedWhenTheReloadAfterItFails() {
        val leite = house.seed("Leite")
        markWhileHeld(leite, otherPhone = { house.snapshotSteps += Step.NetworkDown }, afterAnswer = {
            waitForText("toast-message", "Leite marcado")
            showRow(leite.id)
            assertMarked(leite.id, true) // the hint is gone and the row is still marked: the receipt said so
            waitForText("list-summary", "1 comprado")
            assertEquals("purchased", leite.status)
        })
    }

    // The list's operations belong to the app's host, not to the Lista tab: they must outlive the tab being composed.

    private fun openListHeld(vararg names: String): Pair<HeldCommands, List<FakeHouse.Row>> {
        val rows = names.map { house.seed(it) }
        val held = HeldCommands(house)
        launch(commands = held)
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("add-input").fetchSemanticsNodes().isNotEmpty() }
        press("nav-list")
        waitForText("list-summary", "pendente")
        return held to rows
    }

    private fun goToAddAndBack(beforeBack: () -> Unit = {}) {
        press("nav-add")
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("add-input").fetchSemanticsNodes().isNotEmpty() }
        beforeBack()
        press("nav-list")
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("list-summary").fetchSemanticsNodes().isNotEmpty() }
    }

    @Test fun aMarkAnsweredWhileTheAddTabIsOpenStillConfirmsToastsAndCanBeUndone() {
        val (held, rows) = openListHeld("Leite")
        val leite = rows.single()
        tap(leite.id)
        assertSending(leite.id, true)
        press("nav-add")
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("add-input").fetchSemanticsNodes().isNotEmpty() }

        held.letGo()
        waitForText("toast-message", "Leite marcado") // the toast is the device's, so it shows on whichever tab is open
        assertEquals("purchased", leite.status)
        press("nav-list")
        assertMarked(leite.id, true)
        assertSending(leite.id, false)

        compose.onNodeWithTag("toast-undo").performClick()
        compose.waitUntil(10_000) { leite.status == "pending" }
        assertMarked(leite.id, false)
        assertEquals(listOf("set_item_state", "undo_item_state"), commandTypes())
    }

    @Test fun comingBackToTheListBeforeTheAnswerKeepsTheRowSendingAndAllowsNoSecondCommand() {
        val (held, rows) = openListHeld("Leite")
        val leite = rows.single()
        tap(leite.id)
        goToAddAndBack()

        assertMarked(leite.id, true)
        assertSending(leite.id, true)
        compose.onNodeWithTag("item-${leite.id}").assertIsNotEnabled()
        tap(leite.id)

        held.letGo()
        waitForText("toast-message", "Leite marcado")
        assertSending(leite.id, false)
        assertMarked(leite.id, true)
        assertEquals(listOf("set_item_state"), commandTypes())
    }

    @Test fun aMarkTheServerCannotTakeAnsweredOnTheAddTabSaysSoThereAndLeavesTheRowAsItWas() {
        val (held, rows) = openListHeld("Leite")
        val leite = rows.single()
        house.commandSteps += listOf(Step.NetworkDown, Step.NetworkDown, Step.NetworkDown)
        tap(leite.id)
        press("nav-add")
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("add-input").fetchSemanticsNodes().isNotEmpty() }

        held.letGo()
        waitForText("feedback-message", "Sem conexão com o servidor")
        press("nav-list")
        showRow(leite.id)
        assertMarked(leite.id, false)
        assertSending(leite.id, false)
        compose.onNodeWithTag("item-${leite.id}").assertIsEnabled()
        compose.onNodeWithTag("toast-message").assertDoesNotExist()
        compose.onAllNodesWithTag("feedback-message").assertCountEquals(1)
        assertEquals("pending", leite.status)
    }

    @Test fun removingFromTheEditFormKeepsTheFormBusyWhenComingBackAndClosesItOnTheAnswer() {
        val (held, rows) = openListHeld("Leite")
        val leite = rows.single()
        press("edit-${leite.id}")
        compose.onNodeWithTag("remove-item").performScrollTo().performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick) { it() }
        goToAddAndBack()

        compose.onNodeWithTag("edit-save").assertIsNotEnabled()
        compose.onNodeWithTag("remove-item").assertIsNotEnabled()

        held.letGo()
        waitForText("toast-message", "Leite removido")
        compose.onNodeWithTag("edit-name").assertDoesNotExist()
        compose.onNodeWithTag("item-${leite.id}").assertDoesNotExist()
        assertEquals(listOf("remove_item"), commandTypes())
    }

    @Test fun aRemovalAnsweredOnTheAddTabCanBeUndoneFromThereAndTheRowComesBack() {
        val (held, rows) = openListHeld("Leite")
        val leite = rows.single()
        press("edit-${leite.id}")
        compose.onNodeWithTag("remove-item").performScrollTo().performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick) { it() }
        press("nav-add")
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("add-input").fetchSemanticsNodes().isNotEmpty() }

        held.letGo()
        waitForText("toast-message", "Leite removido")
        compose.onNodeWithTag("toast-undo").performClick()
        press("nav-list")
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("item-${leite.id}").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("edit-name").assertDoesNotExist()
        assertEquals(listOf("remove_item", "undo_remove"), commandTypes())
    }

    @Test fun savingAnEditAnsweredWhileOnTheAddTabAppliesItAndClosesTheForm() {
        val (held, rows) = openListHeld("Leite")
        val leite = rows.single()
        press("edit-${leite.id}")
        compose.onNodeWithTag("edit-name").performTextReplacement("Café")
        compose.onNodeWithTag("edit-save").performScrollTo().performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick) { it() }
        goToAddAndBack()
        compose.onNodeWithTag("edit-save").assertIsNotEnabled()
        press("nav-add")
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("add-input").fetchSemanticsNodes().isNotEmpty() }

        held.letGo()
        compose.waitUntil(10_000) { leite.name == "Café" }
        press("nav-list")
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("edit-name").fetchSemanticsNodes().isEmpty() }
        compose.onNodeWithText("Café").assertIsDisplayed()
        assertEquals(listOf("correct_item"), commandTypes())
    }

    @Test fun aRefusedEditAnsweredOnTheAddTabKeepsTheDraftWithItsErrorForTheReturn() {
        val (held, rows) = openListHeld("Leite")
        val leite = rows.single()
        press("edit-${leite.id}")
        compose.onNodeWithTag("edit-name").performTextReplacement("Café")
        leite.lock++ // another phone edited it: the server will refuse the stale version
        compose.onNodeWithTag("edit-save").performScrollTo().performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick) { it() }
        press("nav-add")
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("add-input").fetchSemanticsNodes().isNotEmpty() }

        held.letGo()
        press("nav-list")
        waitForText("edit-error", "A lista mudou")
        compose.onNodeWithTag("edit-name").assertTextContains("Café")
        compose.onNodeWithTag("edit-save").assertIsEnabled()
        assertEquals("Leite", leite.name)
        assertEquals(listOf("correct_item"), commandTypes())
    }

    @Test fun unmarkingAnItemCanBeUndoneToTheOriginalPurchase() {
        val leite = house.seed("Leite", status = "purchased")
        val bought = leite.purchasedAt
        openList()
        compose.onNodeWithTag("item-${leite.id}").performClick()
        assertMarked(leite.id, false)
        waitForText("toast-message", "Leite desmarcado")

        compose.onNodeWithTag("toast-undo").performClick()
        assertMarked(leite.id, true)
        assertEquals("purchased", leite.status)
        assertEquals(bought, leite.purchasedAt)
    }

    @Test fun theUndoToastGoesAwayByItselfAfterAboutFiveSeconds() {
        val leite = house.seed("Leite")
        openList()
        compose.onNodeWithTag("item-${leite.id}").performClick()
        waitForText("toast-message", "Leite marcado")
        compose.waitUntil(UNDO_TOAST_MILLIS + 4_000) { compose.onAllNodesWithTag("toast-undo").fetchSemanticsNodes().isEmpty() }
        assertEquals("marked", "purchased", leite.status)
    }

    @Test fun aMarkMadeOnAnotherPhoneShowsNoToastHere() {
        val leite = house.seed("Leite")
        openList()
        waitForText("list-summary", "1 pendente")
        leite.status = "purchased"; leite.lock++ // the other phone marked it
        scenario!!.moveToState(androidx.lifecycle.Lifecycle.State.CREATED)
        scenario!!.moveToState(androidx.lifecycle.Lifecycle.State.RESUMED)
        assertMarked(leite.id, true)
        compose.onNodeWithTag("toast-undo").assertDoesNotExist()
    }

    @Test fun anUndoRefusedBecauseTheItemChangedElsewhereSaysSoAndKeepsTheServersState() {
        val leite = house.seed("Leite")
        openList()
        compose.onNodeWithTag("item-${leite.id}").performClick()
        waitForText("toast-message", "Leite marcado")
        leite.lock += 2 // the other phone unmarked and marked it again before this one undid

        compose.onNodeWithTag("toast-undo").performClick()

        waitForText("feedback-message", "A lista mudou em outro aparelho")
        assertEquals("the other phone's state stands", "purchased", leite.status)
    }

    // ---- Failure feedback (#146) ---------------------------------------------------------------------------

    @Test fun aFailureIsACardThatCanBeClosedAndTheNextActionClearsItToo() {
        val leite = house.seed("Leite")
        openList()
        house.commandSteps += Step.ServerError
        tap(leite.id)
        waitForText("feedback-message", "O servidor não está disponível agora")
        // The failure sits in a card with a tone of its own and an explicit way out, not as bare text.
        compose.onNodeWithTag("feedback-banner").assertExists()
        compose.onNodeWithTag("feedback-retry").assertExists()
        compose.onNodeWithTag("feedback-close").assertHeightIsAtLeast(androidx.compose.ui.unit.Dp(48f))
        compose.onNodeWithTag("feedback-retry").assertHeightIsAtLeast(androidx.compose.ui.unit.Dp(48f))

        compose.onNodeWithTag("feedback-close").performClick()
        compose.onNodeWithTag("feedback-message").assertDoesNotExist()

        // A failure nobody closed is dropped by the next action, so an old one cannot outlive the situation.
        house.commandSteps += Step.ServerError
        tap(leite.id)
        waitForText("feedback-message", "O servidor não está disponível agora")
        showRow(leite.id)
        tap(leite.id)
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("feedback-message").fetchSemanticsNodes().isEmpty() }
        waitForText("toast-message", "Leite marcado")
    }

    @Test fun aFailureGoesAwayByItselfAfterTheFeedbackWindow() {
        val leite = house.seed("Leite")
        openList()
        house.commandSteps += Step.ServerError
        tap(leite.id)
        waitForText("feedback-message", "O servidor não está disponível agora")
        compose.waitUntil(FEEDBACK_MILLIS + 4_000) { compose.onAllNodesWithTag("feedback-message").fetchSemanticsNodes().isEmpty() }
        assertEquals("pending", leite.status)
    }

    @Test fun tentarDeNovoRepeatsTheSameMarkAfterTheServerComesBack() {
        val leite = house.seed("Leite")
        openList()
        house.commandSteps += Step.ServerError
        compose.onNodeWithTag("item-${leite.id}").performClick()
        waitForText("feedback-message", "O servidor não está disponível agora")

        compose.onNodeWithTag("feedback-retry").performClick()
        waitForText("toast-message", "Leite marcado")
        compose.onNodeWithTag("feedback-message").assertDoesNotExist()
        assertMarked(leite.id, true)
        assertEquals(listOf("set_item_state", "set_item_state"), commandTypes())
    }

    @Test fun aSlowCommandSaysItIsStillOnItsWayAndTheAnswerTakesTheHintAway() {
        val leite = house.seed("Leite")
        val held = HeldCommands(house)
        launch(commands = held)
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("add-input").fetchSemanticsNodes().isNotEmpty() }
        press("nav-list")
        waitForText("list-summary", "1 pendente")
        compose.onNodeWithTag("sending-hint").assertDoesNotExist()

        tap(leite.id)
        // Nothing after a moment: the screen says the command is still on its way, and shows it on either tab.
        compose.waitUntil(SLOW_COMMAND_MILLIS + 4_000) { compose.onAllNodesWithTag("sending-hint").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("sending-hint").assertTextEquals("Ainda enviando…")
        press("nav-add")
        compose.onNodeWithTag("sending-hint").assertExists()
        press("nav-list")

        held.letGo()
        waitForText("toast-message", "Leite marcado")
        compose.onNodeWithTag("sending-hint").assertDoesNotExist()
    }

    @Test fun anAddInFlightAlsoShowsTheSlowHintAndTheAddLineStillOwnsItsFailure() {
        val held = HeldCommands(house)
        launch(commands = held)
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("add-input").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("add-input").performTextInput("Café")
        compose.onNodeWithTag("save-add").performClick()
        compose.waitUntil(SLOW_COMMAND_MILLIS + 4_000) { compose.onAllNodesWithTag("sending-hint").fetchSemanticsNodes().isNotEmpty() }

        house.commandSteps += listOf(Step.NetworkDown, Step.NetworkDown, Step.NetworkDown)
        held.letGo()
        // The add screen already says what the last add did, under the field; the host's card stays out of its way.
        waitForText("feedback", "Sem conexão com o servidor")
        compose.onNodeWithTag("sending-hint").assertDoesNotExist()
        compose.onNodeWithTag("feedback-banner").assertDoesNotExist()
        // Nothing was stored and the text stays, as before.
        compose.onNodeWithTag("add-input").assertTextContains("Café")
        assertTrue(house.rows.isEmpty())
    }

    @Test fun theBottomNavigationHasPlusAndListPillsAndSwitchesScreens() {
        launchLoaded()
        compose.onNodeWithTag("nav-add").assertIsSelected()
        compose.onNodeWithText("Adicionar").assertIsDisplayed()
        compose.onNodeWithText("Lista").assertIsDisplayed()
        compose.onNodeWithTag("list-counter", useUnmergedTree = true).assertContentDescriptionEquals("0 pendentes")
        compose.onNodeWithTag("nav-list").performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick) { it() }
        compose.onNodeWithTag("nav-list").assertIsSelected()
        compose.onNodeWithTag("nav-add").performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick) { it() }
        compose.onNodeWithTag("nav-add").assertIsSelected()
    }
}
