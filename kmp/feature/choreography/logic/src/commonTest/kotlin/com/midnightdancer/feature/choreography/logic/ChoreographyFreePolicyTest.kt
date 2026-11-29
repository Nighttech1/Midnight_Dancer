package com.midnightdancer.feature.choreography.logic

import com.arkivanov.decompose.DefaultComponentContext
import com.arkivanov.essenty.lifecycle.LifecycleRegistry
import com.midnightdancer.core.domain.settings.CreationAccessPolicy
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.test.resetMain
import kotlin.test.*

class ChoreographyFreePolicyTest {
    @BeforeTest fun setup() { Dispatchers.setMain(UnconfinedTestDispatcher()) }
    @AfterTest fun teardown() { Dispatchers.resetMain() }

    @Test fun demoDoesNotConsumeFreeSlotAndCopyCannotBypassGate() {
        assertEquals(0, ownChoreographyCount(DEFAULT_VAULT_ITEMS))
        val snapshot = ChoreographySnapshot("Own", "Salsa")
        val (state, id) = upsertSnapshot(ChoreographyUiState(), null, snapshot)
        assertEquals(1, ownChoreographyCount(state.items))
        val blocked = reduceHubState(state, ChoreographyIntent.CopyItem(id), canCreate = false)
        assertEquals(state.items, blocked.items)
        assertNotNull(blocked.creationBlockedMessage)
        assertEquals(state.items.size + 1, reduceHubState(state, ChoreographyIntent.CopyItem(id), true).items.size)
    }

    @Test fun persistedEmptyVaultStaysEmptyAndFirstFreeCreationWorks() {
        val persister = object : ChoreographyVaultPersister {
            var raw = encodeVaultItems(emptyList())
            override fun readRaw(): String = raw
            override fun writeRaw(json: String) { raw = json }
        }
        val component = DefaultChoreographyComponent(DefaultComponentContext(LifecycleRegistry()),
            vaultPersister = persister, creationAccess = CreationAccessPolicy { it < 1 })
        assertTrue(component.uiState.value.items.isEmpty())
        component.openNewSequenceEditor("First", "Salsa")
        component.onBack()
        assertEquals(1, component.uiState.value.items.size)
        component.openNewSequenceEditor("Second", "Salsa")
        assertEquals(1, component.uiState.value.items.size)
        assertNotNull(component.uiState.value.creationBlockedMessage)
        component.openSequenceEditor(component.uiState.value.items.first().id)
        assertTrue(component.stack.value.active.instance is ChoreographyComponent.Child.SequenceEditor)
    }

    @Test fun deleteKeepsVaultUntilWriteSucceedsAndPreservesOtherClips() {
        val (first, id) = upsertSnapshot(ChoreographyUiState(items = emptyList()), null,
            ChoreographySnapshot("Delete me", "Salsa"))
        val (initial, survivor) = upsertSnapshot(first, null,
            ChoreographySnapshot("Keep me", "Salsa",
                elementClips = listOf(EditorClip("Video", 5000, "video.mp4")),
                musicClips = listOf(EditorClip("Music", 5000, "song.mp3")),
            ))
        val persister = object : ChoreographyVaultPersister {
            var raw = encodeVaultItems(initial.items)
            var fail = true
            override fun readRaw(): String = raw
            override fun writeRaw(json: String) {
                check(!fail)
                raw = json
            }
        }
        val component = DefaultChoreographyComponent(DefaultComponentContext(LifecycleRegistry()),
            vaultPersister = persister, creationAccess = CreationAccessPolicy { true })
        component.deleteItem(id)
        assertEquals(initial.items, component.uiState.value.items)
        assertNotNull(component.uiState.value.creationBlockedMessage)

        persister.fail = false
        component.deleteItem(id)
        val remaining = initial.items.filter { it.id == survivor }
        assertEquals(remaining, component.uiState.value.items)
        assertEquals(remaining, decodeVaultItems(persister.raw))
        assertNull(component.uiState.value.creationBlockedMessage)
    }

    @Test fun failedRehearsalCleanupReportsPartialSuccessWithoutReusingId() {
        val (initial, id) = upsertSnapshot(ChoreographyUiState(items = emptyList()), null,
            ChoreographySnapshot("Old", "Salsa"))
        val persister = object : ChoreographyVaultPersister {
            var raw = encodeVaultItems(initial.items)
            override fun readRaw(): String = raw
            override fun writeRaw(json: String) { raw = json }
        }
        val component = DefaultChoreographyComponent(DefaultComponentContext(LifecycleRegistry()),
            vaultPersister = persister, creationAccess = CreationAccessPolicy { true },
            deletedObserver = { removed -> check(removed == id); error("settings unavailable") })
        component.deleteItem(id)
        assertTrue(decodeVaultItems(persister.raw).isEmpty())
        assertTrue(component.uiState.value.items.isEmpty())
        assertNotNull(component.uiState.value.creationBlockedMessage)

        component.openNewSequenceEditor("Replacement", "Salsa")
        assertNotEquals(id, component.uiState.value.items.single().id)
    }

    @Test fun proCopyCommitsExactlyOnceWithObservableVault() {
        val (initial, sourceId) = upsertSnapshot(ChoreographyUiState(items = emptyList()), null,
            ChoreographySnapshot("Source", "Salsa"))
        val persister = object : ChoreographyVaultPersister {
            var raw = encodeVaultItems(initial.items)
            override fun readRaw(): String = raw
            override fun writeRaw(json: String) { raw = json }
        }
        val component = DefaultChoreographyComponent(DefaultComponentContext(LifecycleRegistry()),
            vaultPersister = persister, creationAccess = CreationAccessPolicy { true })
        val hub = (component.stack.value.active.instance as ChoreographyComponent.Child.Hub).component
        hub.onIntent(ChoreographyIntent.CopyItem(sourceId))
        assertEquals(2, component.uiState.value.items.size)
        assertEquals(2, decodeVaultItems(persister.raw).size)
        assertEquals(2, ChoreographyVaultStore.all().size)
    }
}
