package com.midnightdancer.app.migrate

import android.content.Context
import com.midnightdancer.app.choreography.AndroidChoreographyVaultPersister
import com.midnightdancer.core.data.db.RoomCatalogRepository
import com.midnightdancer.core.data.migrate.*
import com.midnightdancer.core.domain.entity.AppData
import com.midnightdancer.core.domain.media.*
import com.midnightdancer.core.domain.styles.projectVaultStyleJson
import com.midnightdancer.feature.choreography.logic.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.*

private val legacyStartupLock = Mutex()

/** Startup owns all writers until complete. No Main dispatch, no archive importer, no destructive rollback. */
suspend fun migrateAndroidFlutterLibrary(
    context: Context,
    repository: RoomCatalogRepository,
    owned: OwnedMediaStore,
    stage: (String) -> Unit = {},
) = withContext(Dispatchers.IO) {
    legacyStartupLock.withLock {
        val vault = AndroidChoreographyVaultPersister(context)
        val reader = AndroidFlutterLegacyReader(checkNotNull(context.filesDir.parentFile))
        finishAndroidFlutterMigration(reader, repository, owned, vault, stage)
    }
}

/** Explicit ports let a private fixture exercise crash/retry using the same production path. */
internal suspend fun finishAndroidFlutterMigration(
    reader: AndroidFlutterLegacyReader,
    repository: RoomCatalogRepository,
    owned: OwnedMediaStore,
    vault: ChoreographyVaultPersister,
    stage: (String) -> Unit = {},
) {
    try {
        stage("legacy_journal")
        var record = repository.androidLegacyMigrationRecord()
        if (record?.complete == true) return // Never resurrect deleted rows from the retained Flutter source.
        if (record == null) {
            stage("legacy_metadata")
            val source = reader.read() ?: return
            repository.assertAndroidLegacyMigrationCanBegin()
            LegacyChoreographyProjection.project(source.data) // Timing/schema preflight before any media copies.
            stage("legacy_media")
            val data = materialize(source.data, reader, owned)
            val payload = LegacyChoreographyProjection.project(data)
            LegacyChoreographyProjection.appendPending(vault.readRaw(), payload) // Conflict preflight before Room commit.
            stage("legacy_catalog_commit")
            record = repository.beginAndroidLegacyMigration(data,
                AndroidLegacyMigrationRecord(sourceSha256 = source.sourceSha256, pendingVaultJson = payload))
        }
        if (record.complete) return
        stage("legacy_vault_commit")
        val before = vault.readRaw()
        val next = LegacyChoreographyProjection.appendPending(before, record.pendingVaultJson)
        if (before != next) vault.writeRaw(next)
        stage("legacy_complete")
        repository.completeAndroidLegacyMigration(record.sourceSha256)
    } catch (cancelled: CancellationException) { throw cancelled
    } catch (known: AndroidLegacyMigrationException) { throw known
    } catch (error: Exception) {
        throw AndroidLegacyMigrationException(
            "Не удалось завершить перенос прежней библиотеки. Исходные файлы и новые данные сохранены. Повторите попытку.", error)
    }
}

private suspend fun materialize(data: AppData, reader: AndroidFlutterLegacyReader, owned: OwnedMediaStore): AppData {
    val cache = mutableMapOf<Pair<String, OwnedMediaKind>, String>()
    suspend fun retain(path: String, kind: OwnedMediaKind): String {
        val key = path to kind
        cache[key]?.let { return it }
        val result = try {
            // Current bytes get their immutable identity; an existing alias is never retargeted.
            owned.retain(path, kind).reference
        } catch (missing: OwnedMediaException) {
            if (missing.reason !in setOf(OwnedMediaFailure.Unavailable, OwnedMediaFailure.Unsupported)) throw missing
            path // Preserve the card and exact unavailable reference; never borrow another file or drop a row.
        }
        cache[key] = result
        return result
    }
    val styles = data.danceStyles.map { style -> style.copy(moves = style.moves.map { move ->
        move.copy(videoUri = move.videoUri?.takeIf { it.isNotBlank() }?.let { retain(reader.video(it), OwnedMediaKind.Video) })
    }) }
    val songs = data.songs.map { song -> song.copy(fileName = retain(reader.audio(song.id, song.fileName), OwnedMediaKind.Audio)) }
    val settings = data.settings.toMutableMap()
    settings["editorVaultV1"]?.let { encoded ->
        require(encoded is JsonPrimitive && encoded.isString)
        projectVaultStyleJson(encoded.content); decodeVaultItems(encoded.content)
        val root = Json.parseToJsonElement(encoded.content).jsonObject
        val items = root.getValue("items").jsonArray.map { element ->
            val item = element.jsonObject
            val snapshot = item["snapshot"] as? JsonObject
            if (snapshot == null) item else {
                val next = snapshot.toMutableMap()
                for ((lane, kind) in listOf("elementClips" to OwnedMediaKind.Video, "musicClips" to OwnedMediaKind.Audio)) {
                    val clips = snapshot[lane] as? JsonArray ?: continue
                    next[lane] = JsonArray(clips.map { value ->
                        val clip = value.jsonObject
                        val reference = clip["mediaUri"]?.takeIf { it != JsonNull }?.jsonPrimitive?.content?.takeIf { it.isNotBlank() }
                        if (reference == null) clip else JsonObject(clip.toMutableMap().apply {
                            put("mediaUri", JsonPrimitive(retain(reader.editor(reference, kind == OwnedMediaKind.Video), kind)))
                        })
                    })
                }
                JsonObject(item.toMutableMap().apply { put("snapshot", JsonObject(next)) })
            }
        }
        settings["editorVaultV1"] = JsonPrimitive(JsonObject(root.toMutableMap().apply { put("items", JsonArray(items)) }).toString())
    }
    return data.copy(danceStyles = styles, songs = songs, settings = JsonObject(settings))
}
