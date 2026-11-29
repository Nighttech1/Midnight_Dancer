package com.midnightdancer.app.migrate

import android.content.Context
import android.content.ContextWrapper
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.midnightdancer.app.choreography.AndroidChoreographyVaultPersister
import com.midnightdancer.core.data.db.*
import com.midnightdancer.core.data.files.AndroidOwnedMediaStore
import com.midnightdancer.core.data.migrate.*
import com.midnightdancer.core.domain.entity.*
import com.midnightdancer.core.domain.serialization.DomainJson
import com.midnightdancer.core.domain.storage.DeviceStorage
import com.midnightdancer.feature.choreography.logic.*
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.Assert.*
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import java.util.UUID

/** Real Room + production media copy + AtomicFile vault, all within a unique private fixture. */
@RunWith(AndroidJUnit4::class)
class AndroidFlutterLibraryMigrationDeviceTest {
    private lateinit var base: Context
    private lateinit var root: File
    private lateinit var context: Context
    private lateinit var db: CatalogDatabase
    private lateinit var repo: RoomCatalogRepository
    private lateinit var vault: AndroidChoreographyVaultPersister
    private val storage = object : DeviceStorage { override fun freeBytes() = 2L * 1024 * 1024 * 1024; override fun totalBytes() = freeBytes() }
    @Before fun setup() {
        base = InstrumentationRegistry.getInstrumentation().targetContext
        root = File(base.cacheDir, "flutter-upgrade-fixture-${UUID.randomUUID()}").apply { check(mkdirs()) }
        context = object : ContextWrapper(base) {
            override fun getFilesDir() = File(root, "files").apply { mkdirs() }
            override fun getCacheDir() = File(root, "cache").apply { mkdirs() }
        }
        db = getCatalogDatabase(Room.inMemoryDatabaseBuilder(context, CatalogDatabase::class.java))
        repo = RoomCatalogRepository(db)
        vault = AndroidChoreographyVaultPersister(context)
    }
    @After fun cleanup() {
        db.close()
        check(root.canonicalFile.parentFile == base.cacheDir.canonicalFile && root.name.startsWith("flutter-upgrade-fixture-"))
        root.deleteRecursively()
    }
    private fun fixture(): List<File> {
        val video = File(root, "app_flutter/MidnightDancer/videos/m.mp4").apply { parentFile!!.mkdirs() }
        val resource = base.resources.getIdentifier("splash_boot", "raw", base.packageName)
        check(resource != 0)
        base.resources.openRawResource(resource).use { input -> video.outputStream().use { input.copyTo(it) } }
        val frames = 16000 * 6
        val wav = ByteBuffer.allocate(44 + frames * 2).order(ByteOrder.LITTLE_ENDIAN)
        wav.put("RIFF".toByteArray()).putInt(36 + frames * 2).put("WAVEfmt ".toByteArray())
            .putInt(16).putShort(1).putShort(1).putInt(16000).putInt(32000).putShort(2).putShort(16)
            .put("data".toByteArray()).putInt(frames * 2)
        repeat(frames) { wav.putShort(((it % 100) * 10).toShort()) }
        val audio = File(root, "app_flutter/MidnightDancer/music/s.wav").apply { parentFile!!.mkdirs(); writeBytes(wav.array()) }
        val data = AppData(danceStyles = listOf(DanceStyle("style", "Legacy", listOf(Move("m", "Repeat", "tag", videoUri = "m")))),
            songs = listOf(Song("s", "Song", "Legacy", "", "s.wav", 6.0, audio.length().toInt())),
            choreographies = listOf(Choreography("c", "Legacy routine", "s", "style", mapOf(1.0 to "style::m", 3.0 to "style::m"), 1.5, 5.5)))
        val metadata = File(root, "app_flutter/MidnightDancer/metadata.json").apply { writeText(DomainJson.encodeAppData(data)) }
        return listOf(metadata, video, audio)
    }
    private fun hash(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input -> val bytes = ByteArray(65536); while (true) { val n = input.read(bytes); if (n < 0) break; digest.update(bytes, 0, n) } }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    @Test fun pendingCrashRetryUsesDurableJournalAndCompleteNeverResurrectsUserDeletions() = runBlocking {
        val originals = fixture().associateWith(::hash)
        val media = AndroidOwnedMediaStore(context, storage = storage).also { it.initialize() }
        var failed = false
        try {
            finishAndroidFlutterMigration(AndroidFlutterLegacyReader(root), repo, media, vault) { if (it == "legacy_complete") error("fixture-crash-after-vault") }
        } catch (_: AndroidLegacyMigrationException) { failed = true }
        assertTrue(failed)
        assertFalse(repo.androidLegacyMigrationRecord()!!.complete)
        assertEquals(1, decodeVaultItems(vault.readRaw()!!).size)
        originals.forEach { (file, digest) -> assertEquals(digest, hash(file)) }
        val reopened = RoomCatalogRepository(db)
        val restartedMedia = AndroidOwnedMediaStore(context, storage = storage).also { it.initialize() }
        finishAndroidFlutterMigration(AndroidFlutterLegacyReader(root), reopened, restartedMedia, vault)
        assertTrue(reopened.androidLegacyMigrationRecord()!!.complete)
        val item = decodeVaultItems(vault.readRaw()!!).single()
        val snapshot = item.snapshot!!
        assertEquals(listOf("Repeat", "Repeat"), snapshot.elementClips.map { it.label })
        assertEquals(listOf(0L, 0L), snapshot.elementClips.map { it.sourceStartMs })
        assertEquals(1500L, snapshot.musicClips.single().sourceStartMs)
        assertEquals(hash(originals.keys.single { it.extension == "wav" }), hash(File(snapshot.musicClips.single().mediaUri!!)))
        assertEquals(hash(originals.keys.single { it.extension == "mp4" }), hash(File(snapshot.elementClips.first().mediaUri!!)))
        assertTrue(restartedMedia.isDurableOwnedReference(snapshot.musicClips.single().mediaUri!!))
        // Simulate real user deletions after completion, while the old Flutter files remain intact.
        reopened.deleteSong("s"); reopened.deleteMove("m"); db.choreographyDao().deleteAll()
        vault.writeRaw(encodeVaultItems(emptyList()))
        finishAndroidFlutterMigration(AndroidFlutterLegacyReader(root), RoomCatalogRepository(db), restartedMedia, vault)
        assertTrue(repo.load().songs.isEmpty()); assertTrue(repo.load().choreographies.isEmpty())
        assertTrue(repo.load().danceStyles.single().moves.isEmpty()); assertTrue(decodeVaultItems(vault.readRaw()!!).isEmpty())
        originals.forEach { (file, digest) -> assertEquals(digest, hash(file)) }
        Unit
    }

