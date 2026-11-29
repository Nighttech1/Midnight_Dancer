package com.midnightdancer.feature.choreography.logic

import com.midnightdancer.core.domain.entity.AppData
import com.midnightdancer.core.domain.entity.Move
import com.midnightdancer.core.domain.styles.projectVaultStyleJson
import com.midnightdancer.core.domain.timeline.ChoreographyTimelineRef
import kotlinx.serialization.json.*
import kotlin.math.roundToLong

/** Pure projection: media refs must already be explicitly resolved by the platform. */
object LegacyChoreographyProjection {
    fun project(data: AppData): String {
        val exact = data.settings["editorVaultV1"]?.let { value ->
            require(value is JsonPrimitive && value.isString) { "invalid_legacy_editor_document" }
            document(value.content)
        } ?: document(null)
        val exactItems = decodeVaultItems(exact.toString())
        exactItems.forEach { item -> item.snapshot?.let { snapshot ->
            require(snapshot.songPlaybackSpeed.isFinite() && snapshot.songPlaybackSpeed > 0 && snapshot.musicVolume.isFinite())
            (snapshot.elementClips + snapshot.musicClips).forEach { clip ->
                require(clip.durationMs >= 0 && clip.sourceStartMs >= 0 && clip.durationMs <= Long.MAX_VALUE - clip.sourceStartMs && clip.speed.isFinite() && clip.speed > 0)
            }
        } }
        val exactIds = exactItems.map { it.id }.toSet()
        val projected = data.choreographies.filterNot { it.id in exactIds }.map { legacy ->
            val start = milliseconds(legacy.startTime); val end = milliseconds(legacy.endTime)
            val speed = legacy.songPlaybackSpeed
            require(end > start && speed.isFinite() && speed > 0) { "invalid_legacy_choreography_range" }
            val song = data.songs.singleOrNull { it.id == legacy.songId }
            require(legacy.songId.isBlank() || song != null) { "legacy_song_missing_or_ambiguous" }
            val music = song?.let { listOf(EditorClip(it.title, end - start, it.fileName.takeIf(String::isNotBlank), sourceStartMs = start)) }.orEmpty()
            val points = legacy.timeline.entries.map { milliseconds(it.key) to it.value }.sortedBy { it.first }
            require(points.map { it.first }.distinct().size == points.size) { "legacy_timeline_precision_not_supported" }
            val active = points.indexOfLast { it.first <= start }
            val events = buildList {
                if (active >= 0) add(points[active].copy(first = start))
                addAll(points.filter { it.first > start && it.first < end })
            }
            val elements = buildList {
                if (events.firstOrNull()?.first?.let { it > start } == true)
                    add(EditorClip("", events.first().first - start, speed = speed))
                events.forEachIndexed { index, (time, ref) ->
                    val move = resolveMove(data, legacy.styleId, ref)
                    val until = events.getOrNull(index + 1)?.first ?: end
                    // Legacy stores song event times, not video source trims. Never invent an elapsed video offset.
                    add(EditorClip(move?.name ?: if (ref.isBlank()) "" else "Недоступный элемент",
                        until - time, move?.videoUri, speed = speed, sourceStartMs = 0))
                }
            }
            val effective = (end - start).toDouble() / speed
            require(effective.isFinite() && effective < Long.MAX_VALUE.toDouble()) { "legacy_duration_overflow" }
            val millis = effective.toLong()
            ChoreographyVaultItem(legacy.id, legacy.name, if (music.isEmpty()) VaultStatus.Draft else VaultStatus.Ready,
                legacy.styleId, bpm = 120, durationLabel = "${millis / 60000}:${((millis / 1000) % 60).toString().padStart(2, '0')}",
                trackName = song?.title.orEmpty(), chrId = legacy.id, songPlaybackSpeed = speed,
                snapshot = ChoreographySnapshot(legacy.name, legacy.styleId, elements, music, speed))
        }
        val extra = document(encodeVaultItems(projected)).getValue("items").jsonArray
        return JsonObject(exact.toMutableMap().apply { put("items", JsonArray(exact.getValue("items").jsonArray + extra)) }).toString()
    }

    /** Append to the latest document; conflicts fail rather than replacing or renaming existing identities. */
    fun appendPending(currentRaw: String?, payload: String): String {
        val current = document(currentRaw); val incoming = document(payload)
        val existing = decodeVaultItems(current.toString()).associateBy { it.id }
        val imported = decodeVaultItems(incoming.toString()).associateBy { it.id }
        imported.forEach { (id, item) -> require(existing[id] == null || existing[id] == item) { "legacy_vault_identity_conflict" } }
        val added = incoming.getValue("items").jsonArray.filter { it.jsonObject.getValue("id").jsonPrimitive.content !in existing }
        return JsonObject(current.toMutableMap().apply { put("items", JsonArray(current.getValue("items").jsonArray + added)) }).toString()
    }

    private fun document(raw: String?): JsonObject {
        val text = raw ?: encodeVaultItems(emptyList())
        projectVaultStyleJson(text); decodeVaultItems(text)
        return Json.parseToJsonElement(text).jsonObject
    }
    private fun milliseconds(seconds: Double): Long {
        val value = seconds * 1000
        require(value.isFinite() && value >= 0 && value < Long.MAX_VALUE.toDouble()) { "legacy_invalid_time" }
        return value.roundToLong()
    }
    private fun resolveMove(data: AppData, style: String, reference: String): Move? {
        if (reference.isBlank()) return null
        ChoreographyTimelineRef.decode(reference)?.let { scoped ->
            return data.danceStyles.singleOrNull { it.id == scoped.styleId }?.moves?.singleOrNull { it.id == scoped.moveId }
        }
        if ("::" in reference) return null
        val own = data.danceStyles.singleOrNull { it.id == style }?.moves.orEmpty()
        val ids = own.filter { it.id == reference }; if (ids.isNotEmpty()) return ids.singleOrNull()
        val names = own.filter { it.name == reference }; if (names.isNotEmpty()) return names.singleOrNull()
        // Flutter allowed bare cross-style names as well as IDs. Preserve that only when
        // one global material matches; duplicate names or ID/name collisions stay unavailable.
        return data.danceStyles.flatMap { it.moves }.filter { it.id == reference || it.name == reference }.singleOrNull()
    }
}
