package net.ts.taild80ca0.atlas.twa.access

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.IOException
import net.ts.taild80ca0.atlas.twa.BuildConfig
import net.ts.taild80ca0.atlas.twa.online.OnlineAccess
import net.ts.taild80ca0.atlas.twa.online.OnlineRepository
import net.ts.taild80ca0.atlas.twa.sync.HttpCommandTransport
import net.ts.taild80ca0.atlas.twa.sync.HttpSnapshotTransport
import net.ts.taild80ca0.atlas.twa.widgets.WidgetRuntime

/**
 * The objects the app shares, one of each per process: the API client and the encrypted credential. No
 * dependency-injection framework and no database.
 */
object AccessGraph {
    private var access: HouseAccess? = null
    private var repository: OnlineRepository? = null

    /** True while a test installed its own graph: then nothing is built lazily (a test must never reach the real server). */
    private var overridden = false

    private fun endpoint() = ServerEndpoint.parse(BuildConfig.SERVER_URL)

    @Synchronized
    fun houseAccess(context: Context): HouseAccess = access ?: HouseAccess(
        KeystoreCredentialVault(KeystoreCredentialVault.defaultFile(context)),
        HttpHouseAccessApi(endpoint()),
        DeviceHouseholdBinding(context.applicationContext),
        onSignedOut = {
            repository?.forget()
            WidgetRuntime.clear(context)
            WidgetRuntime.updateAll(context)
        },
    ).also { access = it }

    /** The server's list and the actions on it. Null only while a test installed a graph without one. */
    @Synchronized
    fun onlineRepository(context: Context): OnlineRepository? {
        if (overridden) return repository
        return repository ?: OnlineRepository(
            OnlineAccess.of(houseAccess(context)), HttpSnapshotTransport(endpoint()), HttpCommandTransport(endpoint()),
        ).also {
            repository = it
            WidgetRuntime.bind(context, it)
        }
    }

    /** Test hook: replaces (or, with null, drops) the instances, like a new process would. */
    @Synchronized
    fun install(access: HouseAccess?, online: OnlineRepository? = null) {
        this.access = access
        repository = online
        overridden = access != null
    }
}

/** Only the house identity is retained, to prevent silently switching households on reauthorization. */
internal class DeviceHouseholdBinding(context: Context, name: String = "household_identity") : HouseholdBinding {
    private val prefs = context.getSharedPreferences(name, Context.MODE_PRIVATE)
    private val lock = Mutex()

    override suspend fun current(): String? = lock.withLock { prefs.getString("public_id", null) }

    override suspend fun bind(householdPublicId: String): BindResult = lock.withLock {
        val existing = prefs.getString("public_id", null)
        if (existing != null && existing != householdPublicId) return@withLock BindResult.OtherHousehold
        if (existing == null) withContext(Dispatchers.IO) {
            if (!prefs.edit().putString("public_id", householdPublicId).commit()) throw IOException("Household identity could not be stored")
        }
        BindResult.Bound
    }
}
