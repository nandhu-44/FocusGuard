package com.focusguard.app.lock

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import com.focusguard.core.partner.Secrets
import java.security.GeneralSecurityException
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

interface SecretSealer {
    fun seal(bytes: ByteArray): String?
    fun open(sealed: String): ByteArray?
}

class KeystoreSealer(private val alias: String = ALIAS) : SecretSealer {
    override fun seal(bytes: ByteArray): String? = try {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key())
        "$PREFIX${Secrets.b64(cipher.iv)}:${Secrets.b64(cipher.doFinal(bytes))}"
    } catch (e: GeneralSecurityException) {
        null
    } catch (e: RuntimeException) {
        null
    }

    override fun open(sealed: String): ByteArray? {
        if (!sealed.startsWith(PREFIX)) return null
        val parts = sealed.removePrefix(PREFIX).split(':')
        if (parts.size != 2) return null
        val iv = Secrets.unb64(parts[0]) ?: return null
        val data = Secrets.unb64(parts[1]) ?: return null
        return try {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(TAG_BITS, iv))
            cipher.doFinal(data)
        } catch (e: GeneralSecurityException) {
            null
        } catch (e: RuntimeException) {
            null
        }
    }

    private fun key(): SecretKey {
        val store = KeyStore.getInstance(PROVIDER).apply { load(null) }
        (store.getKey(alias, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, PROVIDER)
        generator.init(
            KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(KEY_BITS)
                .build(),
        )
        return generator.generateKey()
    }

    companion object {
        private const val ALIAS = "focusguard_guardian"
        private const val PROVIDER = "AndroidKeyStore"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val TAG_BITS = 128
        private const val KEY_BITS = 256
        private const val PREFIX = "ks1:"
    }
}

class PlainSealer : SecretSealer {
    override fun seal(bytes: ByteArray): String = "plain:${Secrets.b64(bytes)}"

    override fun open(sealed: String): ByteArray? = if (sealed.startsWith("plain:")) Secrets.unb64(sealed.removePrefix("plain:")) else null
}

class FallbackSealer(private val primary: SecretSealer, private val fallback: SecretSealer) : SecretSealer {
    override fun seal(bytes: ByteArray): String? = attempt { primary.seal(bytes) } ?: fallback.seal(bytes)

    override fun open(sealed: String): ByteArray? = attempt { primary.open(sealed) } ?: fallback.open(sealed)

    private fun <T> attempt(block: () -> T?): T? = try {
        block()
    } catch (e: RuntimeException) {
        null
    } catch (e: GeneralSecurityException) {
        null
    }
}