    @Test fun failureBeforeVaultWriteRetriesAndDoesNotDuplicateOrLoseExistingVault() = runBlocking {
        fixture()
        val existing = ChoreographyVaultItem("own", "Already KMP", VaultStatus.Draft, "style", bpm = 120, durationLabel = "", trackName = "", chrId = "own")
        vault.writeRaw(encodeVaultItems(listOf(existing)))
        val media = AndroidOwnedMediaStore(context, storage = storage).also { it.initialize() }
        try { finishAndroidFlutterMigration(AndroidFlutterLegacyReader(root), repo, media, vault) { if (it == "legacy_vault_commit") error("fixture-before-vault") } }
        catch (_: AndroidLegacyMigrationException) { }
        assertEquals(listOf(existing), decodeVaultItems(vault.readRaw()!!))
        assertNotNull(repo.androidLegacyMigrationRecord()); assertFalse(repo.androidLegacyMigrationRecord()!!.complete)
        finishAndroidFlutterMigration(AndroidFlutterLegacyReader(root), repo, media, vault)
        assertEquals(listOf("own", "c"), decodeVaultItems(vault.readRaw()!!).map { it.id })
        finishAndroidFlutterMigration(AndroidFlutterLegacyReader(root), repo, media, vault)
        assertEquals(listOf("own", "c"), decodeVaultItems(vault.readRaw()!!).map { it.id })
        Unit
    }

    @Test fun populatedKmpFailsClosedWithoutAnyCatalogOrVaultReplacement() = runBlocking {
        val originals = fixture().associateWith(::hash)
        val existing = AppData(songs = listOf(Song("own", "Own song", "", "", "/own.wav", 3.0, 1)))
        repo.save(existing)
        val media = AndroidOwnedMediaStore(context, storage = storage).also { it.initialize() }
        var error: AndroidLegacyMigrationException? = null
        try { finishAndroidFlutterMigration(AndroidFlutterLegacyReader(root), repo, media, vault) } catch (caught: AndroidLegacyMigrationException) { error = caught }
        assertNotNull(error); assertTrue(error!!.message!!.contains("обе библиотеки сохранены"))
        assertEquals(existing, repo.load()); assertNull(repo.androidLegacyMigrationRecord()); assertNull(vault.readRaw())
        originals.forEach { (file, digest) -> assertEquals(digest, hash(file)) }
        Unit
    }

    @Test fun unavailableVideoKeepsCardAndTimelineWithoutBorrowingAnotherVideo() = runBlocking {
        val files = fixture()
        files.single { it.extension == "mp4" }.delete()
        val media = AndroidOwnedMediaStore(context, storage = storage).also { it.initialize() }
        finishAndroidFlutterMigration(AndroidFlutterLegacyReader(root), repo, media, vault)
        val move = repo.load().danceStyles.single().moves.single()
        assertTrue(move.videoUri!!.endsWith("/videos/m.mp4")); assertFalse(File(move.videoUri!!).exists())
        val clips = decodeVaultItems(vault.readRaw()!!).single().snapshot!!.elementClips
        assertEquals(listOf("Repeat", "Repeat"), clips.map { it.label })
        assertTrue(clips.all { it.mediaUri == move.videoUri })
        assertTrue(repo.androidLegacyMigrationRecord()!!.complete)
        Unit
    }
}
