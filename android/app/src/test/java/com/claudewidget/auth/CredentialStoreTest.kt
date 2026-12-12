package com.claudewidget.auth

import com.google.crypto.tink.Aead
import com.google.crypto.tink.KeysetHandle
import com.google.crypto.tink.RegistryConfiguration
import com.google.crypto.tink.aead.AeadConfig
import com.google.crypto.tink.aead.PredefinedAeadParameters
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * The encrypted store's file behaviour, with an in-memory Tink key in place of the Keystore one.
 * Each read opens a fresh DataStore, as a new process would.
 */
class CredentialStoreTest {

    @get:Rule val tmp = TemporaryFolder()

    private lateinit var file: File

    @Before fun setUp() {
        AeadConfig.register()
        file = File(tmp.root, CredentialStore.FILE_NAME)
    }

    private fun newAead(): Aead =
        KeysetHandle.generateNew(PredefinedAeadParameters.AES256_GCM)
            .getPrimitive(RegistryConfiguration.get(), Aead::class.java)

    private fun <T> withStore(aead: Aead, block: suspend (androidx.datastore.core.DataStore<Credentials>) -> T): T {
        val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
        try {
            return runBlocking { block(CredentialStore.createStore(aead, file, scope, onCorrupt = {})) }
        } finally {
            scope.cancel()
        }
    }

    private val creds = Credentials(sessionCookie = "sessionKey=sk-ant-sid01-TEST; lastActiveOrg=abc", orgId = "org-123")

    @Test fun roundTripsWithTheSameKey() {
        val aead = newAead()
        withStore(aead) { it.updateData { creds } }
        assertEquals(creds, withStore(aead) { it.data.first() })
    }

    @Test fun fileHoldsNoPlaintext() {
        withStore(newAead()) { it.updateData { creds } }
        val raw = file.readBytes().decodeToString()
        assertFalse(raw.contains("sk-ant-sid01"))
        assertFalse(raw.contains("org-123"))
    }

    @Test fun noFileMeansSignedOut() {
        val read = withStore(newAead()) { it.data.first() }
        assertNull(read.sessionCookie)
        assertNull(read.orgId)
    }

    @Test fun otherKeyMeansSignedOutAndFileIsReplaced() {
        withStore(newAead()) { it.updateData { creds } }
        val other = newAead()
        assertEquals(Credentials(), withStore(other) { it.data.first() })
        // The unreadable file was replaced, so the new key now reads it without corruption.
        var corrupt = false
        val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
        val again = runBlocking { CredentialStore.createStore(other, file, scope, onCorrupt = { corrupt = true }).data.first() }
        scope.cancel()
        assertEquals(Credentials(), again)
        assertFalse(corrupt)
    }

    @Test fun garbageFileMeansSignedOut() {
        file.writeBytes(byteArrayOf(1, 2, 3, 4, 5, 6, 7, 8, 9))
        assertEquals(Credentials(), withStore(newAead()) { it.data.first() })
    }

    @Test fun clearingLeavesNothingToRead() {
        val aead = newAead()
        withStore(aead) { it.updateData { creds } }
        withStore(aead) { it.updateData { Credentials() } }
        assertEquals(Credentials(), withStore(aead) { it.data.first() })
    }

    @Test fun serializerRejectsBadJsonAsCorruption() {
        val bad = "not json".byteInputStream()
        val thrown = runCatching { runBlocking { CredentialsSerializer.readFrom(bad) } }.exceptionOrNull()
        assertTrue(thrown is androidx.datastore.core.CorruptionException)
    }

    @Test fun serializerReadsEmptyAsSignedOut() {
        assertEquals(Credentials(), runBlocking { CredentialsSerializer.readFrom(ByteArray(0).inputStream()) })
    }
}
