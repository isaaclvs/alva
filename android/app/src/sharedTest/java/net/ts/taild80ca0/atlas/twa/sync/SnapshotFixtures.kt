package net.ts.taild80ca0.atlas.twa.sync

import org.json.JSONArray
import org.json.JSONObject

/**
 * `GET /api/v1/snapshot` documents as the server writes them (contract v1), for the JVM and the
 * instrumented tests alike. Built from plain values, never from the production parser, so a test of
 * the parser is not a test of itself.
 */
object SnapshotFixtures {
    const val HOUSE = "10000000-0000-4000-8000-000000000001"
    const val DAIRY = "c0000000-0000-4000-8000-000000000001"
    const val OTHERS = "c0000000-0000-4000-8000-000000000002"
    const val EARLY = "2026-11-10T12:00:00.123456Z"

    fun item(
        publicId: String,
        name: String,
        status: String = "pending",
        category: String? = DAIRY,
        lockVersion: Int = 0,
        createdAt: String = EARLY,
        updatedAt: String = createdAt,
        purchasedAt: String? = null,
        normalizedName: String = name.lowercase(),
        position: Int? = null,
    ): JSONObject = JSONObject()
        .put("public_id", publicId)
        .put("name", name)
        .put("normalized_name", normalizedName)
        .put("category_public_id", category ?: JSONObject.NULL)
        .put("status", status)
        .put("position", position ?: JSONObject.NULL)
        .put("purchased_at", purchasedAt ?: JSONObject.NULL)
        .put("created_at", createdAt)
        .put("updated_at", updatedAt)
        .put("lock_version", lockVersion)

    fun category(publicId: String, name: String, position: Int): JSONObject =
        JSONObject().put("public_id", publicId).put("name", name).put("position", position)

    fun habitual(publicId: String, name: String): JSONObject =
        JSONObject().put("public_id", publicId).put("name", name).put("normalized_name", name.lowercase()).put("created_at", EARLY)

    fun snapshot(
        revision: Long = 840,
        house: String = HOUSE,
        items: List<JSONObject> = emptyList(),
        habituals: List<JSONObject> = emptyList(),
        /** The categories of the house; the default is Laticínios and Outros. */
        categories: List<JSONObject>? = null,
    ): JSONObject = JSONObject()
        .put("schema_version", 1)
        .put("revision", revision)
        .put("dictionary_revision", 12)
        .put("household", JSONObject().put("public_id", house).put("name", "Casa"))
        .put(
            "categories",
            JSONArray(
                categories ?: listOf(category(DAIRY, "Laticínios", 1), category(OTHERS, "Outros", 99)),
            ),
        )
        .put(
            "catalog_items",
            JSONArray().put(
                JSONObject().put("public_id", "e0000000-0000-4000-8000-000000000001").put("name", "Leite")
                    .put("normalized_name", "leite").put("category_public_id", DAIRY).put("learned", false),
            ),
        )
        .put("list_items", JSONArray(items))
        .put("archived_items", JSONArray())
        .put("shopping_trips", JSONArray())
        .put("habitual_items", JSONArray(habituals))
        .put("tombstones", JSONArray())

    fun bytes(snapshot: JSONObject): ByteArray = snapshot.toString().toByteArray(Charsets.UTF_8)
}
