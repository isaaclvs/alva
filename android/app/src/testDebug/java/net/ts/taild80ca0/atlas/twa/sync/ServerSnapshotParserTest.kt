package net.ts.taild80ca0.atlas.twa.sync

import net.ts.taild80ca0.atlas.twa.data.list.ItemStatus
import net.ts.taild80ca0.atlas.twa.sync.SnapshotFixtures.DAIRY
import net.ts.taild80ca0.atlas.twa.sync.SnapshotFixtures.HOUSE
import net.ts.taild80ca0.atlas.twa.sync.SnapshotFixtures.item
import net.ts.taild80ca0.atlas.twa.sync.SnapshotFixtures.snapshot
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The snapshot reader: what the app shows is kept, and a body that is not exactly it is refused whole. */
class ServerSnapshotParserTest {
    private fun parse(json: JSONObject) = SnapshotParser.parse(SnapshotFixtures.bytes(json))

    private fun valid(json: JSONObject): ServerSnapshot = (parse(json) as SnapshotParse.Valid).snapshot

    private fun invalid(json: JSONObject, problem: SnapshotProblem): String {
        val result = parse(json)
        assertTrue("expected $problem, got $result", result is SnapshotParse.Invalid)
        assertEquals(problem, (result as SnapshotParse.Invalid).problem)
        return result.detail
    }

    private val a = "a0000000-0000-4000-8000-00000000000a"
    private val b = "a0000000-0000-4000-8000-00000000000b"

    @Test
    fun anEmptyHouseholdIsAValidSnapshot() {
        val snapshot = valid(snapshot(revision = 0))
        assertEquals(0L, snapshot.revision)
        assertEquals(HOUSE, snapshot.householdPublicId)
        assertTrue(snapshot.listItems.isEmpty() && snapshot.habitualItems.isEmpty())
        assertEquals(2, snapshot.categories.size)
    }

    @Test
    fun keepsEveryFieldItsPrecisionAndTheServersOrder() {
        val json = snapshot(
            revision = 901,
            items = listOf(
                item(b, "Leite", lockVersion = 3),
                item(a, "Café", status = "purchased", purchasedAt = "2026-11-10T13:00:00.5Z", category = null),
            ),
            habituals = listOf(SnapshotFixtures.habitual("b0000000-0000-4000-8000-000000000001", "Pão")),
        )

        val snapshot = valid(json)

        assertEquals(901L, snapshot.revision)
        // The order is the server's, not sorted by anything the device knows.
        assertEquals(listOf(b, a), snapshot.listItems.map { it.publicId })
        val milk = snapshot.listItems[0]
        assertEquals(3, milk.lockVersion)
        assertEquals(DAIRY, milk.categoryPublicId)
        assertNull(milk.purchasedAtMicros)
        val coffee = snapshot.listItems[1]
        assertEquals(ItemStatus.PURCHASED.code, coffee.status)
        assertEquals(ServerTime.parseMicros("2026-11-10T13:00:00.5Z"), coffee.purchasedAtMicros)
        assertNull(coffee.categoryPublicId)
        assertEquals("pão", snapshot.habitualItems.single().normalizedName)
    }

    @Test
    fun oversizedIntegersCannotWrapIntoSupportedSchemaOrPositions() {
        invalid(snapshot().put("schema_version", 4_294_967_297L), SnapshotProblem.UNSUPPORTED_SCHEMA)
        val categories = snapshot()
        categories.getJSONArray("categories").getJSONObject(0).put("position", 4_294_967_296L)
        invalid(categories, SnapshotProblem.WRONG_SHAPE)
    }

    @Test
    fun unknownExtraFieldsAreIgnoredBecauseTheContractOnlyGrowsAdditively() {
        val json = snapshot(items = listOf(item(a, "Leite").put("future_field", 1)))
        json.put("another", JSONObject().put("x", 1))
        assertEquals(listOf(a), valid(json).listItems.map { it.publicId })
    }

    @Test
    fun whatOnlyThePagesShowIsNotReadSoItCannotRefuseTheList() {
        val json = snapshot(items = listOf(item(a, "Leite"))).put("tombstones", "x")
        json.remove("catalog_items")
        json.remove("archived_items")
        assertEquals(listOf(a), valid(json).listItems.map { it.publicId })
    }

    @Test
    fun aSchemaThisClientDoesNotReadIsNotGuessedAt() {
        assertEquals("schema_version", invalid(snapshot().put("schema_version", 2), SnapshotProblem.UNSUPPORTED_SCHEMA))
        assertEquals("schema_version", invalid(snapshot().put("schema_version", 0), SnapshotProblem.UNSUPPORTED_SCHEMA))
    }

