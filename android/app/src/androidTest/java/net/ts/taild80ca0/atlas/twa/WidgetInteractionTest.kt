package net.ts.taild80ca0.atlas.twa

import android.widget.FrameLayout
import android.widget.TextView
import android.view.View
import android.view.ViewGroup
import androidx.test.platform.app.InstrumentationRegistry
import androidx.compose.ui.graphics.toArgb
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import kotlinx.coroutines.*
import net.ts.taild80ca0.atlas.twa.access.*
import net.ts.taild80ca0.atlas.twa.online.*
import net.ts.taild80ca0.atlas.twa.preferences.DevicePreferencesStore
import net.ts.taild80ca0.atlas.twa.sync.SnapshotFixtures
import net.ts.taild80ca0.atlas.twa.ui.InMemoryHouseholdBinding
import net.ts.taild80ca0.atlas.twa.ui.theme.AlvaColor
import net.ts.taild80ca0.atlas.twa.ui.theme.AlvaPalettes
import net.ts.taild80ca0.atlas.twa.widgets.*
import org.junit.After
import org.junit.Assert.*
import org.junit.Test

/** Applies real RemoteViews and follows the PendingIntent through the installed receiver. */
class WidgetInteractionTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val house = FakeHouse()
    private val widgetId = 9201

    private fun connect(): OnlineRepository {
        val vault = object : CredentialVault {
            override fun read() = VaultRead.Found(StoredAccess(AccessCredential(1, "widget-test-only")))
            override fun write(access: StoredAccess) = Unit
        }
        val api = object : HouseAccessApi {
            override suspend fun pair(password: String, deviceName: String, previousToken: String?): ApiResult<AccessCredential> = error("No pairing")
            override suspend fun identifyHousehold(credential: AccessCredential): ApiResult<HouseholdIdentity> = error("No access HTTP")
        }
        val access = HouseAccess(vault, api, InMemoryHouseholdBinding())
        val repository = OnlineRepository(OnlineAccess.of(access), house, house, pause = {})
        // The graph first: whatever starts after the reset already belongs to this test.
        AccessGraph.install(access, online = repository)
        WidgetRuntime.resetForTests(context)
        WidgetRuntime.bind(context, repository)
        runBlocking { access.refresh(); repository.refresh() }
        await { WidgetRuntime.snapshot(context)?.habitualItems?.size == house.habituals.size }
        return repository
    }

    private fun await(condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + 10_000
        while (System.currentTimeMillis() < deadline) {
            if (condition()) return
            Thread.sleep(40)
        }
        fail("Widget did not reach expected state")
    }

    private fun texts(view: View): List<TextView> = buildList {
        if (view is TextView) add(view)
        if (view is ViewGroup) for (index in 0 until view.childCount) addAll(texts(view.getChildAt(index)))
    }

    @After fun cleanup() {
        HabitualWidgetSettings.delete(context, widgetId)
        WidgetRuntime.resetForTests(context)
        AccessGraph.install(null)
    }

    @Test fun shortcutAddsThroughItsPendingIntentAndRemainsInTheSameSlot() {
        val milkId = "11111111-2222-4333-8444-555555555555"
        house.habituals += SnapshotFixtures.habitual(milkId, "Leite")
        connect()
        HabitualWidgetSettings.save(context, widgetId, HabitualWidgetSettings("Cozinha", listOf(milkId)))
        instrumentation.runOnMainSync {
            val root = HabitualWidgetProvider.render(context, widgetId, 300, 200).apply(context, FrameLayout(context))
            assertTrue(texts(root).single { it.contentDescription == "Adicionar Leite" }.performClick())
        }
        await { house.rows.singleOrNull()?.name == "Leite" && !WidgetRuntime.busyHabitual(context, milkId) }
        await { WidgetRuntime.snapshot(context)?.listItems?.singleOrNull()?.name == "Leite" }
        instrumentation.runOnMainSync {
            val root = HabitualWidgetProvider.render(context, widgetId, 300, 200).apply(context, FrameLayout(context))
            assertEquals(1, texts(root).count { it.contentDescription == "Leite já está na lista" })
        }
        assertEquals(listOf(milkId), HabitualWidgetSettings.read(context, widgetId).ids)
        assertEquals(1, house.sent.size)
    }

    @Test fun listMarksTheObservedVersionAndCanUndoTheReceipt() {
        val milk = house.seed("Leite", lock = 4)
        connect()
        runBlocking { WidgetRuntime.refreshNow(context); WidgetRuntime.refreshNow(context) }
        assertNull("An unchanged snapshot must finish the refresh indicator", WidgetRuntime.status(context))
        val snapshot = WidgetRuntime.snapshot(context)!!
        instrumentation.runOnMainSync {
            val root = ShoppingListWidgetProvider.render(context, widgetId).apply(context, FrameLayout(context))
            assertTrue(texts(root).any { it.text == "1 pendente" })
            val factory = ListFactory(context)
            factory.onDataSetChanged()
            assertEquals(1, factory.count)
            val row = factory.getViewAt(0)!!.apply(context, FrameLayout(context))
            assertEquals("Marcar Leite como comprado", row.findViewById<View>(R.id.widget_row_check).contentDescription)
            assertTrue(texts(row).any { it.text == "Laticínios" })
        }
        runBlocking { WidgetRuntime.mark(context, milk.id, 4, snapshot.householdPublicId) }
        assertEquals("purchased", milk.status)
        val undo = WidgetRuntime.undo
        assertNotNull(undo)
        runBlocking { WidgetRuntime.undoMark(context, undo!!.token) }
        assertEquals("pending", milk.status)
        assertNull(WidgetRuntime.undo)
    }

    @Test fun listDoesNotSilentlyReplaceTheVersionShownInAnOldWidget() {
        val milk = house.seed("Leite", lock = 4)
        val repository = connect()
        val household = WidgetRuntime.snapshot(context)!!.householdPublicId
        milk.lock++ // Another device corrected this item after the widget was drawn.
        runBlocking {
            repository.refresh()
            WidgetRuntime.mark(context, milk.id, 4, household)
        }
        assertEquals("pending", milk.status)
        assertNull(WidgetRuntime.undo)
        assertTrue(WidgetRuntime.status(context).orEmpty().contains("mudou"))
    }

    /** A closed screen asks for a refresh on its way out; it may still be running when the next graph is installed. */
    @Test fun aRefreshLeftByAClosedScreenDoesNotEmptyTheNextWidget() {
        val reading = CountDownLatch(1)
        val release = CountDownLatch(1)
        val vault = object : CredentialVault {
            override fun read(): VaultRead { reading.countDown(); release.await(5, TimeUnit.SECONDS); return VaultRead.Empty }
            override fun write(access: StoredAccess) = Unit
        }
        val api = object : HouseAccessApi {
            override suspend fun pair(password: String, deviceName: String, previousToken: String?): ApiResult<AccessCredential> = error("No pairing")
            override suspend fun identifyHousehold(credential: AccessCredential): ApiResult<HouseholdIdentity> = error("No access HTTP")
        }
        val unpaired = HouseAccess(vault, api, InMemoryHouseholdBinding())
        AccessGraph.install(unpaired, online = OnlineRepository(OnlineAccess.of(unpaired), FakeHouse(), FakeHouse(), pause = {}))
        WidgetRuntime.refresh(context)
        assertTrue(reading.await(5, TimeUnit.SECONDS))
        val late = thread { Thread.sleep(300); release.countDown() }

        house.seed("Leite")
        connect()
        late.join()
        Thread.sleep(300) // Time for a refresh that was not cancelled to do its damage.
        assertEquals("Leite", WidgetRuntime.snapshot(context)?.listItems?.singleOrNull()?.name)
    }

    @Test fun failedMarkKeepsThePendingItemAndRevokedAccessClearsWidgetData() {
        val milk = house.seed("Leite")
        val repository = connect()
        val household = WidgetRuntime.snapshot(context)!!.householdPublicId
        house.commandSteps.addAll(List(3) { FakeHouse.Step.NetworkDown })
        runBlocking { WidgetRuntime.mark(context, milk.id, milk.lock, household) }
        assertEquals("pending", milk.status)
        assertNull(WidgetRuntime.undo)
        assertTrue(WidgetRuntime.status(context).orEmpty().contains("Sem conexão"))
        house.snapshotSteps += FakeHouse.Step.Unauthorized
        runBlocking { repository.refresh() }
        await { WidgetRuntime.snapshot(context) == null }
        instrumentation.runOnMainSync {
            val root = ShoppingListWidgetProvider.render(context, widgetId).apply(context, FrameLayout(context))
            assertFalse(texts(root).any { it.text == "Leite" })
        }
    }

    /** The "Adicionar rápido" widget is tinted by the palette: no pink of its own in any theme. */
    @Test fun quickAddWidgetFollowsTheDeviceThemeAndAccent() {
        val preferences = DevicePreferencesStore(context)
        try {
            connect()
            runBlocking { preferences.dark(true); preferences.color(AlvaColor.Teal) }
            await { WidgetRuntime.palette(context).ink == AlvaPalettes.TealDark.ink.toArgb() }
            instrumentation.runOnMainSync {
                val root = QuickAddWidgetProvider.render(context, widgetId).apply(context, FrameLayout(context))
                val palette = AlvaPalettes.TealDark
                assertEquals(palette.ink.toArgb(), root.findViewById<TextView>(R.id.quick_add_widget_prompt).currentTextColor)
                assertEquals(palette.inkSoft.toArgb(), root.findViewById<TextView>(R.id.quick_add_widget_brand).currentTextColor)
                assertEquals(palette.accentInk.toArgb(), root.findViewById<TextView>(R.id.quick_add_widget_plus).currentTextColor)
            }
            runBlocking { preferences.dark(true); preferences.color(AlvaColor.Pink) }
            await { WidgetRuntime.palette(context).ink == AlvaPalettes.PinkDark.ink.toArgb() }
            instrumentation.runOnMainSync {
                val root = QuickAddWidgetProvider.render(context, widgetId).apply(context, FrameLayout(context))
                val palette = AlvaPalettes.PinkDark
                assertEquals(palette.canvas.toArgb(), WidgetRuntime.palette(context).background)
                assertEquals(palette.accent.toArgb(), WidgetRuntime.palette(context).accent)
                assertEquals(palette.ink.toArgb(), root.findViewById<TextView>(R.id.quick_add_widget_prompt).currentTextColor)
            }
        } finally {
            runBlocking { preferences.reset() }
        }
    }
}
