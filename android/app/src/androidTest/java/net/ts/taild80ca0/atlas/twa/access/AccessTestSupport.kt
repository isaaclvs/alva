package net.ts.taild80ca0.atlas.twa.access

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import java.io.File
import java.security.KeyStore
import java.util.UUID

/**
 * A real Keystore vault and the real household binding, both isolated per test (own key
 * alias, own files) so a test can never touch the credential of the installed app.
 */
class RealAccessStorage {
    val context: Context = ApplicationProvider.getApplicationContext()
    private val id = UUID.randomUUID().toString()
    val alias = "alva_test_$id"
    val vaultFile = File(context.noBackupFilesDir, "test-access-$id.bin")
    private val bindingName = "test-binding-$id"

    fun newVault(): KeystoreCredentialVault = KeystoreCredentialVault(vaultFile, alias)

    fun newBinding(): HouseholdBinding = DeviceHouseholdBinding(context, bindingName)

    fun deleteKey() {
        KeyStore.getInstance("AndroidKeyStore").apply { load(null) }.apply {
            if (containsAlias(alias)) deleteEntry(alias)
        }
    }

    fun cleanup() {
        context.deleteSharedPreferences(bindingName)
        vaultFile.delete()
        File(vaultFile.path + ".new").delete()
        File(vaultFile.path + ".bak").delete()
        deleteKey()
    }
}
