package com.midnightdancer.core.data.migrate

import androidx.test.core.app.ApplicationProvider
import com.midnightdancer.core.data.db.*
import com.midnightdancer.core.domain.entity.*
import com.midnightdancer.core.domain.serialization.DomainJson
import com.midnightdancer.core.domain.styles.ReservedDanceStyle
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.util.UUID
import kotlin.test.*

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29])
class AndroidFlutterLegacyMigrationTest {
    private lateinit var db: CatalogDatabase
    private lateinit var repository: RoomCatalogRepository
    private lateinit var root: File
    private val pending = AndroidLegacyMigrationRecord(sourceSha256 = "a".repeat(64), pendingVaultJson = """{"version":1,"items":[]}""")
    @Before fun setup() {
        bindCatalogDatabaseContext(ApplicationProvider.getApplicationContext())
        db = getCatalogDatabase(inMemoryCatalogDatabaseBuilder("legacy-${UUID.randomUUID()}.db"))
        repository = RoomCatalogRepository(db)
        root = File(System.getProperty("java.io.tmpdir"), "legacy-reader-${UUID.randomUUID()}").apply { check(mkdirs()) }
    }
    @After fun cleanup() { db.close(); check(root.name.startsWith("legacy-reader-")); root.deleteRecursively() }
    private fun data() = AppData(danceStyles = listOf(DanceStyle("style", "Style", listOf(Move("move", "Move", "tag")))),
        songs = listOf(Song("song", "Song", "style", "", "song.wav", 4.0, 100)))

    @Test fun pendingRowsAndJournalSurviveNewRepositoryAndCompleteNeverResurrectsDeletedRows() = runTest {
        repository.beginAndroidLegacyMigration(data(), pending)
        val reopened = RoomCatalogRepository(db)
        assertEquals(data(), reopened.load())
        assertEquals(pending, reopened.androidLegacyMigrationRecord())
        reopened.beginAndroidLegacyMigration(data().copy(songs = emptyList()), pending)
        assertEquals(data(), reopened.load()) // A pending retry never reapplies/replaces catalog rows.
        reopened.completeAndroidLegacyMigration(pending.sourceSha256)
        reopened.deleteSong("song"); reopened.deleteMove("move")
        val deleted = reopened.load()
        val afterRestart = RoomCatalogRepository(db)
        assertTrue(afterRestart.androidLegacyMigrationRecord()!!.complete)
        afterRestart.beginAndroidLegacyMigration(data(), pending)
        assertEquals(deleted, afterRestart.load())
        assertTrue(afterRestart.load().songs.isEmpty())
        assertTrue(afterRestart.load().danceStyles.single().moves.isEmpty())
    }

    @Test fun populatedOrCanonicalTargetFailsWithoutOverwritingRowsOrMarkingMigrationDone() = runTest {
        repository.save(data())
        val prior = repository.load()
        assertFailsWith<AndroidLegacyMigrationException> { repository.beginAndroidLegacyMigration(AppData(), pending) }
        assertEquals(prior, repository.load()); assertNull(repository.androidLegacyMigrationRecord())
        repository.bootstrap(emptyList())
        val canonical = repository.load()
        assertTrue(canonical.danceStyles.any { it.id == ReservedDanceStyle.ID })
        assertFailsWith<AndroidLegacyMigrationException> { repository.assertAndroidLegacyMigrationCanBegin() }
        assertEquals(canonical, repository.load()); assertNull(repository.androidLegacyMigrationRecord())
    }

    @Test fun duplicateIdentityRejectedBeforeAnyCatalogOrJournalWrite() = runTest {
        val invalid = data().copy(danceStyles = listOf(DanceStyle("a", "A", listOf(Move("same", "A", ""))),
            DanceStyle("b", "B", listOf(Move("same", "B", "")))))
        assertFails { repository.beginAndroidLegacyMigration(invalid, pending) }
        assertEquals(AppData(), repository.load()); assertNull(repository.androidLegacyMigrationRecord())
    }

    @Test fun oversizedJournalFailsBeforeWritingRowsOrAnUnrecoverableMarker() = runTest {
        assertFailsWith<AndroidLegacyMigrationException> {
            repository.beginAndroidLegacyMigration(data(), pending.copy(pendingVaultJson = "x".repeat(1024 * 1024 + 1)))
        }
        assertEquals(AppData(), repository.load()); assertNull(repository.androidLegacyMigrationRecord())
    }

    @Test fun readerDistinguishesAbsentHiveCorruptAndValidAndPreservesOriginalBytes() {
        val reader = AndroidFlutterLegacyReader(root)
        assertNull(reader.read())
        val flutter = File(root, "app_flutter").apply { mkdirs() }
        val hive = File(flutter, "midnight_dancer.hive").apply { writeBytes(byteArrayOf(1, 2)) }
        assertFailsWith<AndroidLegacyMigrationException> { reader.read() }; hive.delete()
        val metadata = File(flutter, "MidnightDancer/metadata.json").apply { parentFile!!.mkdirs(); writeText("broken") }
        val corrupt = metadata.readBytes()
        assertFailsWith<AndroidLegacyMigrationException> { reader.read() }
        assertContentEquals(corrupt, metadata.readBytes())
        val encoded = DomainJson.encodeAppData(data())
        metadata.writeText(encoded)
        val before = metadata.readBytes()
        assertEquals(data(), reader.read()!!.data)
        assertEquals(64, reader.read()!!.sourceSha256.length)
        assertContentEquals(before, metadata.readBytes())
        assertEquals(File(root, "app_flutter/MidnightDancer/videos/move.mp4").canonicalFile, File(reader.video("move")).canonicalFile)
        assertEquals(File(root, "app_flutter/MidnightDancer/music/song.wav").canonicalFile, File(reader.audio("song", "song.wav")).canonicalFile)
        assertEquals(File(root, "app_flutter/MidnightDancer/music/song.WAV").canonicalFile, File(reader.audio("song", "old-name.WAV")).canonicalFile)
        assertFails { reader.video("../escape") }
    }

    @Test fun readerInheritsOldSongSpeedOnlyWhenChoreographyOverrideWasAbsent() {
        val metadata = File(root, "app_flutter/MidnightDancer/metadata.json").apply { parentFile!!.mkdirs() }
        metadata.writeText("""{"songs":[{"id":"s","title":"S","danceStyle":"style","level":"","fileName":"s.wav","duration":4,"sizeBytes":1,"playbackSpeed":1.25}],"choreographies":[{"id":"c","name":"C","songId":"s","styleId":"style","timeline":{},"startTime":0,"endTime":4}]}""")
        assertEquals(1.25, AndroidFlutterLegacyReader(root).read()!!.data.choreographies.single().songPlaybackSpeed)
        metadata.writeText(metadata.readText().replace("\"endTime\":4", "\"endTime\":4,\"songPlaybackSpeed\":0.75"))
        assertEquals(0.75, AndroidFlutterLegacyReader(root).read()!!.data.choreographies.single().songPlaybackSpeed)
    }
}
