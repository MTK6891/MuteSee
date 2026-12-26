package com.mutesee.data.source

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import com.mutesee.core.source.custom.CustomSourceConfig
import com.mutesee.core.source.custom.CustomSourceIssue
import com.mutesee.core.source.custom.CustomSourceParseResult
import com.mutesee.core.source.custom.CustomSourceParser
import com.mutesee.core.source.custom.CustomSourceRegistry
import kotlinx.coroutines.flow.Flow

/** A user-imported source: original JSON plus the switch state the user controls in the app. */
@Entity(tableName = "custom_sources")
data class CustomSourceEntity(
    @PrimaryKey val id: String,
    val name: String,
    val json: String,
    val enabled: Boolean = true,
    val createdAt: Long,
    val updatedAt: Long,
)

@Dao
interface CustomSourceDao {
    @Query("SELECT * FROM custom_sources ORDER BY createdAt ASC")
    fun observe(): Flow<List<CustomSourceEntity>>

    @Query("SELECT * FROM custom_sources ORDER BY createdAt ASC")
    suspend fun list(): List<CustomSourceEntity>

    @Query("SELECT * FROM custom_sources WHERE id = :id")
    suspend fun byId(id: String): CustomSourceEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(source: CustomSourceEntity)

    @Query("UPDATE custom_sources SET enabled = :enabled, updatedAt = :updatedAt WHERE id = :id")
    suspend fun setEnabled(id: String, enabled: Boolean, updatedAt: Long)

    @Query("DELETE FROM custom_sources WHERE id = :id")
    suspend fun delete(id: String)
}

sealed interface CustomSourceImportOutcome {
    data class Imported(val id: String, val name: String, val replaced: Boolean) : CustomSourceImportOutcome
    data class Invalid(val issues: List<CustomSourceIssue>) : CustomSourceImportOutcome
}

/**
 * Persists custom sources and keeps [CustomSourceRegistry] in sync with the enabled rows.
 * [onSourcesChanged] runs after every registry change (used to drop search/resolve caches).
 */
class CustomSourceRepository(
    private val dao: CustomSourceDao,
    private val clock: () -> Long = System::currentTimeMillis,
    private val onSourcesChanged: () -> Unit = {},
) {
    fun observe(): Flow<List<CustomSourceEntity>> = dao.observe()

    suspend fun list(): List<CustomSourceEntity> = dao.list()

    /** Re-reads stored rows and publishes the enabled, still-valid ones to the registry. */
    suspend fun reloadRegistry() {
        val active = ArrayList<CustomSourceConfig>()
        for (entity in dao.list()) {
            val config = CustomSourceParser.parseConfigOrNull(entity.json) ?: continue
            active += config.copy(enabled = entity.enabled)
        }
        CustomSourceRegistry.setActive(active)
        onSourcesChanged()
    }

    /** Validates [jsonText], stores it and activates it when the JSON has `enabled` true. */
    suspend fun import(jsonText: String): CustomSourceImportOutcome {
        val trimmed = jsonText.trim()
        return when (val parsed = CustomSourceParser.parse(trimmed)) {
            is CustomSourceParseResult.Invalid -> CustomSourceImportOutcome.Invalid(parsed.issues)
            is CustomSourceParseResult.Valid -> {
                val config = parsed.config
                val existing = dao.byId(config.id)
                val now = clock()
                val entity = CustomSourceEntity(
                    id = config.id,
                    name = config.name,
                    json = trimmed,
                    enabled = existing?.enabled ?: config.enabled,
                    createdAt = existing?.createdAt ?: now,
                    updatedAt = now,
                )
                dao.upsert(entity)
                reloadRegistry()
                CustomSourceImportOutcome.Imported(config.id, config.name, replaced = existing != null)
            }
        }
    }

    suspend fun setEnabled(id: String, enabled: Boolean): Boolean {
        if (dao.byId(id) == null) return false
        dao.setEnabled(id, enabled, clock())
        reloadRegistry()
        return true
    }

    suspend fun delete(id: String) {
        dao.delete(id)
        reloadRegistry()
    }

    companion object {
        const val MAX_FILE_BYTES = 262_144
    }
}
