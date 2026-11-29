package com.midnightdancer.core.data.migrate

import com.midnightdancer.core.domain.entity.AppData
import com.midnightdancer.core.domain.serialization.DomainJson
import kotlinx.serialization.json.*
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.MessageDigest

data class AndroidFlutterLegacySnapshot(val data: AppData, val sourceSha256: String)

/** Private Flutter files are read-only. Missing, malformed and unreadable have distinct outcomes. */
class AndroidFlutterLegacyReader(applicationRoot: File) {
    private val appRoot = applicationRoot.canonicalFile
    private val flutter = File(appRoot, "app_flutter")
    private val library = File(flutter, "MidnightDancer")

    fun read(): AndroidFlutterLegacySnapshot? {
        val file = File(library, "metadata.json")
        if (!file.exists()) {
            if (listOf(flutter, library).any { File(it, "midnight_dancer.hive").exists() || File(it, "midnight_dancer.hivec").exists() })
                throw AndroidLegacyMigrationException("Найдена прежняя библиотека Hive. Этот формат требует отдельного переноса; данные сохранены.")
            return null
        }
        try {
            require(file.isFile && file.canRead() && confined(file))
            require(file.length() in 1..MAX_BYTES.toLong())
            val bytes = file.inputStream().use { input ->
                val output = ByteArrayOutputStream()
                val block = ByteArray(64 * 1024)
                while (true) {
                    val count = input.read(block); if (count < 0) break
                    require(output.size() <= MAX_BYTES - count)
                    output.write(block, 0, count)
                }
                output.toByteArray()
            }
            val raw = bytes.decodeToString(throwOnInvalidSequence = true)
            val root = Json.parseToJsonElement(raw) as? JsonObject ?: error("invalid_legacy_root")
            require(root.keys.any { it in setOf("danceStyles", "songs", "choreographies", "settings") })
            listOf("danceStyles", "songs", "choreographies").forEach { key -> root[key]?.let { require(it is JsonArray) } }
            root["settings"]?.let { require(it is JsonObject) }
            val decoded = DomainJson.decodeAppData(raw)
            val oldChoreographies = (root["choreographies"] as? JsonArray).orEmpty().associate { element ->
                val row = element.jsonObject
                row.getValue("id").jsonPrimitive.content to row
            }
            // Flutter build 17 used the selected Song's listening speed; later snapshots may carry
            // their own explicit choreography override. Preserve either without inventing video trims.
            val data = decoded.copy(choreographies = decoded.choreographies.map { choreography ->
                if (oldChoreographies[choreography.id]?.containsKey("songPlaybackSpeed") == true) choreography
                else choreography.copy(songPlaybackSpeed = decoded.songs.singleOrNull { it.id == choreography.songId }?.playbackSpeed ?: 1.0)
            })
            val ids = listOf(data.danceStyles.map { it.id }, data.danceStyles.flatMap { it.moves }.map { it.id },
                data.songs.map { it.id }, data.choreographies.map { it.id })
            require(ids.all { group -> group.all { it.isNotBlank() } && group.distinct().size == group.size })
            val hash = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
            return AndroidFlutterLegacySnapshot(data, hash)
        } catch (error: AndroidLegacyMigrationException) { throw error
        } catch (error: Exception) {
            throw AndroidLegacyMigrationException("Не удалось прочитать прежнюю библиотеку. Исходные файлы сохранены. Проверьте резервную копию и повторите перенос.", error)
        }
    }

    /** No file discovery by labels. Only an explicit ref or Flutter's exact ID+extension convention. */
    fun video(reference: String): String = media(reference, "videos")
    fun audio(songId: String, reference: String): String {
        if (external(reference)) return reference
        val ext = reference.substringAfterLast('.', "mp3")
        require(ext.matches(Regex("[a-zA-Z0-9]{1,10}"))) { "legacy_music_extension_invalid" }
        return privateMedia("music", "$songId.$ext")
    }
    fun editor(reference: String, video: Boolean): String = media(reference, if (video) "videos" else "music")
    private fun media(reference: String, lane: String): String {
        if (external(reference)) return reference
        val name = reference.removePrefix("$lane/")
        return privateMedia(lane, if (lane == "videos" && '.' !in name) "$name.mp4" else name)
    }
    private fun privateMedia(lane: String, name: String): String {
        require(name.isNotBlank() && name != "." && name != ".." && '/' !in name && '\\' !in name && '\u0000' !in name)
        val file = File(File(library, lane), name)
        require(confined(file)) { "legacy_media_outside_library" }
        return file.canonicalPath
    }
    private fun external(reference: String) = reference.startsWith("/") || reference.startsWith("file://") || reference.startsWith("content://")
    private fun confined(file: File) = file.canonicalPath.startsWith(library.absolutePath + File.separator) &&
        library.canonicalPath.startsWith(appRoot.path + File.separator)
    companion object { const val MAX_BYTES = 64 * 1024 * 1024 }
}
