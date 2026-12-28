package net.ts.taild80ca0.atlas.twa.access

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext

/**
 * Answers of the network and of the database that hand the caller back to the main thread.
 *
 * In the installed app a Compose scope runs on the main thread, so whatever follows a suspended call is back there
 * by itself. Under the Compose test rule those scopes are unconfined: the code after the call goes on in the thread
 * that answered (`arch_disk_io`, `DefaultDispatcher`), changes the state from it and, once in a while, composes there
 * at the same time as the main thread. That breaks Compose's own tables: the screen freezes, or closing the activity
 * throws an ArrayIndexOutOfBoundsException (#221).
 */
internal class MainThreadApi(private val api: HouseAccessApi) : HouseAccessApi {
    override suspend fun pair(password: String, deviceName: String, previousToken: String?) =
        backOnMain { api.pair(password, deviceName, previousToken) }

    override suspend fun identifyHousehold(credential: AccessCredential) = backOnMain { api.identifyHousehold(credential) }
}

/** See [MainThreadApi]. */
internal class MainThreadBinding(private val binding: HouseholdBinding) : HouseholdBinding {
    override suspend fun current() = backOnMain { binding.current() }

    override suspend fun bind(householdPublicId: String) = backOnMain { binding.bind(householdPublicId) }
}

/**
 * Two steps, and both are needed. The whole call runs from the main thread, so its caller has always suspended by the
 * time the answer comes. The inner scope waits for what the call leaves running (a Room transaction ends in its own
 * thread, sometimes after the answer), so the outer block always finishes, and resumes the caller, on the main thread.
 */
private suspend fun <T> backOnMain(call: suspend () -> T): T = withContext(Dispatchers.Main) { coroutineScope { call() } }
