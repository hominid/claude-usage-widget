package com.claudewidget.auth

import android.content.Context
import android.util.Log
import androidx.datastore.core.CorruptionException
import androidx.datastore.core.DataStore
import androidx.datastore.core.DataStoreFactory
import androidx.datastore.core.Serializer
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.dataStoreFile
import androidx.datastore.tink.AeadSerializer
import com.google.crypto.tink.Aead
import com.google.crypto.tink.KeyTemplate
import com.google.crypto.tink.RegistryConfiguration
import com.google.crypto.tink.aead.AeadConfig
import com.google.crypto.tink.aead.PredefinedAeadParameters
import com.google.crypto.tink.integration.android.AndroidKeysetManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.io.InputStream
import java.io.OutputStream

/** What the app needs to call the usage endpoint. Both null means signed out. */
@Serializable
internal data class Credentials(
    val sessionCookie: String? = null,
    val orgId: String? = null,
)

/** Plain JSON; [AeadSerializer] encrypts it. Empty input (no file yet) reads as signed out. */
internal object CredentialsSerializer : Serializer<Credentials> {
    private val json = Json { ignoreUnknownKeys = true }

    override val defaultValue = Credentials()

    override suspend fun readFrom(input: InputStream): Credentials {
        val bytes = input.readBytes()
        if (bytes.isEmpty()) return defaultValue
        return try {
            json.decodeFromString(Credentials.serializer(), bytes.decodeToString())
        } catch (e: IllegalArgumentException) {
            throw CorruptionException("Unreadable credentials", e)
        }
    }

    override suspend fun writeTo(t: Credentials, output: OutputStream) {
        output.write(json.encodeToString(Credentials.serializer(), t).encodeToByteArray())
    }
}

/**
 * The claude.ai session cookie and org ID, in a DataStore encrypted with Tink (datastore-tink's
 * [AeadSerializer], AES-256-GCM). The Tink keyset is itself encrypted by a master key in the
 * Android Keystore. Anything that can't be read or decrypted counts as signed out.
 */
object CredentialStore {

    private const val TAG = "CredentialStore"
    internal const val FILE_NAME = "credentials.json"
    private const val KEYSET_NAME = "credentials_keyset"
    private const val KEYSET_PREFS = "credentials_keyset_prefs"
    private const val MASTER_KEY_URI = "android-keystore://credentials_master_key"

    private val lock = Mutex()
    // One DataStore per file per process, as DataStore requires; null until first use.
    @Volatile private var store: DataStore<Credentials>? = null

    /**
     * The serializer, corruption handling and file used in the app; tests call it with their own
     * [aead] and [file]. A file that doesn't decrypt or parse is replaced with "signed out".
     */
    internal fun createStore(
        aead: Aead,
        file: File,
        scope: CoroutineScope,
        onCorrupt: (CorruptionException) -> Unit = { Log.w(TAG, "Stored credentials unreadable; signing out", it) },
    ): DataStore<Credentials> =
        DataStoreFactory.create(
            serializer = AeadSerializer(
                aead = aead,
                wrappedSerializer = CredentialsSerializer,
                // Binds the ciphertext to this file (guards against swapping in another file's).
                associatedData = FILE_NAME.encodeToByteArray(),
            ),
            corruptionHandler = ReplaceFileCorruptionHandler { e ->
                onCorrupt(e)
                CredentialsSerializer.defaultValue
            },
            scope = scope,
            produceFile = { file },
        )

    private fun buildAead(context: Context): Aead {
        AeadConfig.register()
        return AndroidKeysetManager.Builder()
            .withSharedPref(context, KEYSET_NAME, KEYSET_PREFS)
            .withKeyTemplate(KeyTemplate.createFrom(PredefinedAeadParameters.AES256_GCM))
            .withMasterKeyUri(MASTER_KEY_URI)
            .build()
            .keysetHandle
            .getPrimitive(RegistryConfiguration.get(), Aead::class.java)
    }

    private suspend fun store(context: Context): DataStore<Credentials>? {
        store?.let { return it }
        return lock.withLock {
            store ?: withContext(Dispatchers.IO) {
                val app = context.applicationContext
                val aead = try {
                    buildAead(app)
                } catch (e: Exception) {
                    // Keyset or Keystore key unusable: whatever it protected is lost anyway.
                    // Start over with a new key and no credentials (signed out).
                    Log.w(TAG, "Credential key unusable; resetting", e)
                    app.deleteSharedPreferences(KEYSET_PREFS)
                    app.dataStoreFile(FILE_NAME).delete()
                    try {
                        buildAead(app)
                    } catch (e2: Exception) {
                        Log.e(TAG, "Couldn't create a credential key", e2)
                        return@withContext null
                    }
                }
                createStore(aead, app.dataStoreFile(FILE_NAME), CoroutineScope(Dispatchers.IO + SupervisorJob()))
                    .also { store = it }
            }
        }
    }

    private suspend fun load(context: Context): Credentials = try {
        store(context)?.data?.first() ?: Credentials()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Log.w(TAG, "Couldn't read credentials", e)
        Credentials()
    }

    suspend fun save(context: Context, sessionCookie: String, orgId: String) {
        val s = store(context) ?: return
        s.updateData { Credentials(sessionCookie = sessionCookie, orgId = orgId) }
    }

    suspend fun loadSessionCookie(context: Context): String? = load(context).sessionCookie

    suspend fun loadOrgId(context: Context): String? = load(context).orgId

    suspend fun clear(context: Context) {
        try {
            store(context)?.updateData { Credentials() }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Last resort: drop the file so nothing readable is left.
            Log.w(TAG, "Couldn't clear credentials; deleting the file", e)
            context.applicationContext.dataStoreFile(FILE_NAME).delete()
        }
    }
}
