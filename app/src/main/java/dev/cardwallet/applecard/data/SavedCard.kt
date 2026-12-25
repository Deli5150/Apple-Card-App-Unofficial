package dev.cardwallet.applecard.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import org.json.JSONObject
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Virtual card details the user typed in themselves. Digits only for number, expiry (MMYY) and code. */
data class SavedCard(
    val name: String = "",
    val number: String = "",
    val expiry: String = "",
    val code: String = "",
)

/**
 * Keeps [SavedCard] on this phone only, encrypted with an Android Keystore key that never leaves
 * the device. Backups are off, and the key can't be restored elsewhere anyway.
 */
class SavedCardStore(context: Context) {
    private val file = File(context.filesDir, "saved_card.bin")

    fun load(): SavedCard = runCatching {
        if (!file.exists()) return SavedCard()
        val (iv, data) = file.readText().split(":").map { Base64.decode(it, Base64.NO_WRAP) }
        val c = Cipher.getInstance(TRANSFORM).apply { init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, iv)) }
        val j = JSONObject(String(c.doFinal(data), Charsets.UTF_8))
        SavedCard(j.optString("name"), j.optString("number"), j.optString("expiry"), j.optString("code"))
    }.getOrElse { SavedCard() }

    fun save(card: SavedCard) {
        if (card == SavedCard()) { clear(); return }
        val json = JSONObject().put("name", card.name).put("number", card.number)
            .put("expiry", card.expiry).put("code", card.code).toString()
        val c = Cipher.getInstance(TRANSFORM).apply { init(Cipher.ENCRYPT_MODE, key()) }
        val out = c.doFinal(json.toByteArray(Charsets.UTF_8))
        file.writeText(Base64.encodeToString(c.iv, Base64.NO_WRAP) + ":" + Base64.encodeToString(out, Base64.NO_WRAP))
    }

    fun clear() { file.delete() }

    private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
            init(KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256).build())
        }.generateKey()
    }

    private companion object {
        const val ALIAS = "saved_card_v1"
        const val TRANSFORM = "AES/GCM/NoPadding"
    }
}
