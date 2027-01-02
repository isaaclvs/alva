package net.ts.taild80ca0.atlas.twa.sync

import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.CodingErrorAction
import net.ts.taild80ca0.atlas.twa.data.list.Category
import net.ts.taild80ca0.atlas.twa.data.list.ItemStatus
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import org.json.JSONTokener

/** A live item of the snapshot. Its purchase instant is in epoch **microseconds** ([ServerTime]). */
data class SnapshotItem(
    val publicId: String,
    val name: String,
    val normalizedName: String,
    val categoryPublicId: String?,
    /** [ItemStatus.code]: 0 pending, 1 purchased. */
    val status: Int,
    val purchasedAtMicros: Long?,
    val lockVersion: Int,
)

data class SnapshotHabitual(val publicId: String, val name: String, val normalizedName: String)

/**
 * What the widgets and the quick panel read of a household's state (`GET /api/v1/snapshot`, contract v1), already
 * checked for shape and for references between its parts. Every list keeps the order the server sent (ascending
 * internal id, the Rails tie-break). The server sends more than this (dictionary, history, recommendations): the
 * pages show it, and this client ignores it.
 */
data class ServerSnapshot(
    val revision: Long,
    val householdPublicId: String,
    val categories: List<Category>,
    val listItems: List<SnapshotItem>,
    val habitualItems: List<SnapshotHabitual>,
) {
    companion object {
        const val SUPPORTED_SCHEMA = 1
    }
}

/** Why a 200 body was not accepted as a snapshot. The detail names a field, never a value. */
enum class SnapshotProblem {
    /** Not one complete JSON object (truncated, empty, trailing text, not UTF-8). */
    NOT_JSON,

    /** A field the contract guarantees is missing or has the wrong type. */
    WRONG_SHAPE,

    /** `schema_version` is not one this client reads. Nothing is guessed from an unknown version. */
    UNSUPPORTED_SCHEMA,

    /** A record points at a category that is not in the snapshot, or an id appears twice. */
    BROKEN_REFERENCE,

    /** The body was larger than the limit; it was not read to the end. */
    TOO_LARGE,

    /** A status line this call cannot mean (a redirect, an unexpected 2xx...). */
    UNEXPECTED_STATUS,
}

sealed interface SnapshotParse {
    data class Valid(val snapshot: ServerSnapshot) : SnapshotParse

    data class Invalid(val problem: SnapshotProblem, val detail: String) : SnapshotParse
}

/**
 * Strict reading of the snapshot document. A body that is not exactly the contract is
 * [SnapshotParse.Invalid] as a whole: nothing partial is ever handed on. Unknown extra fields are ignored (the contract
 * adds fields only additively); a missing or mistyped known field is not.
 */
object SnapshotParser {
    private const val MAX_ID = 64

