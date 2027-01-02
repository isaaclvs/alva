package net.ts.taild80ca0.atlas.twa.access

/** Result of tying this device to a household. */
sealed interface BindResult {
    /** The device now belongs to the household (first time) or already did. */
    data object Bound : BindResult

    /** The device belongs to another household. Nothing was changed. */
    data object OtherHousehold : BindResult
}

/**
 * Which household this device belongs to. Connecting to a different one must
 * never happen silently.
 */
interface HouseholdBinding {
    suspend fun current(): String?

    /** Compare-and-set: binds when unbound, accepts the same household, refuses another. */
    suspend fun bind(householdPublicId: String): BindResult
}

