package io.github.ibex361.zigzag

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Log
import org.json.JSONObject
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** What the settings screen offers. Keys are the web app's own .env names (see web/.env.example), so server.js needs no change. */
object Schema {
    class Field(
        val key: String,
        val label: String,
        val section: String,
        val secret: Boolean = false,
        val hint: String = "",
        val choices: List<String>? = null,
    )

    const val DEFAULT_PORT = 3017 // not 3000: the Termux copy of the chart can run on the same phone
    const val PORT = "PORT"
    const val WAKELOCK = "FX_WAKELOCK" // "1" (default) keeps the CPU awake so sockets and alerts keep running with the screen off

    val fields = listOf(
        Field("CT_CLIENT_ID", "Client ID", "cTrader", hint = "openapi.ctrader.com"),
        Field("CT_CLIENT_SECRET", "Client secret", "cTrader", secret = true),
        Field("CT_ACCESS_TOKEN", "Access token", "cTrader", secret = true),
        Field("CT_ENV", "Environment", "cTrader", hint = "demo or live", choices = listOf("demo", "live")),
        Field("CT_ACCOUNT_ID", "Account ID (optional)", "cTrader"),
        Field("OANDA_TOKEN", "API token", "OANDA", secret = true),
        Field("OANDA_ENV", "Environment", "OANDA", hint = "practice or live", choices = listOf("practice", "live")),
        Field("OANDA_ACCOUNT_ID", "Account ID (optional)", "OANDA"),
        Field("CAPITAL_API_KEY", "API key", "Capital.com", secret = true),
        Field("CAPITAL_EMAIL", "Login email", "Capital.com"),
        Field("CAPITAL_PASSWORD", "API key password", "Capital.com", secret = true),
        Field("CAPITAL_ENV", "Environment", "Capital.com", hint = "demo or live", choices = listOf("demo", "live")),
        Field("EXNESS_API_KEY", "API key", "Exness", secret = true),
        Field("EXNESS_PRIVATE_KEY", "Private key (hex, or PEM with \\n)", "Exness", secret = true),
        Field("EXNESS_ACCOUNT_ID", "Account number", "Exness"),
        Field("EXNESS_GATEWAY_URL", "Gateway URL", "Exness", hint = "https://...exness.com"),
        Field("EXNESS_ACCESS_POINT", "Access point (optional)", "Exness"),
        Field("EXNESS_MAX_CANDLES", "Candles per call (optional)", "Exness", hint = "500"),
        Field("WARM_START", "Warm start", "Advanced", hint = "empty = on, or: off", choices = listOf("off")),
    )

    val envKeys: Set<String> = fields.map { it.key }.toSet()

    /** null when fine, otherwise a message for the person. */
    fun check(values: Map<String, String>): String? {
        val port = values[PORT].orEmpty().trim()
        if (port.isNotEmpty() && (port.toIntOrNull() ?: 0) !in 1024..65535) return "Port must be a number from 1024 to 65535."
        for (f in fields) {
            val v = values[f.key].orEmpty().trim()
            if (v.isNotEmpty() && f.choices != null && v !in f.choices) return "${f.section} ${f.label}: use ${f.choices.joinToString(" or ")}."
        }
        val url = values["EXNESS_GATEWAY_URL"].orEmpty().trim()
        if (url.isNotEmpty() && !url.startsWith("https://")) return "Exness gateway URL must start with https://"
        return null
    }
}

/**
 * Settings (broker keys and tokens included) live in one AES-GCM encrypted file; the key sits in the Android Keystore and
 * never leaves it. Cloud backup is off for the app, so nothing here is ever uploaded. Readable from both processes of the app.
 */
class SecretStore(private val ctx: Context) {
    private val file get() = File(ctx.filesDir, "settings.enc")

    private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
        )
        return gen.generateKey()
    }

    fun load(): Map<String, String> {
        val f = file
        if (!f.exists()) return emptyMap()
        return try {
            val raw = f.readBytes()
            val c = Cipher.getInstance(TRANSFORM)
            c.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, raw.copyOfRange(0, IV_LEN)))
            val json = JSONObject(String(c.doFinal(raw, IV_LEN, raw.size - IV_LEN), Charsets.UTF_8))
            json.keys().asSequence().associateWith { json.getString(it) }
        } catch (e: Exception) {
            // Unreadable (e.g. the Keystore key was lost): keep the file aside, never overwrite it.
            Log.e(TAG, "settings unreadable, moved aside", e)
            f.renameTo(File(f.parentFile, "settings.enc.corrupt-${System.currentTimeMillis()}"))
            emptyMap()
        }
    }

    fun save(values: Map<String, String>) {
        val json = JSONObject()
        values.forEach { (k, v) -> if (v.isNotEmpty()) json.put(k, v) }
        val c = Cipher.getInstance(TRANSFORM)
        c.init(Cipher.ENCRYPT_MODE, key())
        val out = c.iv + c.doFinal(json.toString().toByteArray(Charsets.UTF_8))
        val tmp = File(file.parentFile, "settings.enc.tmp")
        tmp.writeBytes(out)
        if (!tmp.renameTo(file)) throw java.io.IOException("could not replace settings file")
    }

    fun port(): Int = load()[Schema.PORT]?.toIntOrNull() ?: Schema.DEFAULT_PORT

    private companion object {
        const val TAG = "FxSettings"
        const val ALIAS = "fx_settings_v1"
        const val TRANSFORM = "AES/GCM/NoPadding"
        const val IV_LEN = 12
    }
}