    fun parse(body: ByteArray): SnapshotParse {
        val text = try {
            Charsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(body)).toString()
        } catch (_: CharacterCodingException) {
            return invalid(SnapshotProblem.NOT_JSON, "body")
        }
        val root = try {
            val tokener = JSONTokener(text)
            val value = tokener.nextValue()
            if (value !is JSONObject || tokener.nextClean() != 0.toChar()) return invalid(SnapshotProblem.NOT_JSON, "body")
            value
        } catch (_: JSONException) {
            return invalid(SnapshotProblem.NOT_JSON, "body")
        }
        return try {
            SnapshotParse.Valid(read(root))
        } catch (problem: Rejected) {
            SnapshotParse.Invalid(problem.problem, problem.detail)
        }
    }

    private class Rejected(val problem: SnapshotProblem, val detail: String) : Exception()

    private fun invalid(problem: SnapshotProblem, detail: String) = SnapshotParse.Invalid(problem, detail)

    private fun shape(detail: String): Nothing = throw Rejected(SnapshotProblem.WRONG_SHAPE, detail)

    private fun broken(detail: String): Nothing = throw Rejected(SnapshotProblem.BROKEN_REFERENCE, detail)

    private fun read(root: JSONObject): ServerSnapshot {
        val schema = whole(root, "schema_version", "schema_version")
        if (schema != ServerSnapshot.SUPPORTED_SCHEMA.toLong()) throw Rejected(SnapshotProblem.UNSUPPORTED_SCHEMA, "schema_version")
        val revision = whole(root, "revision", "revision")
        val household = obj(root, "household", "household")
        val householdId = id(household, "public_id", "household.public_id")

        val categories = array(root, "categories").map { (i, c) ->
            Category(id(c, "public_id", "categories[$i].public_id"), string(c, "name", "categories[$i].name"), smallWhole(c, "position", "categories[$i].position"))
        }
        val categoryIds = unique(categories.map { it.publicId }, "categories")

        val live = array(root, "list_items").map { (i, o) -> item(o, "list_items[$i]", categoryIds) }
        unique(live.map { it.publicId }, "list_items")

        val habituals = array(root, "habitual_items").map { (i, h) ->
            val at = "habitual_items[$i]"
            SnapshotHabitual(id(h, "public_id", "$at.public_id"), string(h, "name", "$at.name"), string(h, "normalized_name", "$at.normalized_name"))
        }
        unique(habituals.map { it.publicId }, "habitual_items")

        return ServerSnapshot(revision, householdId, categories, live, habituals)
    }

    private fun item(o: JSONObject, at: String, categoryIds: Set<String>): SnapshotItem {
        val status = when (string(o, "status", "$at.status")) {
            "pending" -> ItemStatus.PENDING.code
            "purchased" -> ItemStatus.PURCHASED.code
            else -> shape("$at.status")
        }
        val category = if (o.isNull("category_public_id") && o.has("category_public_id")) null else id(o, "category_public_id", "$at.category_public_id")
        if (category != null && category !in categoryIds) broken("$at.category_public_id")
        return SnapshotItem(
            publicId = id(o, "public_id", "$at.public_id"),
            name = string(o, "name", "$at.name"),
            normalizedName = string(o, "normalized_name", "$at.normalized_name"),
            categoryPublicId = category,
            status = status,
            purchasedAtMicros = if (o.isNull("purchased_at") && o.has("purchased_at")) null else time(o, "purchased_at", "$at.purchased_at"),
            lockVersion = whole(o, "lock_version", "$at.lock_version").also { if (it > Int.MAX_VALUE) shape("$at.lock_version") }.toInt(),
        )
    }

    // ---- typed reads: a wrong type is a rejected snapshot, never a coerced one -----------------

    private fun obj(o: JSONObject, key: String, at: String): JSONObject = o.opt(key) as? JSONObject ?: shape(at)

    private fun array(o: JSONObject, key: String): List<Pair<Int, JSONObject>> {
        val list = o.opt(key) as? JSONArray ?: shape(key)
        return (0 until list.length()).map { it to (list.opt(it) as? JSONObject ?: shape("$key[$it]")) }
    }

    private fun string(o: JSONObject, key: String, at: String): String = o.opt(key) as? String ?: shape(at)

    private fun id(o: JSONObject, key: String, at: String): String =
        string(o, key, at).also { if (it.isBlank() || it.length > MAX_ID) shape(at) }

    /** A JSON integer >= 0 (a float or a string is not one). */
    private fun whole(o: JSONObject, key: String, at: String): Long =
        when (val v = o.opt(key)) {
            is Int -> v.toLong()
            is Long -> v
            else -> shape(at)
        }.also { if (it < 0) shape(at) }

    private fun smallWhole(o: JSONObject, key: String, at: String): Int =
        whole(o, key, at).also { if (it > Int.MAX_VALUE) shape(at) }.toInt()

    private fun time(o: JSONObject, key: String, at: String): Long =
        ServerTime.parseMicros(string(o, key, at)) ?: shape(at)

    private fun <T> unique(values: List<T>, at: String): Set<T> {
        val set = values.toSet()
        if (set.size != values.size) broken(at)
        return set
    }
}
