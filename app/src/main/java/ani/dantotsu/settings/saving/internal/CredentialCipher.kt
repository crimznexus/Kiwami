package ani.dantotsu.settings.saving.internal

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import ani.dantotsu.settings.saving.PrefName
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

internal object CredentialCipher {
    private const val ALIAS = "kiwami-preference-credentials"
    private const val PREFIX = "gcm1:"
    private const val IV_SIZE = 12
    val keys = setOf(PrefName.AnilistToken.name, PrefName.MALToken.name, PrefName.MALCodeChallenge.name)

    fun isEncrypted(value: String) = value.startsWith(PREFIX)

    fun encrypt(name: String, value: String): String {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key(create = true))
        cipher.updateAAD(name.toByteArray())
        check(cipher.iv.size == IV_SIZE)
        return PREFIX + Base64.encodeToString(cipher.iv + cipher.doFinal(value.toByteArray()), Base64.NO_WRAP)
    }

    fun decrypt(name: String, value: String): String? {
        if (!isEncrypted(value)) return null
        val bytes = Base64.decode(value.removePrefix(PREFIX), Base64.NO_WRAP)
        if (bytes.size < IV_SIZE + 16) return null
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key(create = false), GCMParameterSpec(128, bytes.copyOf(IV_SIZE)))
        cipher.updateAAD(name.toByteArray())
        return cipher.doFinal(bytes, IV_SIZE, bytes.size - IV_SIZE).decodeToString()
    }

    @Synchronized
    private fun key(create: Boolean): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        check(create) { "Credential encryption key is unavailable" }
        val spec = KeyGenParameterSpec.Builder(
            ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        ).setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .build()
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run {
            init(spec)
            generateKey()
        }
    }
}
