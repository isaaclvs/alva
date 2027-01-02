package net.ts.taild80ca0.atlas.twa.online

import kotlinx.coroutines.runBlocking
import net.ts.taild80ca0.atlas.twa.access.AccessCredential
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class RemoveItemTest {
    private val house = FakeHouse()
    private val access = object : OnlineAccess {
        override suspend fun credential() = AccessCredential(1, "test-only")
        override suspend fun reportUnauthorized(credential: AccessCredential) = Unit
    }
    private val repository = OnlineRepository(access, house, house, pause = {})

    @Test fun aRemovalNamesTheVersionTheListShowed() = runBlocking {
        val item = house.seed("Leite", status = "purchased", lock = 8, category = null)
        repository.refresh()
        assertTrue(repository.execute(RemoveItem(item.id)) is ActionResult.Success)
        assertTrue(house.rows.isEmpty())
        assertEquals(8, JSONObject(house.sent.first().second).getJSONObject("preconditions").getInt("lock_version"))
    }

    @Test fun aStaleRemovalIsRefusedAndTheReloadedOneApplies() = runBlocking {
        val item = house.seed("Leite")
        repository.refresh()
        item.lock++
        assertEquals(ActionResult.Refused("precondition_failed"), repository.execute(RemoveItem(item.id)))
        assertTrue(repository.execute(RemoveItem(item.id)) is ActionResult.Success)
        assertTrue(house.rows.isEmpty())
    }

    @Test fun aLostRemovalResponseIsRetriedWithoutRemovingTwice() = runBlocking {
        val item = house.seed("Leite")
        repository.refresh()
        house.commandSteps += FakeHouse.Step.LostAnswer
        assertTrue(repository.execute(RemoveItem(item.id)) is ActionResult.Success)
        assertEquals(house.sent[0], house.sent[1])
        assertTrue(house.rows.isEmpty())
    }
}
