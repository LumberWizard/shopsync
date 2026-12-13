package io.github.lumberwizard.shopsync.data.crypto

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Log
import androidx.core.content.edit
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.lumberwizard.shopsync.data.AppDispatchers
import io.github.lumberwizard.shopsync.domain.crypto.MemberKeys
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.security.GeneralSecurityException
import java.security.KeyFactory
import java.security.KeyPair
import java.security.KeyStore
import java.security.spec.X509EncodedKeySpec
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The keyring in one file in no-backup storage, encrypted with an AES-GCM key that lives in the Android Keystore
 * and never leaves it. The app also opts out of backups, so keys stay on this device.
 */
@Singleton
class KeystoreKeyring
    @Inject
    constructor(
        @ApplicationContext context: Context,
        private val dispatchers: AppDispatchers,
    ) : Keyring {
        private val file = File(context.noBackupFilesDir, FILE_NAME)
        private val mutex = Mutex()
        private val state = MutableStateFlow<KeyringData?>(null)

        override fun keys(householdId: String): Flow<Map<Int, ByteArray>> =
            state
                .onStart { load() }
                .filterNotNull()
                .map { it.households[householdId].orEmpty() }
                .distinctUntilChanged { old, new -> old.keys == new.keys }

        override suspend fun householdKeys(householdId: String): Map<Int, ByteArray> =
            load().households[householdId].orEmpty()

        override suspend fun add(householdId: String, keys: Map<Int, ByteArray>) {
            mutex.withLock {
                val data = loaded()
                val held = data.households[householdId].orEmpty()
                val fresh = keys.filterKeys { it !in held }
                if (fresh.isEmpty()) return
                save(data.copy(households = data.households + (householdId to held + fresh)))
            }
        }

        override suspend fun device(uid: String): KeyPair =
            mutex.withLock {
                val data = loaded()
                val stored = data.devices[uid]
                if (stored != null) {
                    val factory = KeyFactory.getInstance("EC")
                    val public = factory.generatePublic(X509EncodedKeySpec(stored.publicKey))
                    KeyPair(public, MemberKeys.privateKey(stored.privateKey))
                } else {
                    MemberKeys.newDeviceKeyPair().also { pair ->
                        val bytes = DeviceKeyBytes(pair.private.encoded, pair.public.encoded)
                        save(data.copy(devices = data.devices + (uid to bytes)))
                    }
                }
            }

        private suspend fun load(): KeyringData = state.value ?: mutex.withLock { loaded() }

        /** Call with [mutex] held. */
        private suspend fun loaded(): KeyringData =
            state.value ?: withContext(dispatchers.io) { read() }.also { state.value = it }

        /** Call with [mutex] held. */
        private suspend fun save(data: KeyringData) {
            withContext(dispatchers.io) {
                val cipher = Cipher.getInstance(TRANSFORMATION)
                cipher.init(Cipher.ENCRYPT_MODE, keystoreKey())
                val sealed = cipher.iv + cipher.doFinal(data.encode().encodeToByteArray())
                val temp = File(file.parentFile, "$FILE_NAME.tmp")
                temp.writeBytes(sealed)
                if (!temp.renameTo(file)) throw IOException("Couldn't save the keyring")
            }
            state.value = data
        }

        private fun read(): KeyringData {
            if (!file.exists()) return KeyringData()
            return try {
                val bytes = file.readBytes()
                val cipher = Cipher.getInstance(TRANSFORMATION)
                val iv = bytes.copyOfRange(0, IV_BYTES)
                cipher.init(Cipher.DECRYPT_MODE, keystoreKey(), GCMParameterSpec(TAG_BITS, iv))
                KeyringData.decode(cipher.doFinal(bytes, IV_BYTES, bytes.size - IV_BYTES).decodeToString())
            } catch (e: GeneralSecurityException) {
                // The Keystore key is gone (e.g. the device was reset): the household keys must come again.
                Log.w(TAG, "Keyring unreadable; starting empty", e)
                KeyringData()
            }
        }

        private fun keystoreKey(): SecretKey {
            val keyStore = KeyStore.getInstance(KEYSTORE).apply { load(null) }
            (keyStore.getKey(ALIAS, null) as? SecretKey)?.let { return it }
            val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE)
            generator.init(
                KeyGenParameterSpec
                    .Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(KEY_BITS)
                    .build(),
            )
            return generator.generateKey()
        }

        private companion object {
            const val TAG = "ShopSyncKeyring"
            const val FILE_NAME = "keyring.bin"
            const val KEYSTORE = "AndroidKeyStore"
            const val ALIAS = "shopsync-keyring"
            const val TRANSFORMATION = "AES/GCM/NoPadding"
            const val IV_BYTES = 12
            const val TAG_BITS = 128
            const val KEY_BITS = 256
        }
    }

/** The name in the app's private preferences (not backed up). */
@Singleton
class PreferencesProfile
    @Inject
    constructor(
        @ApplicationContext context: Context,
    ) : LocalProfile {
        private val preferences = context.getSharedPreferences("profile", Context.MODE_PRIVATE)

        override var displayName: String?
            get() = preferences.getString(KEY_NAME, null)
            set(value) {
                preferences.edit { putString(KEY_NAME, value) }
            }

        private companion object {
            const val KEY_NAME = "displayName"
        }
    }
