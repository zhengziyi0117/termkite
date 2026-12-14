package io.github.zhengziyi0117.termkite.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private class InMemoryBacking(
    initial: Map<String, String> = emptyMap(),
    var failWrites: Boolean = false,
) : KeyValueBacking {
    val data = initial.toMutableMap()
    var clearedCount = 0

    override fun getString(key: String): String? = data[key]

    override fun putStringCommit(key: String, value: String): Boolean {
        if (failWrites) return false
        data[key] = value
        return true
    }

    override fun clearAllCommit(): Boolean {
        data.clear()
        clearedCount += 1
        return true
    }

    override fun hasAnyKey(keys: Collection<String>): Boolean = keys.any { data.containsKey(it) }
}

class SecureStorageCoordinatorTest {

    @Test
    fun whenEncryptionUnavailableCredentialsStayInMemoryAndNeverWritePlaintext() {
        val nonSensitive = InMemoryBacking()
        val coordinator = SecureStorageCoordinator(
            encryptedBacking = null,
            nonSensitiveBacking = nonSensitive,
            encryptionInitFailureReason = "KeyStoreException",
        )

        assertFalse(coordinator.isEncryptionAvailable)
        assertNotNull(coordinator.encryptionWarning)

        val host = HostProfile(id = "h1", name = "Prod", host = "10.0.0.1", password = "super-secret-password")
        val key = SshKeyEntry(id = "k1", name = "id_ed25519", privateKeyPem = "PRIVATE KEY", publicKeyOpenssh = "ssh-ed25519 AAAA", fingerprint = "SHA256:test")

        assertFalse(coordinator.saveHosts(listOf(host)))
        assertFalse(coordinator.saveKeys(listOf(key)))
        assertFalse(coordinator.saveChatDrafts(mapOf("h1::p1" to "secret prompt")))

        // Still readable in current process memory
        assertEquals(1, coordinator.loadHosts().size)
        assertEquals(1, coordinator.loadKeys().size)
        assertEquals("secret prompt", coordinator.loadChatDrafts()["h1::p1"])

        // Zero secrets written to non-sensitive plaintext backing
        assertTrue(nonSensitive.data.isEmpty())
    }

    @Test
    fun migratesLegacyPlaintextDataVerifiesReadBackAndThenWipesLegacy() {
        val legacy = InMemoryBacking(
            mapOf(
                SecureStorageCoordinator.KEY_HOSTS to """[{"id":"h1","name":"Legacy","host":"1.2.3.4","password":"pw"}]""",
            ),
        )
        val encrypted = InMemoryBacking()
        val coordinator = SecureStorageCoordinator(
            encryptedBacking = encrypted,
            nonSensitiveBacking = InMemoryBacking(),
            legacyPlaintextBacking = legacy,
        )

        assertTrue(coordinator.isEncryptionAvailable)
        assertNull(coordinator.encryptionWarning)
        assertEquals(1, coordinator.loadHosts().size)
        assertEquals("Legacy", coordinator.loadHosts().first().name)
        assertEquals(1, legacy.clearedCount)
        assertTrue(legacy.data.isEmpty())
    }

    @Test
    fun doesNotDeleteLegacyDataIfEncryptedMigrationWriteFails() {
        val legacy = InMemoryBacking(
            mapOf(
                SecureStorageCoordinator.KEY_HOSTS to """[{"id":"h1","name":"Legacy","host":"1.2.3.4","password":"pw"}]""",
            ),
        )
        val brokenEncrypted = InMemoryBacking(failWrites = true)
        SecureStorageCoordinator(
            encryptedBacking = brokenEncrypted,
            nonSensitiveBacking = InMemoryBacking(),
            legacyPlaintextBacking = legacy,
        )

        // Legacy data must stay intact because encrypted read-back verification failed
        assertEquals(0, legacy.clearedCount)
        assertTrue(legacy.data.containsKey(SecureStorageCoordinator.KEY_HOSTS))
    }
}