    @Test
    fun aBodyThatIsNotOneCompleteJsonObjectIsRefused() {
        fun raw(text: String) = SnapshotParser.parse(text.toByteArray(Charsets.UTF_8))
        val good = snapshot().toString()
        listOf("", "[]", "null", "\"x\"", good.dropLast(1), "$good extra", "$good{}", "{").forEach {
            val result = raw(it)
            assertTrue("'${it.take(20)}' must be refused", result is SnapshotParse.Invalid)
            assertEquals(SnapshotProblem.NOT_JSON, (result as SnapshotParse.Invalid).problem)
        }
        // Bytes that are not UTF-8.
        val broken = good.toByteArray(Charsets.UTF_8).also { it[10] = 0xFF.toByte() }
        assertEquals(SnapshotProblem.NOT_JSON, (SnapshotParser.parse(broken) as SnapshotParse.Invalid).problem)
    }

    @Test
    fun aMissingOrMistypedFieldRefusesTheWholeSnapshot() {
        invalid(snapshot().apply { remove("revision") }, SnapshotProblem.WRONG_SHAPE)
        invalid(snapshot().put("revision", "840"), SnapshotProblem.WRONG_SHAPE)
        // org.json writes 840.0 as 840, so the fraction is put in the text itself.
        val fractional = SnapshotParser.parse(snapshot().toString().replace("\"revision\":840", "\"revision\":840.5").toByteArray())
        assertEquals(SnapshotProblem.WRONG_SHAPE, (fractional as SnapshotParse.Invalid).problem)
        invalid(snapshot().put("revision", -1), SnapshotProblem.WRONG_SHAPE)
        invalid(snapshot().apply { remove("list_items") }, SnapshotProblem.WRONG_SHAPE)
        invalid(snapshot().put("list_items", JSONObject()), SnapshotProblem.WRONG_SHAPE)
        invalid(snapshot().put("household", JSONObject().put("name", "Casa")), SnapshotProblem.WRONG_SHAPE)
        invalid(snapshot().put("list_items", JSONArray().put("x")), SnapshotProblem.WRONG_SHAPE)

        fun withItem(change: JSONObject.() -> Unit) = snapshot(items = listOf(item(a, "Leite").apply(change)))
        assertEquals("list_items[0].status", invalid(withItem { put("status", "bought") }, SnapshotProblem.WRONG_SHAPE))
        invalid(withItem { put("status", 0) }, SnapshotProblem.WRONG_SHAPE)
        invalid(withItem { remove("name") }, SnapshotProblem.WRONG_SHAPE)
        invalid(withItem { put("name", JSONObject.NULL) }, SnapshotProblem.WRONG_SHAPE)
        invalid(withItem { remove("category_public_id") }, SnapshotProblem.WRONG_SHAPE)
        invalid(withItem { put("purchased_at", "2026-11-10 12:00:00") }, SnapshotProblem.WRONG_SHAPE)
        invalid(withItem { put("purchased_at", "2026-11-10T12:00:00.1234567Z") }, SnapshotProblem.WRONG_SHAPE)
        invalid(withItem { put("purchased_at", 12) }, SnapshotProblem.WRONG_SHAPE)
        invalid(withItem { put("lock_version", "3") }, SnapshotProblem.WRONG_SHAPE)
        invalid(withItem { put("lock_version", -1) }, SnapshotProblem.WRONG_SHAPE)
        invalid(withItem { put("public_id", "") }, SnapshotProblem.WRONG_SHAPE)
    }

    @Test
    fun referencesToAnythingNotInTheSnapshotAreRefused() {
        assertEquals(
            "list_items[0].category_public_id",
            invalid(snapshot(items = listOf(item(a, "Leite", category = "c0000000-0000-4000-8000-0000000000ff"))), SnapshotProblem.BROKEN_REFERENCE),
        )
    }

    @Test
    fun anIdThatAppearsTwiceIsRefused() {
        invalid(snapshot(items = listOf(item(a, "Leite"), item(a, "Café"))), SnapshotProblem.BROKEN_REFERENCE)
        invalid(snapshot(habituals = listOf(SnapshotFixtures.habitual(a, "Pão"), SnapshotFixtures.habitual(a, "Café"))), SnapshotProblem.BROKEN_REFERENCE)
        val twice = snapshot().apply {
            getJSONArray("categories").put(getJSONArray("categories").getJSONObject(0))
        }
        invalid(twice, SnapshotProblem.BROKEN_REFERENCE)
    }
}
