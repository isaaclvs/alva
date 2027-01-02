package net.ts.taild80ca0.atlas.twa.data.list

enum class AddOutcome { CREATED, REVIVED, DUPLICATE }

enum class ItemStatus(val code: Int) {
    PENDING(0),
    PURCHASED(1),
}

data class Category(val publicId: String, val name: String, val position: Int)

/** Source of the UUIDs used as public ids and command ids. Injectable so tests can force failures. */
fun interface IdGenerator {
    fun newId(): String
}
