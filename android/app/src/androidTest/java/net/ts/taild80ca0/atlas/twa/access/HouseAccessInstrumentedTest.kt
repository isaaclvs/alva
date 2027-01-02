package net.ts.taild80ca0.atlas.twa.access

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The same scenarios as the JVM test, on an emulator with the real Android
 * Keystore, a real file under `noBackupFilesDir`, real
 * HTTP to loopback (allowed by the debug-only network security config).
 */
class HouseAccessInstrumentedTest : HouseAccessScenarios() {
    private val storage = RealAccessStorage()

    override fun createVault(): CredentialVault = storage.newVault()

    override fun createBinding(): HouseholdBinding = storage.newBinding()

    override fun cleanup() = storage.cleanup()

    @Test
    fun thePasswordAndTheSecretNeverReachAnyFileOfTheApp() = runBlocking {
        val credential = connected()
        val needles = listOf(server.password, credential.token).map { it.toByteArray() }
        val roots = listOfNotNull(
            storage.context.filesDir.parentFile, // the whole private data dir
            storage.context.externalCacheDir,
            storage.context.getExternalFilesDir(null),
        )
        val leaks = roots.flatMap { it.walkTopDown().filter { f -> f.isFile }.toList() }
            .filter { file ->
                val bytes = runCatching { file.readBytes() }.getOrDefault(ByteArray(0))
                needles.any { needle -> indexOf(bytes, needle) >= 0 }
            }
        assertTrue("secret found in: ${leaks.map { it.path }}", leaks.isEmpty())
        assertTrue(storage.vaultFile.exists())
        assertEquals(storage.context.noBackupFilesDir, storage.vaultFile.parentFile)
    }

    private fun indexOf(haystack: ByteArray, needle: ByteArray): Int {
        if (needle.isEmpty() || haystack.size < needle.size) return -1
        outer@ for (i in 0..haystack.size - needle.size) {
            for (j in needle.indices) if (haystack[i + j] != needle[j]) continue@outer
            return i
        }
        return -1
    }
}
