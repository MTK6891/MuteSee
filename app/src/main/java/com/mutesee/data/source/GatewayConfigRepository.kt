package com.mutesee.data.source

import android.content.Context
import com.mutesee.core.source.config.GatewayConfig
import com.mutesee.core.source.config.GatewayConfigCodec
import com.mutesee.core.source.config.GatewayConfigHolder
import com.mutesee.core.source.config.GatewayConfigIssue
import com.mutesee.core.source.config.GatewayConfigParseResult

/** Result of importing an encrypted gateway config file. */
sealed interface GatewayConfigImportOutcome {
    data class Imported(val config: GatewayConfig, val replaced: Boolean) : GatewayConfigImportOutcome
    data class Invalid(val issues: List<GatewayConfigIssue>) : GatewayConfigImportOutcome
}

/**
 * Stores the encrypted gateway config envelope in private SharedPreferences and keeps
 * [GatewayConfigHolder] in sync. Only the ciphertext is persisted; the decrypted config
 * lives in memory and is never written to disk.
 */
class GatewayConfigRepository(
    context: Context,
    private val onConfigChanged: () -> Unit = {},
) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    /** Loads and decrypts the stored envelope on app start; leaves defaults when absent. */
    @Synchronized
    fun load() {
        val stored = prefs.getString(KEY_ENVELOPE, null)
        if (stored.isNullOrBlank()) {
            GatewayConfigHolder.clear()
            return
        }
        when (val result = GatewayConfigCodec.decode(stored)) {
            is GatewayConfigParseResult.Valid -> GatewayConfigHolder.set(result.config)
            is GatewayConfigParseResult.Invalid -> GatewayConfigHolder.clear()
        }
    }

    @Synchronized
    fun current(): GatewayConfig = GatewayConfigHolder.get()

    /**
     * Decrypts, validates and atomically stores [jsonText]. Any failure keeps the previous
     * config untouched; success replaces the whole config and clears source caches.
     */
    @Synchronized
    fun import(jsonText: String): GatewayConfigImportOutcome {
        return when (val result = GatewayConfigCodec.decode(jsonText)) {
            is GatewayConfigParseResult.Invalid -> GatewayConfigImportOutcome.Invalid(result.issues)
            is GatewayConfigParseResult.Valid -> {
                val existed = prefs.contains(KEY_ENVELOPE)
                prefs.edit().putString(KEY_ENVELOPE, jsonText.trim()).commit()
                GatewayConfigHolder.set(result.config)
                onConfigChanged()
                GatewayConfigImportOutcome.Imported(result.config, replaced = existed)
            }
        }
    }

    @Synchronized
    fun clear() {
        prefs.edit().remove(KEY_ENVELOPE).commit()
        GatewayConfigHolder.clear()
        onConfigChanged()
    }

    companion object {
        const val PREFS_NAME = "mutesee_gateway_config"
        const val KEY_ENVELOPE = "envelope"
    }
}
