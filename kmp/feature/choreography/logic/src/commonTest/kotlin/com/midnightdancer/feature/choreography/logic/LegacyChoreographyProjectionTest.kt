package com.midnightdancer.feature.choreography.logic

import com.midnightdancer.core.domain.entity.*
import kotlinx.serialization.json.*
import kotlin.test.*

class LegacyChoreographyProjectionTest {
    @Test fun legacyMusicTrimRepeatedEventsAndLeadingGapArePreservedWithoutInventingVideoTrim() {
        val data = AppData(danceStyles = listOf(DanceStyle("style", "Style", listOf(Move("m", "Repeat", "", videoUri = "/owned/m.mp4")))),
            songs = listOf(Song("s", "Song", "style", "", "/owned/s.wav", 20.0, 100)),
            choreographies = listOf(Choreography("c", "C", "s", "style", mapOf(1.0 to "style::m", 3.0 to "style::m"), 1.5, 5.5, 2.0)))
        val snapshot = decodeVaultItems(LegacyChoreographyProjection.project(data)).single().snapshot!!
        assertEquals(listOf(1500L, 2500L), snapshot.elementClips.map { it.durationMs })
        assertEquals(listOf(0L, 0L), snapshot.elementClips.map { it.sourceStartMs })
        assertEquals(listOf("Repeat", "Repeat"), snapshot.elementClips.map { it.label })
        assertEquals(listOf(2.0, 2.0), snapshot.elementClips.map { it.speed })
        assertEquals(1500L, snapshot.musicClips.single().sourceStartMs)
        assertEquals(4000L, snapshot.musicClips.single().durationMs)
        val gap = data.copy(choreographies = listOf(data.choreographies.single().copy(timeline = mapOf(3.0 to "style::m"))))
        assertEquals(listOf("", "Repeat"), decodeVaultItems(LegacyChoreographyProjection.project(gap)).single().snapshot!!.elementClips.map { it.label })
    }

    @Test fun exactEditorSnapshotWinsAndUnknownExistingFieldsSurviveAppendAndRetry() {
        val clip = EditorClip("Same", 1234, "/owned/a.mp4", 1.5, 456)
        val exact = ChoreographyVaultItem("c", "Exact", VaultStatus.Ready, "style", bpm = 120,
            durationLabel = "", trackName = "", chrId = "c", snapshot = ChoreographySnapshot("Exact", "style", listOf(clip, clip)))
        val data = AppData(choreographies = listOf(Choreography("c", "Legacy", "", "style", endTime = 5.0)),
            settings = buildJsonObject { put("editorVaultV1", encodeVaultItems(listOf(exact))) })
        val payload = LegacyChoreographyProjection.project(data)
        assertEquals(listOf(exact), decodeVaultItems(payload))
        val prior = """{"version":1,"unknownRoot":true,"items":[]}"""
        val added = LegacyChoreographyProjection.appendPending(prior, payload)
        val retried = LegacyChoreographyProjection.appendPending(added, payload)
        assertEquals(Json.parseToJsonElement(added), Json.parseToJsonElement(retried))
        assertEquals(JsonPrimitive(true), Json.parseToJsonElement(retried).jsonObject["unknownRoot"])
        assertEquals(listOf(clip, clip), decodeVaultItems(retried).single().snapshot!!.elementClips)
        val conflicting = encodeVaultItems(listOf(exact.copy(title = "New KMP edit")))
        assertFails { LegacyChoreographyProjection.appendPending(conflicting, payload) }
        assertEquals("New KMP edit", decodeVaultItems(conflicting).single().title)
    }

    @Test fun uniqueGlobalLegacyNameResolvesButAmbiguousNameStaysUnavailableAndInvalidTimesFailClosed() {
        val data = AppData(danceStyles = listOf(DanceStyle("foreign", "Foreign", listOf(Move("f", "Name", "", videoUri = "foreign.mp4")))),
            choreographies = listOf(Choreography("c", "C", "", "own", mapOf(0.0 to "Name"), endTime = 3.0)))
        val clip = decodeVaultItems(LegacyChoreographyProjection.project(data)).single().snapshot!!.elementClips.single()
        assertEquals("foreign.mp4", clip.mediaUri); assertEquals("Name", clip.label)
        val ambiguous = data.copy(danceStyles = data.danceStyles + DanceStyle("other", "Other",
            listOf(Move("other", "Name", "", videoUri = "other.mp4"))))
        val unavailable = decodeVaultItems(LegacyChoreographyProjection.project(ambiguous)).single().snapshot!!.elementClips.single()
        assertNull(unavailable.mediaUri); assertEquals("Недоступный элемент", unavailable.label)
        val missing = data.copy(choreographies = listOf(data.choreographies.single().copy(timeline = mapOf(0.0 to "Missing"))))
        assertNull(decodeVaultItems(LegacyChoreographyProjection.project(missing)).single().snapshot!!.elementClips.single().mediaUri)
        assertFails { LegacyChoreographyProjection.project(data.copy(choreographies = listOf(data.choreographies.single().copy(endTime = Double.NaN)))) }
    }
}
